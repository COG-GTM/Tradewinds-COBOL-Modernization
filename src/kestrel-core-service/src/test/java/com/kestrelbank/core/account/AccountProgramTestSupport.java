package com.kestrelbank.core.account;

import com.kestrelbank.core.cics.CicsTaskRunner;
import com.kestrelbank.core.data.Account;
import com.kestrelbank.core.data.AccountRepository;
import com.kestrelbank.core.data.SeedLoader;
import com.kestrelbank.core.support.ControlRecords;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/** Runs account programs as CICS tasks against the canonical Kestrel seed, re-seeded after each test. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
abstract class AccountProgramTestSupport {

    @Autowired
    CicsTaskRunner runner;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    AccountRepository accounts;

    @Autowired
    ControlRecords control;

    @Autowired
    SeedLoader seed;

    @AfterEach
    void reseed() {
        seed.reset();
    }

    /** Adds {@code count} SAVING accounts numbered from {@code firstNumber} for a customer. */
    void addAccounts(long customer, int count, int firstNumber) {
        for (int i = 0; i < count; i++) {
            accounts.insert(new Account("ACCT", String.format("%010d", customer), "987654",
                    String.format("%08d", firstNumber + i), "SAVING", new BigDecimal("1.00"),
                    LocalDate.of(2020, 1, 1), 0, LocalDate.of(2025, 12, 1), LocalDate.of(2026, 1, 1),
                    BigDecimal.TEN, BigDecimal.TEN));
        }
    }
}
