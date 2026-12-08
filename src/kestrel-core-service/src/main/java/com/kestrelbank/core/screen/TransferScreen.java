package com.kestrelbank.core.screen;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Component;

/** BNK1TFN: transfer funds between two accounts (map BNK1TF), applied by XFRFUN. */
@Component
public class TransferScreen extends ScreenProgram {

    @Override
    public String name() {
        return "BNK1TFN";
    }

    @Override
    public List<String> links() {
        return List.of("XFRFUN");
    }

    @Override
    void converse(Terminal t) {
        BmsMap map = new BmsMap("BNK1TF", "BNK1TFM", "COMPANY", 61, "FACCNO", 8, "TACCNO", 8, "AMT", 13,
                "FACCNO2", 8, "TACCNO2", 8, "FSORTC", 6, "TSORTC", 6, "FACTBAL", 14, "TACTBAL", 14, "FAVBAL", 14,
                "TAVBAL", 14, "MESSAGE", 79, "DUMMY", 1);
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
        // WS-COMMAREA (28 zero digits) is never filled; LENGTH(29) also sends the byte after it.
        t.returnTransid("OTFN", "0".repeat(28) + Cobol.LOW);
    }

    private void processMap(Terminal t, BmsMap map) {
        if (!t.receive(map)) {
            throw t.mapFail("OTFN", "RM010 - RECEIVE MAP FAIL. ");
        }
        String from = Cobol.deedit(map.get("FACCNO"));
        map.set("FACCNO", from);
        String to = Cobol.deedit(map.get("TACCNO"));
        map.set("TACCNO", to);
        AmountInput amount = null;
        if (!Cobol.numeric(from)) {
            map.set("MESSAGE", "Please enter a FROM account no");
        } else if (!Cobol.numeric(to)) {
            map.set("MESSAGE", "Please enter a TO account no");
        } else if (from.equals(to)) {
            map.set("MESSAGE", "The FROM & TO account should be different");
        } else if (from.equals("00000000") || to.equals("00000000")) {
            map.set("MESSAGE", "Account no 00000000 is not valid");
        } else {
            amount = AmountInput.validate(map, true);
            if (amount.message() != null) {
                map.set("MESSAGE", amount.message());
            } else if (amount.clearMessage()) {
                map.set("MESSAGE", "");
            }
        }
        if (amount != null && amount.message() == null) {
            transfer(t, map, from, to, amount.value());
        }
        t.send(map, "DATAONLY", "ALARM", "FREEKB");
    }

    private void transfer(Terminal t, BmsMap map, String from, String to, double amount) {
        CobolRecord parms = CobolRecord.initialized(Copybooks.XFRFUN);
        parms.put("COMM-FACCNO", new BigDecimal(from));
        parms.put("COMM-TACCNO", new BigDecimal(to));
        parms.put("COMM-SUCCESS", "N");
        parms.put("COMM-AMT", Cobol.fixed(amount, 2));
        t.link("XFRFUN", parms);
        map.set("FACCNO2", parms.str("COMM-FACCNO"));
        map.set("FSORTC", parms.str("COMM-FSCODE"));
        map.set("TACCNO2", parms.str("COMM-TACCNO"));
        map.set("TSORTC", parms.str("COMM-TSCODE"));
        String zero = Cobol.balance(BigDecimal.ZERO);
        map.set("FACTBAL", zero);
        map.set("FAVBAL", zero);
        map.set("TACTBAL", zero);
        map.set("TAVBAL", zero);
        String success = parms.str("COMM-SUCCESS");
        if (success.equals("N")) {
            String failCode = parms.str("COMM-FAIL-CODE");
            map.set("MESSAGE", switch (failCode) {
                case "1" -> "Sorry the FROM ACCOUNT no was not found. Transfer not applied. ";
                case "2" -> "Sorry the TO ACCOUNT no was not found. Transfer not applied. ";
                case "3" -> "Sorry but the transfer could not be applied due to an unexpected error.";
                case "4" -> "Please supply an amount greater than zero.";
                default -> "Sorry but the transfer could not be applied due to an error.";
            });
            if (!failCode.equals("3")) {
                return;
            }
        }
        if (!success.equals("Y")) {
            map.set("MESSAGE", "Sorry but the transfer could not be applied unable to determine success.");
            return;
        }
        map.set("MESSAGE", "Transfer successfully applied.");
        map.set("FACCNO2", parms.str("COMM-FACCNO"));
        map.set("FSORTC", parms.str("COMM-FSCODE"));
        map.set("TACCNO2", parms.str("COMM-TACCNO"));
        map.set("TSORTC", parms.str("COMM-TSCODE"));
        map.set("FACTBAL", Cobol.balance(parms.num("COMM-FACTBAL")));
        map.set("FAVBAL", Cobol.balance(parms.num("COMM-FAVBAL")));
        map.set("TACTBAL", Cobol.balance(parms.num("COMM-TACTBAL")));
        map.set("TAVBAL", Cobol.balance(parms.num("COMM-TAVBAL")));
    }
}
