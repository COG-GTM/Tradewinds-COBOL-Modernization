package com.kestrelbank.core.screen;

import com.kestrelbank.core.cics.CicsAbend;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** BNK1CCS: key a new customer and create it (CRECUST); map BNK1CC. */
@Component
public class CreateCustomerScreen extends ScreenProgram {

    /** CUSTTITI values the EVALUATE accepts (10 characters, '_' is an unfilled map position), and the stored title. */
    static final Map<String, String> TITLES = Map.ofEntries(
            Map.entry("MR________", "Mr"), Map.entry("Mr________", "Mr"), Map.entry("MR        ", "Mr"),
            Map.entry("Mr        ", "Mr"), Map.entry("mr________", "Mr"), Map.entry("MRS_______", "Mrs"),
            Map.entry("Mrs_______", "Mrs"), Map.entry("MRS       ", "Mrs"), Map.entry("Mrs       ", "Mrs"),
            Map.entry("mrs_______", "Mrs"), Map.entry("MISS______", "Miss"), Map.entry("Miss______", "Miss"),
            Map.entry("MISS      ", "Miss"), Map.entry("Miss      ", "Miss"), Map.entry("miss______", "Miss"),
            Map.entry("MS________", "Ms"), Map.entry("Ms________", "Ms"), Map.entry("ms________", "Ms"),
            Map.entry("MS        ", "Ms"), Map.entry("Ms        ", "Ms"), Map.entry("ms        ", "Ms"),
            Map.entry("DR________", "Dr"), Map.entry("Dr________", "Dr"), Map.entry("DR        ", "Dr"),
            Map.entry("Dr        ", "Dr"), Map.entry("dr        ", "Dr"), Map.entry("dr________", "Dr"),
            Map.entry("DRS_______", "Drs"), Map.entry("Drs_______", "Drs"), Map.entry("DRS       ", "Drs"),
            Map.entry("Drs       ", "Drs"), Map.entry("drs       ", "Drs"), Map.entry("drs_______", "Drs"),
            Map.entry("PROFESSOR_", "Professor"), Map.entry("Professor_", "Professor"),
            Map.entry("PROFESSOR ", "Professor"), Map.entry("Professor ", "Professor"),
            Map.entry("LORD______", "Lord"), Map.entry("Lord______", "Lord"), Map.entry("LORD      ", "Lord"),
            Map.entry("Lord      ", "Lord"), Map.entry("lord      ", "Lord"), Map.entry("lord______", "Lord"),
            Map.entry("LADY______", "Lady"), Map.entry("Lady______", "Lady"), Map.entry("LADY      ", "Lady"),
            Map.entry("Lady      ", "Lady"), Map.entry("lady      ", "Lady"), Map.entry("lady______", "Lady"),
            Map.entry("SIR_______", "Sir"), Map.entry("Sir_______", "Sir"), Map.entry("SIR       ", "Sir"),
            Map.entry("Sir       ", "Sir"), Map.entry("sir       ", "Sir"), Map.entry("sir_______", "Sir"));

    /** {@code STORED-UCTRANS} after STORE-TERM-DEF: the stub's INQUIRE TERMINAL UCTRANST value. */
    private static final String UCTRANS = "\0\0\u0003\u0087";

    @Override
    public String name() {
        return "BNK1CCS";
    }

    @Override
    public List<String> links() {
        return List.of("CRECUST");
    }

    @Override
    void converse(Terminal t) {
        BmsMap map = new BmsMap("BNK1CC", "BNK1CCM", "COMPANY", 55, "CUSTTIT", 10, "CHRISTN", 20, "CUSTINS", 2,
                "CUSTSN", 20, "CUSTAD1", 60, "CUSTAD2", 60, "CUSTAD3", 40, "DOBDD", 2, "DOBMM", 2, "DOBYY", 4,
                "SORTC", 6, "CUSTNO2", 10, "CREDSC", 3, "SCRDTDD", 2, "SCRDTMM", 2, "SCRDTYY", 4, "MESSAGE", 79,
                "DUMMY", 1);
        // WS-COMM-AREA (WS-COMM-DATA X, WS-COMM-TERM S9(8) COMP) starts as a space and binary zero.
        String wsCommArea = " \0\0\0\0";
        String storedUctrans = "\0\0\0\0";
        if (t.calen == 0) {
            map.clear();
            for (String f : List.of("CUSTTIT", "CHRISTN", "CUSTINS", "CUSTSN", "CUSTAD1", "CUSTAD2", "CUSTAD3",
                    "MESSAGE")) {
                map.set(f, "");
            }
            storedUctrans = UCTRANS;
            t.send(map, "ERASE", "CURSOR", "FREEKB");
            wsCommArea = " " + UCTRANS;
        } else if (t.aid == Terminal.PA1 || t.aid == Terminal.PA2 || t.aid == Terminal.PA3) {
            // CONTINUE
        } else if (t.aid == Terminal.PF3) {
            t.returnImmediate("OMEN");
        } else if (t.aid == Terminal.PF12) {
            t.sendText("Session Ended");
            t.end();
        } else if (t.aid == Terminal.CLEAR) {
            // SEND MAP('BNK1CCM') without MAPSET names no map that exists and has no RESP option: AEI? abend.
            t.task.event("UNHANDLED_RESP", "BNK1CCS", "SEND", "38", "0");
            throw new CicsAbend("AEI?", "BNK1CCS");
        } else if (t.aid == Terminal.ENTER) {
            wsCommArea = t.commarea(1, 5);
            if (!t.receive(map)) {
                throw t.mapFail("OCCS", "RM010 - RM010 (2) - RECEIVE MAP FAIL ");
            }
            if (edit(map)) {
                create(t, map);
            }
            t.send(map, "DATAONLY", "CURSOR", "ALARM", "FREEKB");
        } else {
            wsCommArea = t.commarea(1, 5);
            map.clear();
            map.set("MESSAGE", "Invalid key pressed.");
            t.send(map, "DATAONLY", "CURSOR", "ALARM", "FREEKB");
        }
        // LENGTH(248) of the 5-byte WS-COMM-AREA: the legacy task returns the working storage that
        // follows it in the GnuCOBOL image (STORED-UCTRANS, the DFHAID table, ...), reproduced here.
        t.returnTransid("OCCS", wsCommArea + "\0".repeat(11) + storedUctrans + "\0".repeat(12) + " "
                + "'_=WXh\"%>,123456789:#@" + "\0".repeat(32) + "\u000c" + "0000" + " ".repeat(42)
                + "+00000000".repeat(3) + " ".repeat(87));
    }

    /** EDIT-DATA: the field checks in source order; sets MESSAGE and returns false on the first failure. */
    static boolean edit(BmsMap map) {
        if (map.length("CUSTNO2") > 0) {
            map.set("MESSAGE", "Please clear screen before creating new user");
            return false;
        }
        String title = map.get("CUSTTIT");
        if (map.length("CUSTTIT") < 1 || title.chars().allMatch(c -> c == ' ')
                || title.chars().allMatch(c -> c == Cobol.LOW)) {
            map.set("MESSAGE", "Valid titles are: Mr,Mrs,Miss,Ms,Dr,Professor,Drs,Lord,Sir,Lady");
            return false;
        }
        map.set("MESSAGE", "");
        if (!TITLES.containsKey(title)) {
            map.set("MESSAGE", "Valid titles are: Mr,Mrs,Miss,Ms,Dr,Drs,Professor,Lord,Sir,Lady");
            return false;
        }
        map.set("CUSTTIT", TITLES.get(title));
        String christn = map.get("CHRISTN");
        String custsn = map.get("CUSTSN");
        String custad1 = map.get("CUSTAD1");
        String failure = null;
        if (map.length("CHRISTN") < 1 || christn.equals("_".repeat(20)) || christn.equals(" ".repeat(20))) {
            failure = "Please supply a valid First Name  ";
        } else if (map.length("CUSTSN") < 1 || custsn.equals("_".repeat(20)) || custsn.equals(" ".repeat(20))) {
            failure = "Please supply a valid Surname ";
        } else if (custad1.charAt(0) == '_' || map.length("CUSTAD1") < 1 || custad1.equals(" ".repeat(60))) {
            failure = "Please supply a valid Address Line 1 ";
        } else if (map.length("DOBDD") < 1 || map.get("DOBDD").equals("__")) {
            failure = "Please supply a valid Date of Birth DD";
        } else if (map.length("DOBMM") < 1 || map.get("DOBMM").equals("__")) {
            failure = "Please supply a valid Date of Birth MM";
        } else if (map.length("DOBYY") < 4 || map.get("DOBYY").equals("____")) {
            failure = "Please supply a valid Date of Birth YYYY";
        } else if (!Cobol.numeric(map.get("DOBDD"))) {
            failure = "Non numeric Date of Birth DD entered      ";
        } else if (!Cobol.numeric(map.get("DOBMM"))) {
            failure = "Non numeric Date of Birth MM entered      ";
        } else if (!Cobol.numeric(map.get("DOBYY"))) {
            failure = "Non numeric Date of Birth YYYY entered  ";
        } else if (Integer.parseInt(map.get("DOBDD")) < 1 || Integer.parseInt(map.get("DOBDD")) > 31) {
            failure = "Please supply a valid Date of Birth (DD)    ";
        } else if (Integer.parseInt(map.get("DOBMM")) < 1 || Integer.parseInt(map.get("DOBMM")) > 12) {
            failure = "Please supply a valid Date of Birth (MM)    ";
        }
        // The source's final 'Missing expected data.' check repeats length tests already failed above.
        if (failure != null) {
            map.set("MESSAGE", failure);
        }
        return failure == null;
    }

    private void create(Terminal t, BmsMap map) {
        CobolRecord parms = CobolRecord.initialized(Copybooks.CRECUST);
        parms.put("COMM-EYECATCHER", "CUST");
        parms.put("COMM-SUCCESS", "N");
        for (String f : List.of("CUSTTIT", "CHRISTN", "CUSTINS", "CUSTSN", "CUSTAD1", "CUSTAD2", "CUSTAD3")) {
            map.set(f, map.get(f).replace('_', ' '));
        }
        StringBuilder name = new StringBuilder();
        for (String f : List.of("CUSTTIT", "CHRISTN", "CUSTINS")) {
            String v = map.get(f);
            name.append(v.indexOf(' ') < 0 ? v : v.substring(0, v.indexOf(' '))).append(' ');
        }
        parms.put("COMM-NAME", name.append(map.get("CUSTSN")).toString());
        parms.put("COMM-ADDRESS", map.get("CUSTAD1") + map.get("CUSTAD2") + map.get("CUSTAD3"));
        parms.put("COMM-DATE-OF-BIRTH", map.get("DOBDD") + map.get("DOBMM") + map.get("DOBYY"));
        t.link("CRECUST", parms);
        if (parms.str("COMM-SUCCESS").equals("N")) {
            String fail = parms.str("COMM-FAIL-CODE");
            map.set("MESSAGE", fail.equals("O") ? "Sorry, customer is too old. Please check D.O.B."
                    : fail.equals("Y") ? "Sorry, customer D.O.B. is in the future."
                    : fail.equals("Z") ? "Sorry, customer D.O.B. is invalid."
                    : "Sorry but unable to create Customer record ");
        }
        if (parms.str("COMM-SUCCESS").equals("Y")) {
            map.set("MESSAGE", "The Customer record has been successfully created");
            map.set("SORTC", parms.str("COMM-SORTCODE"));
            map.set("CUSTNO2", parms.str("COMM-NUMBER"));
        }
        String dob = parms.str("COMM-DATE-OF-BIRTH");
        map.set("DOBYY", dob.substring(4, 8));
        map.set("DOBMM", dob.substring(2, 4));
        map.set("DOBDD", dob.substring(0, 2));
        String addr = parms.str("COMM-ADDRESS");
        map.set("CUSTAD1", addr.substring(0, 60));
        map.set("CUSTAD2", addr.substring(60, 120));
        map.set("CUSTAD3", addr.substring(120, 160));
        map.set("CREDSC", parms.str("COMM-CREDIT-SCORE"));
        String review = parms.str("COMM-CS-REVIEW-DATE");
        map.set("SCRDTDD", review.substring(0, 2));
        map.set("SCRDTMM", review.substring(2, 4));
        map.set("SCRDTYY", review.substring(4, 8));
    }
}
