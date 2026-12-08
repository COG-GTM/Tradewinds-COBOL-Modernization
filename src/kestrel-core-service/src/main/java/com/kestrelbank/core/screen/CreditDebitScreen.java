package com.kestrelbank.core.screen;

import java.util.List;
import org.springframework.stereotype.Component;

/** BNK1CRA: credit or debit an account (map BNK1CD), applied by DBCRFUN. */
@Component
public class CreditDebitScreen extends ScreenProgram {

    @Override
    public String name() {
        return "BNK1CRA";
    }

    @Override
    public List<String> links() {
        return List.of("DBCRFUN");
    }

    @Override
    void converse(Terminal t) {
        BmsMap map = new BmsMap("BNK1CD", "BNK1CDM", "COMPANY", 61, "ACCNO", 8, "SIGN", 1, "AMT", 13, "SORTC", 6,
                "AVBAL", 14, "ACTBAL", 14, "MESSAGE", 79, "DUMMY", 1);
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
            processMap(t, map);
        } else {
            map.clear();
            map.set("MESSAGE", "Invalid key pressed.");
            t.send(map, "DATAONLY", "ALARM", "FREEKB");
        }
        t.returnTransid("OCRA", t.calen != 0 ? t.commarea(1, 21) : " ".repeat(9) + "0".repeat(12));
    }

    private void processMap(Terminal t, BmsMap map) {
        if (!t.receive(map)) {
            throw t.mapFail("OCRA", "RM010 - RECEIVE MAP FAIL.");
        }
        String accno = Cobol.deedit(map.get("ACCNO"));
        map.set("ACCNO", accno);
        String sign = map.get("SIGN");
        AmountInput amount = null;
        if (!Cobol.numeric(accno)) {
            map.set("MESSAGE", "Please enter an account number.");
        } else if (accno.chars().allMatch(c -> c == '0')) {
            map.set("MESSAGE", "Please enter a non zero account number.");
        } else if (!sign.equals("+") && !sign.equals("-") && map.length("SIGN") == 1) {
            map.set("MESSAGE", "Please enter + or - preceding the amount");
        } else {
            amount = AmountInput.validate(map, false);
            if (amount.message() != null) {
                map.set("MESSAGE", amount.message());
            } else if (amount.clearMessage()) {
                map.set("MESSAGE", "");
            }
        }
        if (amount != null && amount.message() == null) {
            applyAmount(t, map, accno, sign.equals("-") ? amount.value() * -1 : amount.value());
        }
        t.send(map, "DATAONLY", "ALARM", "FREEKB");
    }

    private void applyAmount(Terminal t, BmsMap map, String accno, double amount) {
        CobolRecord parms = CobolRecord.initialized(Copybooks.PAYDBCR);
        parms.put("COMM-ACCNO", accno);
        parms.put("COMM-AMT", Cobol.fixed(amount, 2));
        t.link("DBCRFUN", parms);
        if (parms.str("COMM-SUCCESS").equals("N")) {
            String failCode = parms.str("COMM-FAIL-CODE");
            map.set("MESSAGE", switch (failCode) {
                case "1" -> "Sorry but the ACCOUNT no was not found for SORTCODE " + parms.str("COMM-SORTC")
                        + " . Amount not applied. ";
                case "2" -> "Sorry but the AMOUNT could not be applied due to an unexpected error.";
                case "3" -> "Sorry insufficient funds available to process the request.";
                default -> "Sorry but the AMOUNT could not be applied due to an unexpected error. " + failCode;
            });
            return;
        }
        map.set("MESSAGE", "Amount successfully applied to the account.");
        map.set("ACCNO", parms.str("COMM-ACCNO"));
        map.set("SORTC", parms.str("COMM-SORTC"));
        map.set("ACTBAL", Cobol.balance(parms.num("COMM-ACT-BAL")));
        map.set("AVBAL", Cobol.balance(parms.num("COMM-AV-BAL")));
    }
}
