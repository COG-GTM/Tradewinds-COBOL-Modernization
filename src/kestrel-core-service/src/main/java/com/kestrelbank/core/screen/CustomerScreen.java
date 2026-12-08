package com.kestrelbank.core.screen;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * BNK1DCS: display a customer (INQCUST), delete it with PF5 (DELCUS), or unprotect it with PF10
 * and apply the amendments with ENTER (UPDCUST); map BNK1DC, COMMAREA of 266 bytes.
 */
@Component
public class CustomerScreen extends ScreenProgram {

    static final List<String> TITLES =
            List.of("Professor", "Mr", "Mrs", "Miss", "Ms", "Dr", "Drs", "Lord", "Sir", "Lady");

    /** {@code STORED-UCTRANS}: the stub's INQUIRE TERMINAL UCTRANST value. */
    private static final String UCTRANS = "\0\0\u0003\u0087";

    @Override
    public String name() {
        return "BNK1DCS";
    }

    @Override
    public List<String> links() {
        return List.of("INQCUST", "DELCUS", "UPDCUST");
    }

    @Override
    void converse(Terminal t) {
        BmsMap map = new BmsMap("BNK1DC", "BNK1DCM", "COMPANY", 55, "CUSTNO", 10, "SORTC", 6, "CUSTNO2", 10,
                "CUSTNAM", 60, "CUSTAD1", 60, "CUSTAD2", 60, "CUSTAD3", 40, "DOBDD", 2, "DOBMM", 2, "DOBYY", 4,
                "CREDSC", 3, "SCRDTDD", 2, "SCRDTMM", 2, "SCRDTYY", 4, "MESSAGE", 79, "DUMMY", 1);
        StringBuilder dfh = new StringBuilder(t.commarea(1, 266));
        if (t.calen == 0) {
            map.clear();
            t.send(map, "ERASE", "CURSOR", "FREEKB");
            t.returnTransid("ODCS", UCTRANS + " ".repeat(240) + "0".repeat(19) + "   ");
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
        } else if (t.aid == Terminal.ENTER || t.aid == Terminal.PF5 || t.aid == Terminal.PF10) {
            processMap(t, map, dfh);
        } else {
            // The map was never received or cleared in this task: its storage is still spaces.
            map.fields().keySet().forEach(f -> map.set(f, ""));
            map.set("MESSAGE", "Invalid key pressed.");
            t.send(map, "DATAONLY", "CURSOR", "ALARM", "FREEKB");
        }
        // WS-COMM-DEL-SUCCESS / WS-COMM-DEL-FAIL-CD are never moved: they keep their initial spaces.
        t.returnTransid("ODCS", dfh.substring(0, 263) + "  " + dfh.charAt(265));
    }

    private void processMap(Terminal t, BmsMap map, StringBuilder dfh) {
        if (!t.receive(map)) {
            throw t.mapFail("ODCS", "RM010 - RECEIVE MAP FAIL ");
        }
        String inqScode = map.get("SORTC");
        boolean updating = dfh.charAt(265) == 'Y';
        if (t.aid == Terminal.ENTER && !updating && edit(map)) {
            getCustomer(t, map);
        }
        if (t.aid == Terminal.ENTER && updating && editUpdate(map)) {
            updateCustomer(t, map, dfh);
        }
        if (t.aid == Terminal.PF5) {
            boolean valid = edit(map);
            if (validate(map, inqScode) && valid) {
                deleteCustomer(t, map);
            }
        }
        if (t.aid == Terminal.PF10) {
            boolean valid = edit(map);
            if (validate(map, inqScode) && valid) {
                storeCustomer(map, dfh, 'Y');
                map.set("MESSAGE", "Amend data then press <ENTER>.");
            }
        }
        t.send(map, "DATAONLY", "CURSOR", "ALARM", "FREEKB");
    }

    /** EDIT-DATA: a customer number must be keyed; BIF DEEDIT keeps only its digits. */
    static boolean edit(BmsMap map) {
        String custno = map.get("CUSTNO");
        if (map.length("CUSTNO") == 0 || custno.chars().allMatch(c -> c == Cobol.LOW)) {
            map.set("MESSAGE", "Please enter a customer number.");
            return false;
        }
        map.set("CUSTNO", Cobol.deedit(custno));
        if (!Cobol.numeric(map.get("CUSTNO"))) {
            map.set("MESSAGE", "Please enter a customer number.");
            return false;
        }
        return true;
    }

    /** EDIT-DATA2: the amended name must start with a known title and the address must not be blank. */
    static boolean editUpdate(BmsMap map) {
        boolean valid = true;
        String name = map.get("CUSTNAM");
        int space = name.indexOf(' ');
        if (!TITLES.contains(Cobol.rtrim(Cobol.alpha(space < 0 ? name : name.substring(0, space), 9)))) {
            map.set("MESSAGE", "Valid titles are: Mr,Mrs,Miss,Ms,Dr,Professor,Drs,Lord,Sir,Lady");
            valid = false;
        }
        if ((map.get("CUSTAD1") + map.get("CUSTAD2") + map.get("CUSTAD3")).chars().allMatch(c -> c == ' ')) {
            map.set("MESSAGE", "Address must not be all spaces - please reenter");
            valid = false;
        }
        return valid;
    }

    /** VALIDATE-DATA: sort code 000000 and customer numbers 0 / 9999999999 cannot be deleted or updated. */
    static boolean validate(BmsMap map, String scode) {
        boolean valid = true;
        if (scode.equals("000000")) {
            map.set("MESSAGE", "The Sort code / Customer number combination is not VALID.");
            valid = false;
        }
        String custno = map.get("CUSTNO");
        if (custno.equals("0000000000") || custno.equals("9999999999")) {
            map.set("MESSAGE", "The customer number is not VALID.");
            valid = false;
        }
        return valid;
    }

    private void getCustomer(Terminal t, BmsMap map) {
        CobolRecord inq = CobolRecord.initialized(Copybooks.INQCUST);
        inq.put("INQCUST-CUSTNO", new BigDecimal(map.get("CUSTNO")));
        t.link("INQCUST", inq);
        if ((inq.str("INQCUST-NAME") + inq.str("INQCUST-ADDR")).chars().allMatch(c -> c == ' ')) {
            map.set("MESSAGE", "Sorry, but that customer number was not found.");
            for (String f : List.of("SORTC", "CUSTNO2", "CUSTNAM", "CUSTAD1", "CUSTAD2", "CUSTAD3", "DOBDD",
                    "DOBMM", "DOBYY", "CREDSC", "SCRDTDD", "SCRDTMM", "SCRDTYY")) {
                map.set(f, "");
            }
            return;
        }
        map.set("SORTC", inq.str("INQCUST-SCODE"));
        map.set("CUSTNO2", inq.str("INQCUST-CUSTNO"));
        map.set("CUSTNAM", inq.str("INQCUST-NAME"));
        String addr = inq.str("INQCUST-ADDR");
        map.set("CUSTAD1", addr.substring(0, 60));
        map.set("CUSTAD2", addr.substring(60, 120));
        map.set("CUSTAD3", addr.substring(120, 160));
        map.set("DOBDD", inq.str("INQCUST-DOB-DD"));
        map.set("DOBMM", inq.str("INQCUST-DOB-MM"));
        map.set("DOBYY", inq.str("INQCUST-DOB-YYYY"));
        map.set("CREDSC", inq.str("INQCUST-CREDIT-SCORE"));
        map.set("SCRDTDD", inq.str("INQCUST-CS-REVIEW-DD"));
        map.set("SCRDTMM", inq.str("INQCUST-CS-REVIEW-MM"));
        map.set("SCRDTYY", inq.str("INQCUST-CS-REVIEW-YYYY"));
        String custno = map.get("CUSTNO");
        map.set("MESSAGE", custno.equals("0000000000") || custno.equals("9999999999")
                ? "Customer lookup successful."
                : "Customer lookup successful. <PF5> to Delete. <PF10> to Update.");
    }

    private void deleteCustomer(Terminal t, BmsMap map) {
        CobolRecord del = CobolRecord.initialized(Copybooks.DELCUS);
        del.put("COMM-CUSTNO", map.get("CUSTNO2"));
        t.link("DELCUS", del);
        if (del.str("COMM-DEL-SUCCESS").equals("N")) {
            String fail = del.str("COMM-DEL-FAIL-CD");
            map.set("MESSAGE", fail.equals("1") ? "Sorry but that Cust no was not found. Customer NOT deleted."
                    : fail.equals("2") ? "Sorry but a datastore error occurred. Action NOT applied.  "
                    : fail.equals("3") ? "Sorry but a delete error occurred. Customer NOT deleted."
                    : "Sorry but an error occurred. Customer NOT deleted.");
            map.set("SORTC", del.str("COMM-SCODE"));
            return;
        }
        for (String f : List.of("SORTC", "CUSTNO2", "CUSTNAM", "CUSTAD1", "CUSTAD2", "CUSTAD3", "DOBDD", "DOBMM",
                "DOBYY", "CREDSC", "SCRDTDD", "SCRDTMM", "SCRDTYY")) {
            map.set(f, "");
        }
        map.set("MESSAGE", "Customer " + del.str("COMM-CUSTNO") + " and associated accounts were successfully"
                + " deleted.");
    }

    private void updateCustomer(Terminal t, BmsMap map, StringBuilder dfh) {
        CobolRecord upd = CobolRecord.initialized(Copybooks.UPDCUST);
        upd.put("COMM-SCODE", map.get("SORTC"));
        upd.put("COMM-CUSTNO", map.get("CUSTNO2"));
        upd.put("COMM-NAME", map.get("CUSTNAM"));
        upd.put("COMM-ADDR", map.get("CUSTAD1") + map.get("CUSTAD2") + map.get("CUSTAD3"));
        upd.put("COMM-DOB", map.get("DOBDD") + map.get("DOBMM") + map.get("DOBYY"));
        upd.put("COMM-CREDIT-SCORE", map.get("CREDSC"));
        upd.put("COMM-CS-REVIEW-DATE", map.get("SCRDTDD") + map.get("SCRDTMM") + map.get("SCRDTYY"));
        upd.put("COMM-UPD-SUCCESS", " ");
        upd.put("COMM-UPD-FAIL-CD", " ");
        t.link("UPDCUST", upd);
        if (upd.str("COMM-UPD-SUCCESS").equals("N")) {
            String fail = upd.str("COMM-UPD-FAIL-CD");
            map.set("MESSAGE", fail.equals("1") ? "Sorry but that Cust no was not found. Customer NOT updated."
                    : fail.equals("2") ? "Sorry but a datastore error occurred. Customer NOT updated."
                    : fail.equals("3") ? "Sorry but an update error occurred. Customer NOT updated."
                    : "Sorry but an unknown error occurred. Customer NOT updated.");
            map.set("SORTC", upd.str("COMM-SCODE"));
            return;
        }
        map.set("SORTC", upd.str("COMM-SCODE"));
        map.set("CUSTNO2", upd.str("COMM-CUSTNO"));
        map.set("CUSTNAM", upd.str("COMM-NAME"));
        String addr = upd.str("COMM-ADDR");
        map.set("CUSTAD1", addr.substring(0, 60));
        map.set("CUSTAD2", addr.substring(60, 120));
        map.set("CUSTAD3", addr.substring(120, 160));
        String dob = upd.str("COMM-DOB");
        map.set("DOBDD", dob.substring(0, 2));
        map.set("DOBMM", dob.substring(2, 4));
        map.set("DOBYY", dob.substring(4, 8));
        map.set("CREDSC", upd.str("COMM-CREDIT-SCORE"));
        String review = upd.str("COMM-CS-REVIEW-DATE");
        map.set("SCRDTDD", review.substring(0, 2));
        map.set("SCRDTMM", review.substring(2, 4));
        map.set("SCRDTYY", review.substring(4, 8));
        map.set("MESSAGE", "Customer " + upd.str("COMM-CUSTNO") + " was updated successfully");
        // PROT-CUST-DATA
        storeCustomer(map, dfh, 'N');
        map.set("CUSTNO", upd.str("COMM-CUSTNO"));
        map.set("CUSTNO2", upd.str("COMM-CUSTNO"));
    }

    /** UNPROT-CUST-DATA / PROT-CUST-DATA: the displayed customer into DFHCOMMAREA plus COMM-UPD. */
    private static void storeCustomer(BmsMap map, StringBuilder dfh, char update) {
        String customer = "CUST" + map.get("SORTC") + map.get("CUSTNO2") + map.get("CUSTNAM") + map.get("CUSTAD1")
                + map.get("CUSTAD2") + map.get("CUSTAD3") + map.get("DOBDD") + map.get("DOBMM") + map.get("DOBYY")
                + map.get("CREDSC") + map.get("SCRDTDD") + map.get("SCRDTMM") + map.get("SCRDTYY");
        dfh.replace(4, 263, customer);
        dfh.setCharAt(265, update);
    }
}
