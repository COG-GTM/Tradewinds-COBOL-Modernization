package com.kestrelbank.core.screen;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Component;

/** BNK1CCA: list up to ten of a customer's accounts (INQACCCU); map BNK1ACC. */
@Component
public class AccountListScreen extends ScreenProgram {

    /** WS-COMM-AREA is never moved to: its initial value (spaces, WS-COMM-DOB zeros) is returned. */
    private static final String COMMAREA = " ".repeat(240) + "00000000";

    @Override
    public String name() {
        return "BNK1CCA";
    }

    @Override
    public List<String> links() {
        return List.of("INQACCCU");
    }

    @Override
    void converse(Terminal t) {
        BmsMap map = new BmsMap("BNK1ACC", "BNK1ACC", "COMPANY", 63, "CUSTNO", 10, "ACCOUNT(1)", 79,
                "ACCOUNT(2)", 79, "ACCOUNT(3)", 79, "ACCOUNT(4)", 79, "ACCOUNT(5)", 79, "ACCOUNT(6)", 79,
                "ACCOUNT(7)", 79, "ACCOUNT(8)", 79, "ACCOUNT(9)", 79, "ACCOUNT(10)", 79, "MESSAGE", 79, "DUMMY", 1);
        if (t.calen == 0) {
            map.clear();
            t.send(map, "ERASE", "FREEKB");
        } else if (t.aid == Terminal.PA1 || t.aid == Terminal.PA2 || t.aid == Terminal.PA3) {
            // CONTINUE
        } else if (t.aid == Terminal.PF3) {
            t.returnImmediate("OMEN");
        } else if (t.aid == Terminal.PF12) {
            t.sendText("Session Ended");
            t.end();
        } else if (t.aid == Terminal.CLEAR) {
            t.sendControlErase();
            t.end();
        } else if (t.aid == Terminal.ENTER) {
            if (!t.receive(map)) {
                throw t.mapFail("OCCA", "RM010 - RECEIVE MAP FAIL.");
            }
            if (!Cobol.numeric(map.get("CUSTNO"))) {
                map.set("MESSAGE", "Please enter a customer number.");
            } else {
                listAccounts(t, map);
            }
            t.send(map, "DATAONLY", "ALARM", "FREEKB");
        } else {
            map.clear();
            map.set("MESSAGE", "Invalid key pressed.");
            t.send(map, "DATAONLY", "ALARM", "FREEKB");
        }
        t.returnTransid("OCCA", COMMAREA);
    }

    private void listAccounts(Terminal t, BmsMap map) {
        CobolRecord inq = CobolRecord.initialized(Copybooks.INQACCCU);
        inq.put("NUMBER-OF-ACCOUNTS", BigDecimal.valueOf(20));
        inq.put("COMM-SUCCESS", "N");
        inq.put("CUSTOMER-NUMBER", new BigDecimal(map.get("CUSTNO")));
        t.link("INQACCCU", inq);
        for (int i = 1; i <= 10; i++) {
            map.set("ACCOUNT(" + i + ")", "");
        }
        if (inq.str("CUSTOMER-FOUND").equals("N")) {
            map.set("MESSAGE", "Unable to find customer " + inq.str("CUSTOMER-NUMBER"));
            return;
        }
        int accounts = inq.num("NUMBER-OF-ACCOUNTS").intValue();
        if (accounts == 0) {
            map.set("MESSAGE", "No accounts found for customer");
            return;
        }
        if (inq.str("COMM-SUCCESS").equals("N")) {
            map.set("MESSAGE", "Error accessing accounts for customer " + inq.str("CUSTOMER-NUMBER") + ".");
            return;
        }
        int shown = Math.abs(accounts) % 100;
        map.set("MESSAGE", (shown < 10 ? " " + shown : String.valueOf(shown)) + " accounts found");
        for (int i = 1; i <= accounts && i <= 10; i++) {
            BigDecimal avail = inq.num("ACCOUNT-DETAILS", i, "COMM-AVAIL-BAL");
            BigDecimal actual = inq.num("ACCOUNT-DETAILS", i, "COMM-ACTUAL-BAL");
            map.set("ACCOUNT(" + i + ")", inq.str("ACCOUNT-DETAILS", i, "COMM-SCODE") + "      "
                    + inq.str("ACCOUNT-DETAILS", i, "COMM-ACCNO") + "         "
                    + inq.str("ACCOUNT-DETAILS", i, "COMM-ACC-TYPE") + "       "
                    + Cobol.balance(avail) + "  " + Cobol.balance(actual));
        }
    }
}
