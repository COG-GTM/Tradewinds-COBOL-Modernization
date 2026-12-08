package com.kestrelbank.core.data;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.support.ControlRecords;
import com.kestrelbank.core.support.SortCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class SeedLoaderTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CustomerRepository customers;

    @Autowired
    AccountRepository accounts;

    @Autowired
    ControlRecords control;

    @Test
    void Java_starts_from_the_canonical_legacy_seed_30_customers_76_accounts_8_proctran_4_control() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CUSTOMER", Integer.class)).isEqualTo(30);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ACCOUNT", Integer.class)).isEqualTo(76);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PROCTRAN", Integer.class)).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CONTROL", Integer.class)).isEqualTo(4);
    }

    @Test
    void Seed_customer_1_matches_the_BANKDATA_generated_record() {
        Customer c = customers.find(SortCode.VALUE, "0000000001").orElseThrow();

        assertThat(c.name()).isEqualTo("Drs Adam N Renton");
        assertThat(c.dateOfBirth()).isEqualTo(LocalDate.of(1967, 10, 21));
        assertThat(c.creditScore()).isEqualTo(397);
    }

    @Test
    void Seed_control_records_hold_the_last_customer_and_account_numbers() {
        assertThat(control.number("987654-CUSTOMER-LAST")).isEqualTo(30);
        assertThat(control.number("987654-ACCOUNT-LAST")).isEqualTo(76);
    }

    @Test
    void Account_balances_keep_two_decimal_places() {
        Account a = accounts.findByCustomer(SortCode.VALUE, "0000000001").get(0);

        assertThat(a.actualBalance().scale()).isEqualTo(2);
        assertThat(a.actualBalance()).isInstanceOf(BigDecimal.class);
    }
}
