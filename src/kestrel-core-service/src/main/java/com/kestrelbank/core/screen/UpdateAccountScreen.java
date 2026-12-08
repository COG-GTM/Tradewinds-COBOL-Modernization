package com.kestrelbank.core.screen;

import static com.kestrelbank.core.screen.CobolRecord.item;

import com.kestrelbank.core.screen.CobolRecord.Item;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Component;

/** BNK1UAC: look an account up (INQACC) and amend it with PF5 (UPDACC); map BNK1UA. */
@Component
public class UpdateAccountScreen extends ScreenProgram {

    /** BNK1UAC's DFHCOMMAREA, which it also passes to UPDACC (copybook UPDACC field names). */
    static final Item DFHCOMMAREA = item("DFHCOMMAREA", "",
            item("COMM-EYE", "X(4)"), item("COMM-CUSTNO", "X(10)"), item("COMM-SCODE", "X(6)"),
            item("COMM-ACCNO", "9(8)"), item("COMM-ACC-TYPE", "X(8)"), item("COMM-INT-RATE", "9(4)V9(2)"),
            item("COMM-OPENED", "9(8)"), item("COMM-OVERDRAFT", "9(8)"), item("COMM-LAST-STMT-DT", "9(8)"),
            item("COMM-NEXT-STMT-DT", "9(8)"), item("COMM-AVAIL-BAL", "S9(10)V9(2)"),
            item("COMM-ACTUAL-BAL", "S9(10)V9(2)"), item("COMM-SUCCESS", "X(1)"),
            item("COMM-PCB1-POINTER", "POINTER"));

    static final List<String> ACCOUNT_TYPES = List.of("CURRENT ", "SAVING  ", "LOAN    ", "MORTGAGE", "ISA     ");

    @Override
    public String name() {
        return "BNK1UAC";
    }

    @Override
    public List<String> links() {
        return List.of("INQACC", "UPDACC");
    }

    @Override
    void converse(Terminal t) {
        BmsMap map = new BmsMap("BNK1UA", "BNK1UAM", "COMPANY", 55, "ACCNO", 8, "CUSTNO", 10, "SORTC", 6,
                "ACCNO2", 8, "ACTYPE", 8, "INTRT", 7, "OPENDD", 2, "OPENMM", 2, "OPENYY", 4, "OVERDR", 8,
                "LSTMTDD", 2, "LSTMTMM", 2, "LSTMTYY", 4, "NSTMTDD", 2, "NSTMTMM", 2, "NSTMTYY", 4, "AVBAL", 14,
                "ACTBAL", 14, "MESSAGE", 79, "DUMMY", 1);
        // DFHCOMMAREA bytes 1-98 (EYE .. ACTUAL-BAL) become WS-COMM-AREA; WS-COMM-SUCCESS is never set.
        String commarea = t.commarea(1, 98);
        if (t.calen == 0) {
            map.clear();
            t.send(map, "ERASE", "CURSOR", "FREEKB");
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
        } else if (t.aid == Terminal.ENTER || t.aid == Terminal.PF5) {
            if (!t.receive(map)) {
                throw t.mapFail("OUAC", "RM010 - RECEIVE MAP FAIL. ");
            }
            if (t.aid == Terminal.ENTER && !Cobol.numeric(map.get("ACCNO"))) {
                map.set("MESSAGE", "Please enter an account number.");
            } else if (t.aid == Terminal.ENTER) {
                CobolRecord inqacc = CobolRecord.initialized(Copybooks.INQACC);
                inqacc.put("INQACC-ACCNO", new BigDecimal(map.get("ACCNO")));
                t.link("INQACC", inqacc);
                commarea = Terminal.latin1(inqacc.bytes()).substring(0, 98);
                if (inqacc.str("INQACC-ACC-TYPE").isBlank() && inqacc.num("INQACC-LAST-STMT-DT").signum() == 0) {
                    map.set("MESSAGE", "This account number could not be found");
                } else {
                    map.set("MESSAGE", "Please amend fields and hit <pf5> to apply changes");
                    showAccount(map, inqacc, "INQACC-");
                }
            } else if (validate(map)) {
                CobolRecord parms = update(t, map);
                commarea = Terminal.latin1(parms.bytes()).substring(0, 98);
            }
            t.send(map, "DATAONLY", "CURSOR", "ALARM", "FREEKB");
        } else {
            map.clear();
            map.set("MESSAGE", "Invalid key pressed.");
            t.send(map, "DATAONLY", "CURSOR", "ALARM", "FREEKB");
        }
        t.returnTransid("OUAC", (t.calen == 0
                ? " ".repeat(20) + "00000000" + " ".repeat(8) + "0".repeat(62) : commarea) + " ");
    }

    private static void showAccount(BmsMap map, CobolRecord r, String prefix) {
        map.set("ACCNO2", r.str(prefix + "ACCNO"));
        map.set("CUSTNO", r.str(prefix + "CUSTNO"));
        map.set("SORTC", r.str(prefix + "SCODE"));
        map.set("ACTYPE", r.str(prefix + "ACC-TYPE"));
        map.set("INTRT", Cobol.picture(r.num(prefix + "INT-RATE"), 4, 2));
        String opened = r.str(prefix + "OPENED");
        map.set("OPENDD", opened.substring(0, 2));
        map.set("OPENMM", opened.substring(2, 4));
        map.set("OPENYY", opened.substring(4, 8));
        String last = r.str(prefix + "LAST-STMT-DT");
        map.set("LSTMTDD", last.substring(0, 2));
        map.set("LSTMTMM", last.substring(2, 4));
        map.set("LSTMTYY", last.substring(4, 8));
        String next = r.str(prefix + "NEXT-STMT-DT");
        map.set("NSTMTDD", next.substring(0, 2));
        map.set("NSTMTMM", next.substring(2, 4));
        map.set("NSTMTYY", next.substring(4, 8));
        map.set("OVERDR", r.str(prefix + "OVERDRAFT"));
        map.set("AVBAL", Cobol.balance(r.num(prefix + "AVAIL-BAL")));
        map.set("ACTBAL", Cobol.balance(r.num(prefix + "ACTUAL-BAL")));
    }

    /** VALIDATE-DATA: the PF5 field checks; sets MESSAGE and returns false when the update must not run. */
    static boolean validate(BmsMap map) {
        boolean valid = true;
        if (!ACCOUNT_TYPES.contains(map.get("ACTYPE"))) {
            map.set("MESSAGE", "Account Type must be CURRENT, SAVING, LOAN, MORTGAGE or ISA. Then press PF5.");
            valid = false;
        }
        int length = map.length("INTRT");
        String rate = map.get("INTRT");
        if (length == 0) {
            map.set("MESSAGE", "Please supply a numeric interest rate then press PF5.");
            return false;
        }
        String keyed = rate.substring(0, length);
        if (!Cobol.numeric(keyed)) {
            if (Cobol.tally(keyed, "0123456789.-+ ") < length) {
                map.set("MESSAGE", "Please supply a numeric interest rate");
                return false;
            }
            if (Cobol.tally(keyed, ".") > 1) {
                // STRING without clearing MESSAGEO first: only the leading characters are overwritten.
                String text = "Use one decimal point for interest rate only";
                map.set("MESSAGE", text + map.get("MESSAGE").substring(text.length()));
                return false;
            }
            int point = keyed.indexOf('.');
            if (point >= 0 && length - point - 1 > 2) {
                String region = rate.substring(point + 1, Math.min(rate.length(), point + 1 + length));
                int second = region.indexOf('.');
                if (second >= 0 && Cobol.tally(region.substring(second + 1), "0123456789-+") > 2) {
                    map.set("MESSAGE", "Only up to two decimal places are supported");
                    return false;
                }
            }
        }
        float value = Cobol.numval(rate).floatValue();
        if (value < 0) {
            map.set("MESSAGE", "Please supply a zero or positive interest rate");
            return false;
        }
        if (value > 9999.99) {
            map.set("MESSAGE", "Please supply an interest rate less than 9999.99%");
            return false;
        }
        String type = map.get("ACTYPE");
        if ((type.equals("LOAN    ") || type.equals("MORTGAGE")) && rate.equals("0000.00")) {
            map.set("MESSAGE", "Interest rate cannot be 0 with this account type. Correct and press PF5.");
            return false;
        }
        int overdraftLength = map.length("OVERDR");
        if (overdraftLength == 0 || !Cobol.numeric(map.get("OVERDR").substring(0, overdraftLength))) {
            map.set("MESSAGE", "Overdraft must be numeric. Correct and press PF5.");
            return false;
        }
        if (!Cobol.numeric(map.get("LSTMTDD")) || !Cobol.numeric(map.get("LSTMTMM"))
                || !Cobol.numeric(map.get("LSTMTYY"))) {
            map.set("MESSAGE", "Last statement date must be numeric");
            return false;
        }
        if (!Cobol.numeric(map.get("NSTMTDD")) || !Cobol.numeric(map.get("NSTMTMM"))
                || !Cobol.numeric(map.get("NSTMTYY"))) {
            map.set("MESSAGE", "Next statement date must be numeric");
            return false;
        }
        int lastDay = Integer.parseInt(map.get("LSTMTDD"));
        int lastMonth = Integer.parseInt(map.get("LSTMTMM"));
        if (lastDay > 31 || lastDay == 0 || lastMonth > 12 || lastMonth == 0 || impossibleDay(lastDay, lastMonth)) {
            map.set("MESSAGE", "Incorrect date for LAST STATEMENT.");
            valid = false;
        }
        if (impossibleDay(Integer.parseInt(map.get("NSTMTDD")), Integer.parseInt(map.get("NSTMTMM")))) {
            map.set("MESSAGE", "Incorrect date for NEXT STATEMENT.");
            valid = false;
        }
        return valid;
    }

    /** 31st of a 30-day month, or after the 29th of February (the only day/month pairs the screen rejects). */
    static boolean impossibleDay(int day, int month) {
        return day == 31 && (month == 9 || month == 4 || month == 6 || month == 11) || day > 29 && month == 2;
    }

    private CobolRecord update(Terminal t, BmsMap map) {
        CobolRecord parms = CobolRecord.initialized(DFHCOMMAREA);
        parms.put("COMM-ACCNO", map.get("ACCNO").equals("99999999") ? map.get("ACCNO2") : map.get("ACCNO"));
        parms.put("COMM-CUSTNO", map.get("CUSTNO"));
        parms.put("COMM-SCODE", map.get("SORTC"));
        parms.put("COMM-ACC-TYPE", map.get("ACTYPE"));
        parms.put("COMM-INT-RATE", Cobol.fixed(Cobol.numval(map.get("INTRT")).floatValue(), 2));
        parms.put("COMM-OPENED", map.get("OPENDD") + map.get("OPENMM") + map.get("OPENYY"));
        parms.put("COMM-OVERDRAFT", Cobol.numval(map.get("OVERDR").substring(0, map.length("OVERDR")))
                .setScale(0, java.math.RoundingMode.DOWN));
        parms.put("COMM-LAST-STMT-DT", map.get("LSTMTDD") + map.get("LSTMTMM") + map.get("LSTMTYY"));
        parms.put("COMM-NEXT-STMT-DT", map.get("NSTMTDD") + map.get("NSTMTMM") + map.get("NSTMTYY"));
        parms.put("COMM-AVAIL-BAL", keyedBalance(map.get("AVBAL")));
        parms.put("COMM-ACTUAL-BAL", keyedBalance(map.get("ACTBAL")));
        parms.put("COMM-SUCCESS", " ");
        t.link("UPDACC", parms);
        if (parms.str("COMM-SUCCESS").equals("N")) {
            map.set("MESSAGE", "Update unsuccessful, try again later.");
        } else {
            map.set("MESSAGE", "Account update successfully applied.");
            showAccount(map, parms, "COMM-");
        }
        return parms;
    }

    /** WS-CONVERT-SPLIT: sign, 10 integer digits, point, 2 decimals of a {@code +9(10).99} field. */
    static BigDecimal keyedBalance(String field) {
        String digits = field.substring(1, 11);
        String cents = field.substring(12, 14);
        BigDecimal value = (Cobol.numeric(digits) ? new BigDecimal(digits) : BigDecimal.ZERO)
                .add(Cobol.numeric(cents) ? new BigDecimal(cents).movePointLeft(2) : BigDecimal.ZERO);
        return field.charAt(0) == '-' ? value.negate() : value;
    }
}
