package com.kestrelbank.core.data;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** DB2 ACCOUNT table operations used by the account and payment programs. */
@Repository
public class AccountRepository {

    private static final RowMapper<Account> MAPPER = (rs, i) -> new Account(
            Rows.value(rs, "ACCOUNT_EYECATCHER"), Rows.value(rs, "ACCOUNT_CUSTOMER_NUMBER"),
            Rows.value(rs, "ACCOUNT_SORTCODE"), Rows.value(rs, "ACCOUNT_NUMBER"), Rows.value(rs, "ACCOUNT_TYPE"),
            Rows.value(rs, "ACCOUNT_INTEREST_RATE"), Rows.value(rs, "ACCOUNT_OPENED"),
            Rows.value(rs, "ACCOUNT_OVERDRAFT_LIMIT"), Rows.value(rs, "ACCOUNT_LAST_STATEMENT"),
            Rows.value(rs, "ACCOUNT_NEXT_STATEMENT"), Rows.value(rs, "ACCOUNT_AVAILABLE_BALANCE"),
            Rows.value(rs, "ACCOUNT_ACTUAL_BALANCE"));

    private final JdbcTemplate jdbc;

    public AccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Account> find(String sortcode, String number) {
        return jdbc.query("SELECT * FROM ACCOUNT WHERE ACCOUNT_SORTCODE = ? AND ACCOUNT_NUMBER = ?",
                MAPPER, sortcode, number).stream().findFirst();
    }

    /** Accounts of one customer in account-number order (the INQACCCU cursor). */
    public List<Account> findByCustomer(String sortcode, String customerNumber) {
        return jdbc.query("SELECT * FROM ACCOUNT WHERE ACCOUNT_SORTCODE = ? AND ACCOUNT_CUSTOMER_NUMBER = ? "
                + "ORDER BY ACCOUNT_NUMBER", MAPPER, sortcode, customerNumber);
    }

    public void insert(Account a) {
        jdbc.update("INSERT INTO ACCOUNT (ACCOUNT_EYECATCHER, ACCOUNT_CUSTOMER_NUMBER, ACCOUNT_SORTCODE, "
                + "ACCOUNT_NUMBER, ACCOUNT_TYPE, ACCOUNT_INTEREST_RATE, ACCOUNT_OPENED, ACCOUNT_OVERDRAFT_LIMIT, "
                + "ACCOUNT_LAST_STATEMENT, ACCOUNT_NEXT_STATEMENT, ACCOUNT_AVAILABLE_BALANCE, ACCOUNT_ACTUAL_BALANCE) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", a.eyecatcher(), a.customerNumber(), a.sortcode(),
                a.number(), a.type(), a.interestRate(), a.opened(), a.overdraftLimit(), a.lastStatement(),
                a.nextStatement(), a.availableBalance(), a.actualBalance());
    }

    public int update(Account a) {
        return jdbc.update("UPDATE ACCOUNT SET ACCOUNT_EYECATCHER = ?, ACCOUNT_CUSTOMER_NUMBER = ?, ACCOUNT_TYPE = ?, "
                + "ACCOUNT_INTEREST_RATE = ?, ACCOUNT_OPENED = ?, ACCOUNT_OVERDRAFT_LIMIT = ?, "
                + "ACCOUNT_LAST_STATEMENT = ?, ACCOUNT_NEXT_STATEMENT = ?, ACCOUNT_AVAILABLE_BALANCE = ?, "
                + "ACCOUNT_ACTUAL_BALANCE = ? WHERE ACCOUNT_SORTCODE = ? AND ACCOUNT_NUMBER = ?", a.eyecatcher(),
                a.customerNumber(), a.type(), a.interestRate(), a.opened(), a.overdraftLimit(), a.lastStatement(),
                a.nextStatement(), a.availableBalance(), a.actualBalance(), a.sortcode(), a.number());
    }

    public int delete(String sortcode, String number) {
        return jdbc.update("DELETE FROM ACCOUNT WHERE ACCOUNT_SORTCODE = ? AND ACCOUNT_NUMBER = ?",
                sortcode, number);
    }
}
