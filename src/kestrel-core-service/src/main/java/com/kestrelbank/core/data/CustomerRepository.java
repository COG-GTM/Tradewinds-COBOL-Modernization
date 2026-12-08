package com.kestrelbank.core.data;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** CUSTOMER file operations (VSAM READ / WRITE / REWRITE / DELETE / browse by key). */
@Repository
public class CustomerRepository {

    private static final RowMapper<Customer> MAPPER = (rs, i) -> new Customer(
            Rows.value(rs, "CUSTOMER_EYECATCHER"), Rows.value(rs, "CUSTOMER_SORTCODE"),
            Rows.value(rs, "CUSTOMER_NUMBER"), Rows.value(rs, "CUSTOMER_NAME"), Rows.value(rs, "CUSTOMER_ADDRESS"),
            Rows.value(rs, "CUSTOMER_DATE_OF_BIRTH"), Rows.value(rs, "CUSTOMER_CREDIT_SCORE"),
            Rows.value(rs, "CUSTOMER_CS_REVIEW_DATE"));

    private final JdbcTemplate jdbc;

    public CustomerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Customer> find(String sortcode, String number) {
        return jdbc.query("SELECT * FROM CUSTOMER WHERE CUSTOMER_SORTCODE = ? AND CUSTOMER_NUMBER = ?",
                MAPPER, sortcode, number).stream().findFirst();
    }

    /** Customers in key order, starting at {@code fromNumber} (STARTBR GTEQ / READNEXT). */
    public List<Customer> browseFrom(String sortcode, String fromNumber, int limit) {
        return jdbc.query("SELECT * FROM CUSTOMER WHERE CUSTOMER_SORTCODE = ? AND CUSTOMER_NUMBER >= ? "
                + "ORDER BY CUSTOMER_NUMBER FETCH FIRST " + limit + " ROWS ONLY", MAPPER, sortcode, fromNumber);
    }

    /** Highest customer key at or below {@code toNumber} (STARTBR + READPREV). */
    public Optional<Customer> lastAtOrBelow(String sortcode, String toNumber) {
        return jdbc.query("SELECT * FROM CUSTOMER WHERE CUSTOMER_SORTCODE = ? AND CUSTOMER_NUMBER <= ? "
                + "ORDER BY CUSTOMER_NUMBER DESC FETCH FIRST 1 ROWS ONLY", MAPPER, sortcode, toNumber)
                .stream().findFirst();
    }

    public void insert(Customer c) {
        jdbc.update("INSERT INTO CUSTOMER (CUSTOMER_EYECATCHER, CUSTOMER_SORTCODE, CUSTOMER_NUMBER, CUSTOMER_NAME, "
                + "CUSTOMER_ADDRESS, CUSTOMER_DATE_OF_BIRTH, CUSTOMER_CREDIT_SCORE, CUSTOMER_CS_REVIEW_DATE) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)", c.eyecatcher(), c.sortcode(), c.number(), c.name(), c.address(),
                c.dateOfBirth(), c.creditScore(), c.csReviewDate());
    }

    public int update(Customer c) {
        return jdbc.update("UPDATE CUSTOMER SET CUSTOMER_EYECATCHER = ?, CUSTOMER_NAME = ?, CUSTOMER_ADDRESS = ?, "
                + "CUSTOMER_DATE_OF_BIRTH = ?, CUSTOMER_CREDIT_SCORE = ?, CUSTOMER_CS_REVIEW_DATE = ? "
                + "WHERE CUSTOMER_SORTCODE = ? AND CUSTOMER_NUMBER = ?", c.eyecatcher(), c.name(), c.address(),
                c.dateOfBirth(), c.creditScore(), c.csReviewDate(), c.sortcode(), c.number());
    }

    public int delete(String sortcode, String number) {
        return jdbc.update("DELETE FROM CUSTOMER WHERE CUSTOMER_SORTCODE = ? AND CUSTOMER_NUMBER = ?",
                sortcode, number);
    }
}
