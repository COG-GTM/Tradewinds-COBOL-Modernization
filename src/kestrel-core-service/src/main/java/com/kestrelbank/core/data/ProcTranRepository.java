package com.kestrelbank.core.data;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** DB2 PROCTRAN table (append-only processed-transaction log). */
@Repository
public class ProcTranRepository {

    private static final RowMapper<ProcTran> MAPPER = (rs, i) -> new ProcTran(
            Rows.value(rs, "PROCTRAN_EYECATCHER"), Rows.value(rs, "PROCTRAN_SORTCODE"), Rows.value(rs, "PROCTRAN_NUMBER"),
            Rows.value(rs, "PROCTRAN_DATE"), Rows.value(rs, "PROCTRAN_TIME"), Rows.value(rs, "PROCTRAN_REF"),
            Rows.value(rs, "PROCTRAN_TYPE"), Rows.value(rs, "PROCTRAN_DESC"), Rows.value(rs, "PROCTRAN_AMOUNT"));

    private final JdbcTemplate jdbc;

    public ProcTranRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(ProcTran p) {
        jdbc.update("INSERT INTO PROCTRAN (PROCTRAN_EYECATCHER, PROCTRAN_SORTCODE, PROCTRAN_NUMBER, PROCTRAN_DATE, "
                + "PROCTRAN_TIME, PROCTRAN_REF, PROCTRAN_TYPE, PROCTRAN_DESC, PROCTRAN_AMOUNT) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", p.eyecatcher(), p.sortcode(), p.number(), p.date(), p.time(),
                p.ref(), p.type(), p.description(), p.amount());
    }

    public List<ProcTran> findAll() {
        return jdbc.query("SELECT * FROM PROCTRAN ORDER BY PROCTRAN_ID", MAPPER);
    }
}
