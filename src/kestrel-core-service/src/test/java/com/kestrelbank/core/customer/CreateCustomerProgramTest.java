package com.kestrelbank.core.customer;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.CicsTaskRunner;
import com.kestrelbank.core.cics.CicsTaskRunner.TaskOutcome;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.TaskEnvironment;
import com.kestrelbank.core.data.Customer;
import com.kestrelbank.core.data.CustomerRepository;
import com.kestrelbank.core.data.SeedLoader;
import com.kestrelbank.core.support.ControlRecords;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class CreateCustomerProgramTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-01-15T10:30:00Z");

    @Autowired
    CicsTaskRunner runner;

    @Autowired
    SeedLoader seed;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CustomerRepository customers;

    @Autowired
    ControlRecords control;

    @AfterEach
    void reseed() {
        seed.reset();
    }

    private static Commarea newCustomer(String name, int dob) {
        return new Commarea().set("CUST", "COMM-EYECATCHER").set(987654, "COMM-KEY", "COMM-SORTCODE")
                .set(0, "COMM-KEY", "COMM-NUMBER").set(name, "COMM-NAME")
                .set("1 Bletchley Park, Milton Keynes", "COMM-ADDRESS").set(dob, "COMM-DATE-OF-BIRTH");
    }

    private TaskOutcome create(String name, int dob) {
        return runner.run("CRECUST", newCustomer(name, dob), new TaskEnvironment(FIXED_TIME, 42, 100));
    }

    @Test
    void createCustomerRejectsTitleNotInAllowedList() {
        TaskOutcome outcome = create("Captain Jack Sparrow", 1011980);

        assertThat(outcome.result().commarea().getString("COMM-SUCCESS")).isEqualTo("N");
        assertThat(outcome.result().commarea().getString("COMM-FAIL-CODE")).isEqualTo("T");
        assertThat(outcome.events()).isEmpty();
        assertThat(control.number(CreateCustomerProgram.CUSTOMER_LAST)).isEqualTo(30);
    }

    @Test
    void createCustomerRunsFiveCreditAgencyChildTasksThenFetchesEachAfterTheThreeSecondWait() {
        List<List<String>> events = create("Mr Alan T Turing", 23061912).events();

        assertThat(events).hasSize(20);
        assertThat(events.subList(0, 3)).containsExactly(
                List.of("RUN_TRANSID", "OCR1", "CIPCREDCHANN", "CHILDTKN00000001"),
                List.of("LINK", "CRDTAGY1", "0"),
                List.of("CHILD_DONE", "CHILDTKN00000001", "CRDTAGY1", "2.000"));
        assertThat(events.subList(15, 20)).containsExactly(
                List.of("FETCH_CHILD", "CHILDTKN00000001", "OCR1"),
                List.of("FETCH_CHILD", "CHILDTKN00000002", "OCR2"),
                List.of("FETCH_CHILD", "CHILDTKN00000003", "OCR3"),
                List.of("FETCH_CHILD", "CHILDTKN00000004", "OCR4"),
                List.of("FETCH_CHILD", "CHILDTKN00000005", "OCR5"));
    }

    @Test
    void createCustomerCreditScoreIsTheIntegerAverageOfTheAgencyScores() {
        Commarea c = create("Mr Alan T Turing", 23061912).result().commarea();

        // agencies (task 101-105, seed 42) score 404, 825, 994, 487, 656 -> 3366 / 5 = 673
        assertThat(c.get("COMM-CREDIT-SCORE")).isEqualTo(673);
    }

    @Test
    void creditAgencyChildTaskNumberIsTheParentTaskNumberPlusTheAgencyNumber() {
        Commarea c = runner.run("CRECUST", newCustomer("Mr Alan T Turing", 23061912),
                new TaskEnvironment(FIXED_TIME, 1234, 500)).result().commarea();

        assertThat(c.get("COMM-CREDIT-SCORE")).isEqualTo(528);
        assertThat(c.get("COMM-CS-REVIEW-DATE")).isEqualTo(27012026);
    }

    @Test
    void createCustomerReviewDateIsTodayPlusOneToTwentyDaysFromRandomOfTheTaskNumber() {
        Commarea c = create("Mr Alan T Turing", 23061912).result().commarea();

        assertThat(c.get("COMM-CS-REVIEW-DATE")).isEqualTo(30012026);
    }

    @Test
    void createCustomerAllocatesTheNextCustomerNumberAndUpdatesTheControlRecords() {
        Commarea c = create("Mr Alan T Turing", 23061912).result().commarea();

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("Y");
        assertThat(c.getString("COMM-FAIL-CODE")).isEmpty();
        assertThat(c.get("COMM-KEY", "COMM-NUMBER")).isEqualTo(31L);
        assertThat(control.number(CreateCustomerProgram.CUSTOMER_LAST)).isEqualTo(31);
        assertThat(control.number(CreateCustomerProgram.CUSTOMER_COUNT)).isEqualTo(31);
        assertThat(customers.find("987654", "0000000031")).contains(new Customer("CUST", "987654", "0000000031",
                "Mr Alan T Turing", "1 Bletchley Park, Milton Keynes", LocalDate.of(1912, 6, 23), 673,
                LocalDate.of(2026, 1, 30)));
    }

    @Test
    void createCustomerWritesAnOccProcTranRowTimedAfterTheCreditCheckWait() {
        create("Mr Alan T Turing", 23061912);

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM PROCTRAN WHERE PROCTRAN_TYPE = 'OCC'");
        assertThat(row.get("PROCTRAN_NUMBER")).isEqualTo("00000000");
        assertThat(row.get("PROCTRAN_TIME")).isEqualTo("103003");
        assertThat(row.get("PROCTRAN_REF")).isEqualTo("000000000100");
        assertThat(row.get("PROCTRAN_DESC")).isEqualTo("9876540000000031Mr Alan T Turi23/06/1912");
        assertThat(((java.math.BigDecimal) row.get("PROCTRAN_AMOUNT")).signum()).isZero();
    }

    @Test
    void createCustomerRunsTheCreditCheckBeforeTheDateOfBirthCheck() {
        TaskOutcome outcome = create("Mr Future B Born", 1012030);
        Commarea c = outcome.result().commarea();

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("N");
        assertThat(c.getString("COMM-FAIL-CODE")).isEqualTo("Y");
        assertThat(c.get("COMM-CREDIT-SCORE")).isEqualTo(673);
        assertThat(c.get("COMM-CS-REVIEW-DATE")).isEqualTo(30012026);
        assertThat(outcome.events()).hasSize(20);
        assertThat(control.number(CreateCustomerProgram.CUSTOMER_LAST)).isEqualTo(30);
    }

    @Test
    void createCustomerRejectsBirthYearBefore1601WithFailCodeO() {
        assertThat(create("Mr Old A Timer", 28061491).result().commarea().getString("COMM-FAIL-CODE"))
                .isEqualTo("O");
    }

    @Test
    void createCustomerRejectsDateOfBirthThatIsNotACalendarDateWithFailCodeZ() {
        assertThat(create("Ms Bad M Month", 15131990).result().commarea().getString("COMM-FAIL-CODE"))
                .isEqualTo("Z");
    }

    @Test
    void createCustomerRejectsCustomersOlderThan150WithFailCodeO() {
        assertThat(create("Mr Very O Old", 1011800).result().commarea().getString("COMM-FAIL-CODE"))
                .isEqualTo("O");
    }

    @Test
    void createCustomerWhoseNumberIsAlreadyOnFileFailsWithCode1AfterBumpingTheLastCustomerCounter() {
        jdbc.update("UPDATE CONTROL SET CONTROL_VALUE_NUM = 29 WHERE CONTROL_NAME = ?",
                CreateCustomerProgram.CUSTOMER_LAST);

        Commarea c = create("Mr Alan T Turing", 23061912).result().commarea();

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("N");
        assertThat(c.getString("COMM-FAIL-CODE")).isEqualTo("1");
        assertThat(c.get("COMM-KEY", "COMM-NUMBER")).isEqualTo(30L);
        assertThat(control.number(CreateCustomerProgram.CUSTOMER_LAST)).isEqualTo(30);
        assertThat(control.number(CreateCustomerProgram.CUSTOMER_COUNT)).isEqualTo(30);
    }
}
