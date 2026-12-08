package com.kestrelbank.core.parity;

import java.sql.Date;
import java.sql.ResultSetMetaData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * All rows of the four core tables, normalised like the legacy harness snapshot (CHAR padding
 * stripped, dates as ISO strings). PROCTRAN is in insertion order without its surrogate id.
 */
@Component
public class DbSnapshot {

    private static final Map<String, String> TABLES = Map.of(
            "CUSTOMER", "CUSTOMER_SORTCODE, CUSTOMER_NUMBER",
            "ACCOUNT", "ACCOUNT_SORTCODE, ACCOUNT_NUMBER",
            "PROCTRAN", "PROCTRAN_ID",
            "CONTROL", "CONTROL_NAME");

    private final JdbcTemplate jdbc;

    public DbSnapshot(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, List<Map<String, Object>>> take() {
        Map<String, List<Map<String, Object>>> snap = new LinkedHashMap<>();
        TABLES.forEach((table, order) -> snap.put(table, jdbc.query("SELECT * FROM " + table + " ORDER BY " + order,
                (rs, i) -> {
                    ResultSetMetaData md = rs.getMetaData();
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int c = 1; c <= md.getColumnCount(); c++) {
                        String name = md.getColumnLabel(c).toUpperCase(Locale.ROOT);
                        Object v = rs.getObject(c);
                        if (!name.equals("PROCTRAN_ID")) {
                            row.put(name, v instanceof String s ? s.stripTrailing()
                                    : v instanceof Date d ? d.toLocalDate().toString() : v);
                        }
                    }
                    return row;
                })));
        return snap;
    }

}
