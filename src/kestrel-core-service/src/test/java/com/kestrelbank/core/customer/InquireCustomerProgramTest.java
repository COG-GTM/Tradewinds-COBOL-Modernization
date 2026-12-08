package com.kestrelbank.core.customer;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.CicsTaskRunner;
import com.kestrelbank.core.cics.CicsTaskRunner.TaskOutcome;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.data.SeedLoader;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class InquireCustomerProgramTest {

    @Autowired
    CicsTaskRunner runner;

    @Autowired
    SeedLoader seed;

    @Autowired
    JdbcTemplate jdbc;

    @AfterEach
    void reseed() {
        seed.reset();
    }

    private Commarea inquire(long customer) {
        TaskOutcome outcome = runner.run("INQCUST", new Commarea().set("987654", "INQCUST-SCODE")
                .set(customer, "INQCUST-CUSTNO"));
        assertThat(outcome.result().abend()).isNull();
        return outcome.result().commarea();
    }

    @Test
    void inquireCustomerReturnsTheStoredRecordWithDobAndReviewDateSplitIntoDayMonthYear() {
        Commarea c = inquire(1);

        assertThat(c.getString("INQCUST-INQ-SUCCESS")).isEqualTo("Y");
        assertThat(c.getString("INQCUST-INQ-FAIL-CD")).isEqualTo("0");
        assertThat(c.getString("INQCUST-EYE")).isEqualTo("CUST");
        assertThat(c.getString("INQCUST-NAME")).isEqualTo("Drs Adam N Renton");
        assertThat(c.get("INQCUST-DOB")).isEqualTo(
                Map.of("INQCUST-DOB-DD", 21, "INQCUST-DOB-MM", 10, "INQCUST-DOB-YYYY", 1967));
        assertThat(c.get("INQCUST-CS-REVIEW-DT")).isEqualTo(
                Map.of("INQCUST-CS-REVIEW-DD", 4, "INQCUST-CS-REVIEW-MM", 2, "INQCUST-CS-REVIEW-YYYY", 2026));
        assertThat(c.get("INQCUST-CREDIT-SCORE")).isEqualTo(397);
    }

    @Test
    void inquireCustomerNotFoundFailsWithCode1AndBlanksNameAndAddress() {
        Commarea c = inquire(999);

        assertThat(c.getString("INQCUST-INQ-SUCCESS")).isEqualTo("N");
        assertThat(c.getString("INQCUST-INQ-FAIL-CD")).isEqualTo("1");
        assertThat(c.getString("INQCUST-NAME")).isEmpty();
        assertThat(c.getString("INQCUST-ADDR")).isEmpty();
    }

    @Test
    void inquireCustomerNumber9999999999ReturnsTheLastCustomerOnFile() {
        Commarea c = inquire(InquireCustomerProgram.LAST_CUSTOMER);

        assertThat(c.getString("INQCUST-INQ-SUCCESS")).isEqualTo("Y");
        assertThat(c.get("INQCUST-CUSTNO")).isEqualTo(30L);
    }

    @Test
    void inquireCustomerNumberZeroPicksARandomCustomerWhichTheLegacyArithmeticAlwaysMakesCustomer1() {
        Commarea c = inquire(InquireCustomerProgram.RANDOM_CUSTOMER);

        assertThat(c.getString("INQCUST-INQ-SUCCESS")).isEqualTo("Y");
        assertThat(c.get("INQCUST-CUSTNO")).isEqualTo(1L);
    }

    @Test
    void inquireCustomerRandomLookupGivesUpWithCode1AfterTheRetryLimit() {
        jdbc.update("DELETE FROM CUSTOMER WHERE CUSTOMER_NUMBER = '0000000001'");

        Commarea c = inquire(InquireCustomerProgram.RANDOM_CUSTOMER);

        assertThat(c.getString("INQCUST-INQ-SUCCESS")).isEqualTo("N");
        assertThat(c.getString("INQCUST-INQ-FAIL-CD")).isEqualTo("1");
    }

    @Test
    void inquireCustomerLastCustomerOnAnEmptyFileReadsTheControlRecordKeyAndAbendsCvr1() {
        jdbc.update("DELETE FROM CUSTOMER");

        TaskOutcome outcome = runner.run("INQCUST", new Commarea().set("987654", "INQCUST-SCODE")
                .set(InquireCustomerProgram.LAST_CUSTOMER, "INQCUST-CUSTNO"));

        assertThat(outcome.result().abend().code()).isEqualTo("CVR1");
    }

    @Test
    void inquireCustomerRandomCustomerOnAnEmptyFileFailsWithCode1AfterTheRetries() {
        jdbc.update("DELETE FROM CUSTOMER");

        Commarea c = inquire(InquireCustomerProgram.RANDOM_CUSTOMER);

        assertThat(c.getString("INQCUST-INQ-SUCCESS")).isEqualTo("N");
        assertThat(c.getString("INQCUST-INQ-FAIL-CD")).isEqualTo("1");
    }

    @Test
    void inquireCustomerFindsCustomersWhateverTheJvmLocale() {
        Locale saved = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"));
        try {
            Commarea c = inquire(17);

            assertThat(c.getString("INQCUST-INQ-SUCCESS")).isEqualTo("Y");
        } finally {
            Locale.setDefault(saved);
        }
    }

    @Test
    void inquireCustomerChangesNoData() {
        int proctran = jdbc.queryForObject("SELECT COUNT(*) FROM PROCTRAN", Integer.class);

        inquire(17);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PROCTRAN", Integer.class)).isEqualTo(proctran);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CUSTOMER", Integer.class)).isEqualTo(30);
    }
}
