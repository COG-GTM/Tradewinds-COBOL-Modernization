package com.kestrelbank.core.support;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Named counters / control records in table CONTROL, e.g. {@code 987654-ACCOUNT-LAST} (DB2
 * CONTROL rows used by CREACC) and {@code 987654-CUSTOMER-LAST} (the VSAM customer control record).
 * Callers serialise updates with {@code TaskContext.enq(...)} as the COBOL does.
 */
@Component
public class ControlRecords {

    private final JdbcTemplate jdbc;

    public ControlRecords(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long number(String name) {
        List<Long> v = jdbc.queryForList("SELECT CONTROL_VALUE_NUM FROM CONTROL WHERE CONTROL_NAME = ?",
                Long.class, name);
        if (v.isEmpty()) {
            throw new IllegalStateException("Control record " + name + " not found");
        }
        return v.get(0) == null ? 0 : v.get(0);
    }

    public void setNumber(String name, long value) {
        jdbc.update("UPDATE CONTROL SET CONTROL_VALUE_NUM = ? WHERE CONTROL_NAME = ?", value, name);
    }

    /** Increments the counter and returns the new value. */
    public long increment(String name) {
        if (jdbc.update("UPDATE CONTROL SET CONTROL_VALUE_NUM = CONTROL_VALUE_NUM + 1 WHERE CONTROL_NAME = ?",
                name) != 1) {
            throw new IllegalStateException("Control record " + name + " not found");
        }
        return number(name);
    }

    public String string(String name) {
        List<String> v = jdbc.queryForList("SELECT CONTROL_VALUE_STR FROM CONTROL WHERE CONTROL_NAME = ?",
                String.class, name);
        return v.isEmpty() || v.get(0) == null ? "" : v.get(0).stripTrailing();
    }

    public void setString(String name, String value) {
        jdbc.update("UPDATE CONTROL SET CONTROL_VALUE_STR = ? WHERE CONTROL_NAME = ?", value, name);
    }
}
