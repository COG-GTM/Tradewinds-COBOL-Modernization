package com.kestrelbank.core.screen;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Component;

/** BNK1DAC: display an account (INQACC) and delete it with PF5 (DELACC); map BNK1DA. */
@Component
public class DisplayAccountScreen extends ScreenProgram {

    @Override
    public String name() {
        return "BNK1DAC";
    }

    @Override
    public List<String> links() {
        return List.of("INQACC", "DELACC");
    }

    @Override
    void converse(Terminal t) {
        BmsMap map = new BmsMap("BNK1DA", "BNK1DAM", "COMPANY", 55, "ACCNO", 8, "CUSTNO", 10, "SORTC", 6,
                "ACCNO2", 10, "ACTYPE", 8, "INTRT", 7, "OPENDD", 2, "OPENMM", 2, "OPENYY", 4, "OVERDR", 8,
                "LSTMTDD", 2, "LSTMTMM", 2, "LSTMTYY", 4, "NSTMTDD", 2, "NSTMTMM", 2, "NSTMTYY", 4, "AVBAL", 14,
                "ACTBAL", 14, "MESSAGE", 79, "DUMMY", 1);
        CobolRecord inqacc = CobolRecord.initialized(Copybooks.INQACC);
        if (t.calen == 0) {
            map.clear();
            t.send(map, "ERASE", "FREEKB");
        } else if (t.aid == Terminal.PA1 || t.aid == Terminal.PA2 || t.aid == Terminal.PA3) {
            // CONTINUE
        } else if (t.aid == Terminal.PF3) {
            t.returnImmediate("OMEN");
        } else if (t.aid == Terminal.PF5 || t.aid == Terminal.ENTER) {
            if (!t.receive(map)) {
                throw t.mapFail("ODAC", "RM010 - RECEIVE MAP FAIL.");
            }
            if (t.aid == Terminal.ENTER) {
                String accno = map.get("ACCNO");
                if (accno.chars().allMatch(c -> c == Cobol.LOW) || map.length("ACCNO") == 0) {
                    map.set("MESSAGE", "Please enter an account number.");
                } else {
                    map.set("ACCNO", Cobol.deedit(accno));
                    inquire(t, map, inqacc);
                }
            } else {
                String scode = t.commarea(15, 6);
                String accno = t.commarea(21, 8);
                if (scode.equals("000000") || scode.chars().allMatch(c -> c == Cobol.LOW) || accno.equals("00000000")
                        || accno.chars().allMatch(c -> c == Cobol.LOW)) {
                    map.set("MESSAGE", "Please enter an account number.");
                } else {
                    delete(t, map);
                }
            }
            t.send(map, "DATAONLY", "ALARM", "FREEKB");
        } else if (t.aid == Terminal.PF12) {
            t.sendText("Session Ended");
            t.end();
        } else if (t.aid == Terminal.CLEAR) {
            t.sendControlErase();
            t.end();
        } else {
            map.clear();
            map.set("MESSAGE", "Invalid key pressed.");
            t.send(map, "DATAONLY", "ALARM", "FREEKB");
        }
        // WS-COMM-AREA: INQACC-EYE .. INQACC-SUCCESS (99 bytes) when an account was read, then the
        // three never-set status bytes; otherwise INITIALIZE.
        String comm = inqacc.str("INQACC-EYE").equals("ACCT")
                ? Terminal.latin1(inqacc.bytes()).substring(0, 99) + "   "
                : " ".repeat(20) + "00000000" + " ".repeat(8) + "0".repeat(62) + " ".repeat(4);
        t.returnTransid("ODAC", comm);
    }

    private void inquire(Terminal t, BmsMap map, CobolRecord inqacc) {
        inqacc.put("INQACC-ACCNO", new BigDecimal(map.get("ACCNO")));
        t.link("INQACC", inqacc);
        if (inqacc.str("INQACC-ACC-TYPE").isBlank() && inqacc.num("INQACC-INT-RATE").signum() == 0
                && inqacc.str("INQACC-SUCCESS").equals("N")) {
            map.set("MESSAGE", "Sorry, but that account number was not found.");
            blankAccount(map);
            return;
        }
        map.set("SORTC", inqacc.str("INQACC-SCODE"));
        map.set("CUSTNO", inqacc.str("INQACC-CUSTNO"));
        map.set("ACCNO2", inqacc.str("INQACC-ACCNO"));
        map.set("ACTYPE", inqacc.str("INQACC-ACC-TYPE"));
        map.set("INTRT", Cobol.picture(inqacc.num("INQACC-INT-RATE"), 4, 2));
        String opened = inqacc.str("INQACC-OPENED");
        map.set("OPENDD", opened.substring(0, 2));
        map.set("OPENMM", opened.substring(2, 4));
        map.set("OPENYY", opened.substring(4, 8));
        map.set("OVERDR", inqacc.str("INQACC-OVERDRAFT"));
        String last = inqacc.str("INQACC-LAST-STMT-DT");
        map.set("LSTMTDD", last.substring(0, 2));
        map.set("LSTMTMM", last.substring(2, 4));
        map.set("LSTMTYY", last.substring(4, 8));
        String next = inqacc.str("INQACC-NEXT-STMT-DT");
        map.set("NSTMTDD", next.substring(0, 2));
        map.set("NSTMTMM", next.substring(2, 4));
        map.set("NSTMTYY", next.substring(4, 8));
        map.set("AVBAL", Cobol.balance(inqacc.num("INQACC-AVAIL-BAL")));
        map.set("ACTBAL", Cobol.balance(inqacc.num("INQACC-ACTUAL-BAL")));
        map.set("MESSAGE", "If you wish to delete the Account press <PF5>.");
    }

    private void delete(Terminal t, BmsMap map) {
        CobolRecord parms = CobolRecord.initialized(Copybooks.DELACC);
        parms.put("DELACC-ACCNO", Cobol.fixed(Cobol.numval(map.get("ACCNO2")).doubleValue(), 0));
        t.link("DELACC", parms);
        if (parms.str("DELACC-DEL-SUCCESS").equals("N")) {
            map.set("MESSAGE", switch (parms.str("DELACC-DEL-FAIL-CD")) {
                case "1" -> "Sorry, but that account number was not found. Account NOT deleted.";
                case "2" -> "Sorry, but a datastore error occurred. Account NOT deleted.";
                default -> "Sorry, but a delete error occurred. Account NOT deleted.";
            });
            map.set("SORTC", parms.str("DELACC-SCODE"));
            return;
        }
        blankAccount(map);
        map.set("MESSAGE", "Account " + parms.str("DELACC-ACCNO") + " was successfully deleted.");
    }

    private static void blankAccount(BmsMap map) {
        for (String field : List.of("SORTC", "CUSTNO", "ACCNO2", "ACTYPE", "OPENDD", "OPENMM", "OPENYY", "OVERDR",
                "LSTMTDD", "LSTMTMM", "LSTMTYY", "NSTMTDD", "NSTMTMM", "NSTMTYY")) {
            map.set(field, "");
        }
        map.set("INTRT", Cobol.picture(BigDecimal.ZERO, 4, 2));
        map.set("AVBAL", Cobol.balance(BigDecimal.ZERO));
        map.set("ACTBAL", Cobol.balance(BigDecimal.ZERO));
    }
}
