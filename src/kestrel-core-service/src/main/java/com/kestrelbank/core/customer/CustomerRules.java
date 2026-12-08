package com.kestrelbank.core.customer;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;

/** Field rules shared by the customer programs (title list, DDMMYYYY dates, PROCTRAN descriptions). */
final class CustomerRules {

    /** EVALUATE WS-UNSTR-TITLE in CRECUST P010 / UPDCUST P010 (blank counts as valid). */
    static final Set<String> ALLOWED_TITLES =
            Set.of("Professor", "Mr", "Mrs", "Miss", "Ms", "Dr", "Drs", "Lord", "Sir", "Lady", "");

    private CustomerRules() {
    }

    /** UNSTRING COMM-NAME DELIMITED BY SPACE INTO WS-UNSTR-TITLE (PIC X(9)), then the title EVALUATE. */
    static boolean hasAllowedTitle(String name) {
        int space = name.indexOf(' ');
        String title = space < 0 ? name : name.substring(0, space);
        return ALLOWED_TITLES.contains(title.length() > 9 ? title.substring(0, 9) : title);
    }

    /** A date as the PIC 9(8) DDMMYYYY the copybooks carry (zero when absent). */
    static int ddmmyyyy(LocalDate date) {
        if (date == null) {
            return 0;
        }
        return date.getDayOfMonth() * 1_000_000 + date.getMonthValue() * 10_000 + date.getYear();
    }

    /** A PIC 9(8) DDMMYYYY value as a date, or null when it is not a calendar date. */
    static LocalDate fromDdmmyyyy(long value) {
        try {
            return LocalDate.of((int) (value % 10_000), (int) (value / 10_000 % 100), (int) (value / 1_000_000));
        } catch (DateTimeException e) {
            return null;
        }
    }

    /**
     * PROCTRAN-DESC of the OCC / ODC customer rows: sort code (6), customer number (10), the first 14
     * characters of the name and the date of birth as DD/MM/YYYY.
     */
    static String customerProcTranDescription(String sortcode, String number, String name, long dob) {
        String d = String.format(Locale.ROOT, "%08d", dob);
        return String.format(Locale.ROOT, "%-6s%-10s%-14.14s%s/%s/%s", sortcode, number, name, d.substring(0, 2), d.substring(2, 4),
                d.substring(4, 8));
    }
}
