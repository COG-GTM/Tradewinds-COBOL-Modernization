package com.kestrelbank.core.customer;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.CicsTaskRunner;
import com.kestrelbank.core.cics.CicsTaskRunner.TaskOutcome;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.data.AccountRepository;
import com.kestrelbank.core.data.CustomerRepository;
import com.kestrelbank.core.data.SeedLoader;
import com.kestrelbank.core.support.EnqueueManager;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class DeleteCustomerProgramTest {

    @Autowired
    CicsTaskRunner runner;

    @Autowired
    SeedLoader seed;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CustomerRepository customers;

    @Autowired
    AccountRepository accounts;

    @Autowired
    EnqueueManager enqueues;

    @AfterEach
    void reseed() {
        seed.reset();
    }

    private TaskOutcome delete(String custno) {
        return runner.run("DELCUS", new Commarea().set("CUST", "COMM-EYE").set("987654", "COMM-SCODE")
                .set(custno, "COMM-CUSTNO"));
    }

    @Test
    void deleteCustomerNotFoundReturnsTheInqcustFailCodeAndDeletesNothing() {
        TaskOutcome outcome = delete("0000000999");

        assertThat(outcome.result().commarea().getString("COMM-DEL-SUCCESS")).isEqualTo("N");
        assertThat(outcome.result().commarea().getString("COMM-DEL-FAIL-CD")).isEqualTo("1");
        assertThat(outcome.events()).containsExactly(List.of("LINK", "INQCUST", "269"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CUSTOMER", Integer.class)).isEqualTo(30);
    }

    @Test
    void deleteCustomerDeletesEveryAccountOfTheCustomerThroughTheLocalDelaccLogic() {
        TaskOutcome outcome = delete("0000000005");

        assertThat(accounts.findByCustomer("987654", "0000000005")).isEmpty();
        assertThat(outcome.events()).containsExactly(List.of("LINK", "INQCUST", "269"),
                List.of("LINK", "INQACCCU", "1985"), List.of("LINK", "INQCUST", "269"),
                List.of("LINK", "DELACC", "126"), List.of("LINK", "DELACC", "126"));
    }

    @Test
    void deleteCustomerWritesAnOdaProcTranPerAccountWithStatementDatesAndTheActualBalance() {
        delete("0000000009");

        Map<String, Object> oda = jdbc.queryForMap("SELECT * FROM PROCTRAN WHERE PROCTRAN_TYPE = 'ODA'");
        assertThat(oda.get("PROCTRAN_NUMBER")).isEqualTo("00000026");
        assertThat(oda.get("PROCTRAN_DESC")).isEqualTo("0000000009ISA     0107202101082021DELETE");
        assertThat((BigDecimal) oda.get("PROCTRAN_AMOUNT")).isEqualByComparingTo("77897.10");
        assertThat(oda.get("PROCTRAN_REF")).isEqualTo("000000000100");
    }

    @Test
    void deleteCustomerTakesThePaymentAccountEnqBeforeReadingTheClosingBalance() throws Exception {
        String lock = "ACCOUNT-987654-00000026";
        enqueues.acquire(lock);
        CompletableFuture<TaskOutcome> deletion = new CompletableFuture<>();
        Thread worker = new Thread(() -> {
            try {
                deletion.complete(delete("0000000009"));
            } catch (Throwable t) {
                deletion.completeExceptionally(t);
            }
        });
        try {
            worker.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (worker.getState() != Thread.State.WAITING || Arrays.stream(worker.getStackTrace())
                    .noneMatch(f -> f.getClassName().equals(EnqueueManager.class.getName())
                            && f.getMethodName().equals("acquire"))) {
                assertThat(!deletion.isDone() && System.nanoTime() < deadline)
                        .as("DELCUS must block on the account ENQ").isTrue();
                Thread.sleep(10);
            }
            jdbc.update("UPDATE ACCOUNT SET ACCOUNT_ACTUAL_BALANCE = ACCOUNT_ACTUAL_BALANCE + 100.00 "
                    + "WHERE ACCOUNT_SORTCODE = '987654' AND ACCOUNT_NUMBER = '00000026'");
        } finally {
            enqueues.release(lock);
            worker.join(TimeUnit.SECONDS.toMillis(10));
        }

        assertThat(deletion.get(10, TimeUnit.SECONDS).result().commarea().getString("COMM-DEL-SUCCESS"))
                .isEqualTo("Y");
        assertThat(jdbc.queryForObject("SELECT PROCTRAN_AMOUNT FROM PROCTRAN WHERE PROCTRAN_TYPE = 'ODA'",
                BigDecimal.class)).isEqualByComparingTo("77997.10");
    }

    @Test
    void deleteCustomerWritesAnOdcProcTranWithSortcodeNumberFirst14NameCharsAndDob() {
        delete("0000000009");

        Map<String, Object> odc = jdbc.queryForMap("SELECT * FROM PROCTRAN WHERE PROCTRAN_TYPE = 'ODC'");
        assertThat(odc.get("PROCTRAN_NUMBER")).isEqualTo("00000000");
        assertThat(odc.get("PROCTRAN_DESC")).isEqualTo("9876540000000009Sir Patricia Q14/09/1921");
        assertThat((BigDecimal) odc.get("PROCTRAN_AMOUNT")).isEqualByComparingTo("0");
    }

    @Test
    void deleteCustomerDeletesTheCustomerAndReturnsTheDeletedRecordInTheCommarea() {
        Commarea c = delete("0000000009").result().commarea();

        assertThat(customers.find("987654", "0000000009")).isEmpty();
        assertThat(c.getString("COMM-DEL-SUCCESS")).isEqualTo("Y");
        assertThat(c.getString("COMM-DEL-FAIL-CD")).isEmpty();
        assertThat(c.getString("COMM-NAME")).isEqualTo("Sir Patricia Q Corbett");
        assertThat(c.get("COMM-DOB")).isEqualTo(14091921);
        assertThat(c.get("COMM-CS-REVIEW-DATE")).isEqualTo(30012026);
    }

    @Test
    void deleteCustomerWithNoAccountsOnlyWritesTheOdcRow() {
        jdbc.update("DELETE FROM ACCOUNT WHERE ACCOUNT_CUSTOMER_NUMBER = '0000000030'");

        delete("0000000030");

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PROCTRAN WHERE PROCTRAN_TYPE = 'ODA'", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PROCTRAN WHERE PROCTRAN_TYPE = 'ODC'", Integer.class))
                .isEqualTo(1);
    }
}
