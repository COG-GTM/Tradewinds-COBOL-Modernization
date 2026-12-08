package com.kestrelbank.core.screen;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** BNK1CAC: open an account for a customer (map BNK1CA), created by CREACC. */
@Component
public class CreateAccountScreen extends ScreenProgram {

    static final String TYPE_MESSAGE = "Account Type should be ISA,CURRENT,LOAN,SAVING or MORTGAGE";

    /** The EVALUATE ACCTYPI list: only these exact spellings are accepted. */
    static final Map<String, String> ACCOUNT_TYPES = Map.ofEntries(
            Map.entry("ISA_____", "ISA"), Map.entry("isa_____", "ISA"), Map.entry("ISA     ", "ISA"),
            Map.entry("isa     ", "ISA"), Map.entry("CURRENT_", "CURRENT"), Map.entry("current_", "CURRENT"),
            Map.entry("CURRENT ", "CURRENT"), Map.entry("current ", "CURRENT"), Map.entry("LOAN____", "LOAN"),
            Map.entry("loan____", "LOAN"), Map.entry("loan    ", "LOAN"), Map.entry("LOAN    ", "LOAN"),
            Map.entry("SAVING__", "SAVING"), Map.entry("saving__", "SAVING"), Map.entry("saving  ", "SAVING"),
            Map.entry("SAVING  ", "SAVING"), Map.entry("MORTGAGE", "MORTGAGE"), Map.entry("mortgage", "MORTGAGE"));

    static final Map<String, String> CREATE_FAILURES = Map.ofEntries(
            Map.entry("1", "The supplied customer number does not exist."),
            Map.entry("2", "The customer data cannot be accessed,  unable to create account."),
            Map.entry("3", "Account record creation failed. (unable to ENQ ACCOUNT NC)."),
            Map.entry("4", "Account record creation failed, (unable to increment ACCOUNT NC)."),
            Map.entry("5", "Account record creation failed, (unable to restore ACCOUNT NC)."),
            Map.entry("6", "Account record creation failed, (unable to WRITE to ACCOUNT file)."),
            Map.entry("7", "Account record creation failed, (unable to INSERT into ACCOUNT)."),
            Map.entry("8", "Account record creation failed, (too many accounts)."),
            Map.entry("9", "Account record creation failed,  unable to count accounts."),
            Map.entry("A", "Account record creation failed,  account type unsupported."));

    @Override
    public String name() {
        return "BNK1CAC";
    }

    @Override
    public List<String> links() {
        return List.of("CREACC");
    }

    @Override
    void converse(Terminal t) {
        BmsMap map = new BmsMap("BNK1CA", "BNK1CAM", "COMPANY", 61, "CUSTNO", 10, "ACCTYP", 8, "INTRT", 7,
                "OVERDR", 8, "ACCNO", 8, "SRTCD", 6, "OPENDD", 2, "OPENMM", 2, "OPENYY", 4, "LSTMDD", 2,
                "LSTMMM", 2, "LSTMYY", 4, "NSTMTDD", 2, "NSTMTMM", 2, "NSTMTYY", 4, "AVAIL", 14, "ACTBAL", 14,
                "MESSAGE", 79, "DUMMY", 1);
        CobolRecord parms = CobolRecord.initialized(Copybooks.CREACC);
        if (t.calen == 0) {
            map.clear();
            map.set("MESSAGE", "");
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
        } else if (t.aid == Terminal.ENTER) {
            if (!t.receive(map)) {
                throw t.mapFail("OCAC", "RM010 - RECEIVE MAP FAIL  ");
            }
            String message = edit(map);
            if (message != null) {
                map.set("MESSAGE", message);
            } else {
                createAccount(t, map, parms);
            }
            t.send(map, "DATAONLY", "CURSOR", "ALARM", "FREEKB");
        } else {
            map.clear();
            map.set("MESSAGE", "Invalid key pressed.");
            t.send(map, "DATAONLY", "CURSOR", "ALARM", "FREEKB");
        }
        t.returnTransid("OCAC", parms.str("COMM-CUSTNO") + parms.str("COMM-ACC-TYPE") + parms.str("COMM-INT-RT")
                + parms.str("COMM-OVERDR-LIM"));
    }

    /** EDIT-DATA: the screen-only checks; returns the error message, or null when valid. */
    static String edit(BmsMap map) {
        map.set("CUSTNO", Cobol.deedit(map.get("CUSTNO")));
        if (map.length("CUSTNO") < 1) {
            return "Please enter a 10 digit Customer Number";
        }
        if (map.get("ACCTYP").equals("________") || map.length("ACCTYP") < 1) {
            return TYPE_MESSAGE;
        }
        map.set("MESSAGE", "");
        String type = ACCOUNT_TYPES.get(map.get("ACCTYP"));
        if (type == null) {
            return TYPE_MESSAGE;
        }
        map.set("ACCTYP", type);
        String rateError = editInterestRate(map);
        if (rateError != null) {
            return rateError;
        }
        String overdraft = map.get("OVERDR");
        int trailing = 0;
        while (trailing < overdraft.length() && overdraft.charAt(overdraft.length() - 1 - trailing) == ' ') {
            trailing++;
        }
        int overdraftLength = map.length("OVERDR") - trailing;
        if (overdraftLength > 0
                && Cobol.tally(overdraft.substring(0, overdraftLength), "0123456789") < overdraftLength) {
            return "Overdraft Limit must be numeric positive int";
        }
        map.set("OVERDR", Cobol.deedit(overdraft));
        if (overdraftLength < 1) {
            map.set("OVERDR", "00000000");
        }
        return null;
    }

    /** The interest-rate part of EDIT-DATA (INTRT, 7 chars, keyed as e.g. {@code 1.25}). */
    static String editInterestRate(BmsMap map) {
        int length = map.length("INTRT");
        String rate = map.get("INTRT");
        if (length == 0) {
            return "Please supply a numeric interest rate";
        }
        String keyed = rate.substring(0, length);
        if (!Cobol.numeric(keyed)) {
            if (Cobol.tally(keyed, "0123456789.-+ ") < length) {
                return "Please supply a numeric interest rate";
            }
            int points = Cobol.tally(keyed, ".");
            if (points > 1) {
                return "Use one decimal point for interest rate only";
            }
            int point = keyed.indexOf('.');
            if (points == 1 && length - point - 1 > 2) {
                String region = rate.substring(point + 1, Math.min(rate.length(), point + 1 + length));
                int next = region.indexOf('.');
                if (next >= 0 && Cobol.tally(region.substring(next + 1), "0123456789-+") > 2) {
                    return "Only up to two decimal places are supported";
                }
            }
        }
        float value = Cobol.numval(rate).floatValue();
        if (value < 0) {
            return "Please supply a zero or positive interest rate";
        }
        if (value > 9999.99) {
            return "Please supply an interest rate less than 9999.99%";
        }
        return null;
    }

    private void createAccount(Terminal t, BmsMap map, CobolRecord parms) {
        parms.put("COMM-EYECATCHER", "ACCT");
        parms.put("COMM-SUCCESS", "N");
        parms.put("COMM-CUSTNO", new BigDecimal(map.get("CUSTNO")));
        parms.put("COMM-ACC-TYPE", map.get("ACCTYP"));
        parms.put("COMM-INT-RT", Cobol.fixed(Cobol.numval(map.get("INTRT")).floatValue(), 2));
        parms.put("COMM-OVERDR-LIM", new BigDecimal(map.get("OVERDR")));
        parms.put("COMM-FAIL-CODE", " ");
        t.link("CREACC", parms);
        if (parms.str("COMM-SUCCESS").equals("N")) {
            map.set("MESSAGE", CREATE_FAILURES.getOrDefault(parms.str("COMM-FAIL-CODE"),
                    "The account was not created."));
        } else {
            map.set("MESSAGE", "The Account has been successfully created");
            map.set("SRTCD", parms.str("COMM-SORTCODE"));
            map.set("ACCNO", parms.str("COMM-NUMBER"));
            String opened = parms.str("COMM-OPENED");
            map.set("OPENDD", opened.substring(0, 2));
            map.set("OPENMM", opened.substring(2, 4));
            map.set("OPENYY", opened.substring(4, 8));
            String next = parms.str("COMM-NEXT-STMT-DT");
            map.set("NSTMTDD", next.substring(0, 2));
            map.set("NSTMTMM", next.substring(2, 4));
            map.set("NSTMTYY", next.substring(4, 8));
            String last = parms.str("COMM-LAST-STMT-DT");
            map.set("LSTMDD", last.substring(0, 2));
            map.set("LSTMMM", last.substring(2, 4));
            map.set("LSTMYY", last.substring(4, 8));
            map.set("AVAIL", Cobol.balance(parms.num("COMM-AVAIL-BAL")));
            map.set("ACTBAL", Cobol.balance(parms.num("COMM-ACT-BAL")));
        }
        map.set("CUSTNO", parms.str("COMM-CUSTNO"));
        map.set("ACCTYP", parms.str("COMM-ACC-TYPE"));
        map.set("INTRT", Cobol.picture(parms.num("COMM-INT-RT"), 4, 2));
        map.set("OVERDR", parms.str("COMM-OVERDR-LIM"));
    }
}
