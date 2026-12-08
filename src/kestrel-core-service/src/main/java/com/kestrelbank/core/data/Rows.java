package com.kestrelbank.core.data;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;

/** JDBC column reader shared by the repositories (CHAR columns come back blank-padded). */
final class Rows {

    private Rows() {
    }

    /** Column value with CHAR padding removed and SQL DATE as LocalDate. */
    @SuppressWarnings("unchecked")
    static <T> T value(ResultSet rs, String column) throws SQLException {
        Object v = rs.getObject(column);
        if (v instanceof String s) {
            return (T) s.stripTrailing();
        }
        if (v instanceof Date d) {
            return (T) d.toLocalDate();
        }
        return (T) v;
    }
}
