package com.kestrelbank.core.api;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;

/** Value formats of the Liberty JSON resources. */
final class LegacyFormat {

    static final String ERROR = "errorMessage";

    /** java.text.DateFormat.getDateInstance() / getDateTimeInstance() defaults on a US-locale Liberty server. */
    static final DateTimeFormatter LIBERTY_DATE = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(Locale.US);
    static final DateTimeFormatter LIBERTY_DATE_TIME = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
            .withLocale(Locale.US);

    private LegacyFormat() {
    }

    /** A COBOL DDMMYYYY date as java.sql.Date#toString (yyyy-mm-dd). */
    static String isoDate(BigDecimal ddmmyyyy) {
        long v = ddmmyyyy.longValue();
        long day = v / 1_000_000, month = v / 10_000 % 100, year = v % 10_000;
        return String.format("%04d-%02d-%02d", year, month, day);
    }
}
