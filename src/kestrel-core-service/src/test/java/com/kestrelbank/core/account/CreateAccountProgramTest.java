package com.kestrelbank.core.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.CicsTaskRunner.TaskOutcome;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.TaskEnvironment;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CreateAccountProgramTest extends AccountProgramTestSupport {

    private static Commarea request(long customer, String type) {
        return new Commarea().set("ACCT", "COMM-EYECATCHER").set(customer, "COMM-CUSTNO")
                .set(987654L, "COMM-KEY", "COMM-SORTCODE").set(0L, "COMM-KEY", "COMM-NUMBER")
                .set(type, "COMM-ACC-TYPE").set(new BigDecimal("1.5"), "COMM-INT-RT").set(250L, "COMM-OVERDR-LIM")
                .set(BigDecimal.ZERO, "COMM-AVAIL-BAL").set(BigDecimal.ZERO, "COMM-ACT-BAL");
    }

    @Test
    void createAccountAllocatesNextNumberFromAccountLastControlRecord() {
        Map<String, Object> out = runner.run("CREACC", request(9, "CURRENT")).result().commarea().asMap();

        assertThat(out).containsEntry("COMM-SUCCESS", "Y").containsEntry("COMM-FAIL-CODE", "")
                .containsEntry("COMM-KEY", Map.of("COMM-SORTCODE", 987654L, "COMM-NUMBER", 77L));
        assertThat(control.number("987654-ACCOUNT-LAST")).isEqualTo(77);
        assertThat(control.number("987654-ACCOUNT-COUNT")).isEqualTo(77);
        assertThat(accounts.find("987654", "00000077")).get()
                .satisfies(a -> assertThat(a.customerNumber()).isEqualTo("0000000009"))
                .satisfies(a -> assertThat(a.overdraftLimit()).isEqualTo(250));
    }

    @Test
    void createAccountWritesOcaProcTranRowWithZeroAmount() {
        runner.run("CREACC", request(9, "CURRENT"));

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM PROCTRAN WHERE PROCTRAN_NUMBER = '00000077'");
        assertThat(row.get("PROCTRAN_TYPE").toString().trim()).isEqualTo("OCA");
        assertThat(row.get("PROCTRAN_DESC").toString().trim()).isEqualTo("0000000009CURRENT 1501202614022026");
        assertThat(row.get("PROCTRAN_REF").toString().trim()).isEqualTo("000000000100");
        assertThat((BigDecimal) row.get("PROCTRAN_AMOUNT")).isEqualByComparingTo("0");
    }

    @Test
    void createAccountOpensTodayWithNextStatementThirtyDaysLater() {
        TaskEnvironment leapFebruary = new TaskEnvironment(Instant.parse("2024-02-15T10:30:00Z"), 42, 100);

        Map<String, Object> out = runner.run("CREACC", request(9, "LOAN"), leapFebruary).result().commarea().asMap();

        assertThat(out).containsEntry("COMM-OPENED", 15022024L).containsEntry("COMM-LAST-STMT-DT", 15022024L)
                .containsEntry("COMM-NEXT-STMT-DT", 16032024L);
    }

    @Test
    void createAccountRejectsUnknownCustomerWithFailCode1() {
        Map<String, Object> out = runner.run("CREACC", request(999, "CURRENT")).result().commarea().asMap();

        assertThat(out).containsEntry("COMM-SUCCESS", "N").containsEntry("COMM-FAIL-CODE", "1");
        assertThat(control.number("987654-ACCOUNT-LAST")).isEqualTo(76);
    }

    @Test
    void createAccountRejectsTenthAccountForCustomer() {
        addAccounts(30, 9, 100);

        Map<String, Object> out = runner.run("CREACC", request(30, "SAVING")).result().commarea().asMap();

        assertThat(out).containsEntry("COMM-SUCCESS", "N").containsEntry("COMM-FAIL-CODE", "8")
                .containsEntry("COMM-KEY", Map.of("COMM-SORTCODE", 987654L, "COMM-NUMBER", 0L));
        assertThat(accounts.findByCustomer("987654", "0000000030")).hasSize(10);
        assertThat(control.number("987654-ACCOUNT-LAST")).isEqualTo(76);
    }

    @Test
    void createAccountAllowsNinthAccountForCustomer() {
        addAccounts(29, 7, 200);

        Map<String, Object> out = runner.run("CREACC", request(29, "CURRENT")).result().commarea().asMap();

        assertThat(out).containsEntry("COMM-SUCCESS", "Y");
        assertThat(accounts.findByCustomer("987654", "0000000029")).hasSize(9);
    }

    @Test
    void createAccountRejectsUnknownAccountTypeWithFailCodeA() {
        Map<String, Object> out = runner.run("CREACC", request(9, "CHEQUE")).result().commarea().asMap();

        assertThat(out).containsEntry("COMM-SUCCESS", "N").containsEntry("COMM-FAIL-CODE", "A");
        assertThat(control.number("987654-ACCOUNT-LAST")).isEqualTo(76);
    }

    @Test
    void createAccountTypeCheckIsCaseSensitive() {
        Map<String, Object> out = runner.run("CREACC", request(9, "isa")).result().commarea().asMap();

        assertThat(out).containsEntry("COMM-SUCCESS", "N").containsEntry("COMM-FAIL-CODE", "A");
    }

    @Test
    void createAccountAcceptsAnyTypeStartingWithAValidAccountType() {
        Map<String, Object> out = runner.run("CREACC", request(9, "ISAPLUS")).result().commarea().asMap();

        assertThat(out).containsEntry("COMM-SUCCESS", "Y");
        assertThat(accounts.find("987654", "00000077")).get()
                .satisfies(a -> assertThat(a.type()).isEqualTo("ISAPLUS"));
    }

    @Test
    void createAccountFailsWithCode9WhenAccountsCannotBeCounted() {
        Map<String, Object> out = runner.run("CREACC", request(9_999_999_999L, "CURRENT")).result().commarea()
                .asMap();

        assertThat(out).containsEntry("COMM-SUCCESS", "N").containsEntry("COMM-FAIL-CODE", "9");
    }

    @Test
    void createAccountChecksCustomerThenCountsAccountsThroughLinks() {
        TaskOutcome outcome = runner.run("CREACC", request(9, "CURRENT"));

        assertThat(outcome.events()).containsExactly(List.of("LINK", "INQCUST", "269"),
                List.of("LINK", "INQACCCU", "1985"), List.of("LINK", "INQCUST", "269"));
    }
}
