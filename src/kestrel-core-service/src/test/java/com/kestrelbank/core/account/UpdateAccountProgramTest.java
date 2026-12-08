package com.kestrelbank.core.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.data.Account;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class UpdateAccountProgramTest extends AccountProgramTestSupport {

    private static Commarea request(long account, String type) {
        return new Commarea().set("000000", "COMM-SCODE").set(account, "COMM-ACCNO").set(type, "COMM-ACC-TYPE")
                .set(new BigDecimal("0.5"), "COMM-INT-RATE").set(300L, "COMM-OVERDRAFT")
                .set(BigDecimal.ONE, "COMM-AVAIL-BAL").set(BigDecimal.ONE, "COMM-ACTUAL-BAL");
    }

    @Test
    void updateAccountChangesTypeRateAndOverdraftOnly() {
        Account before = accounts.find("987654", "00000002").orElseThrow();

        Map<String, Object> out = runner.run("UPDACC", request(2, "CURRENT")).result().commarea().asMap();

        Account after = accounts.find("987654", "00000002").orElseThrow();
        assertThat(after.type()).isEqualTo("CURRENT");
        assertThat(after.interestRate()).isEqualByComparingTo("0.5");
        assertThat(after.overdraftLimit()).isEqualTo(300);
        assertThat(after.opened()).isEqualTo(before.opened());
        assertThat(after.customerNumber()).isEqualTo(before.customerNumber());
        assertThat(out).containsEntry("COMM-SUCCESS", "Y").containsEntry("COMM-ACC-TYPE", "CURRENT")
                .containsEntry("COMM-CUSTNO", "0000000001").containsEntry("COMM-OVERDRAFT", 300L)
                .containsEntry("COMM-LAST-STMT-DT", 1072021L);
    }

    @Test
    void updateAccountIgnoresCommareaBalances() {
        Map<String, Object> out = runner.run("UPDACC", request(3, "SAVING")).result().commarea().asMap();

        assertThat((BigDecimal) out.get("COMM-AVAIL-BAL")).isEqualByComparingTo("510249.31");
        assertThat((BigDecimal) out.get("COMM-ACTUAL-BAL")).isEqualByComparingTo("510249.31");
        assertThat(accounts.find("987654", "00000003").orElseThrow().actualBalance())
                .isEqualByComparingTo("510249.31");
    }

    @Test
    void updateAccountRejectsBlankType() {
        Map<String, Object> out = runner.run("UPDACC", request(2, "")).result().commarea().asMap();

        assertThat(out).containsEntry("COMM-SUCCESS", "N").doesNotContainKey("COMM-CUSTNO");
        assertThat(accounts.find("987654", "00000002").orElseThrow().type()).isEqualTo("SAVING");
    }

    @Test
    void updateAccountRejectsTypeStartingWithSpace() {
        Map<String, Object> out = runner.run("UPDACC", request(2, " CURRENT")).result().commarea().asMap();

        assertThat(out).containsEntry("COMM-SUCCESS", "N");
        assertThat(accounts.find("987654", "00000002").orElseThrow().type()).isEqualTo("SAVING");
    }

    @Test
    void updateAccountDoesNotValidateAccountType() {
        Map<String, Object> out = runner.run("UPDACC", request(2, "CHEQUE")).result().commarea().asMap();

        assertThat(out).containsEntry("COMM-SUCCESS", "Y").containsEntry("COMM-ACC-TYPE", "CHEQUE");
        assertThat(accounts.find("987654", "00000002").orElseThrow().type()).isEqualTo("CHEQUE");
    }

    @Test
    void updateAccountNotFoundSetsSuccessNAndInstallationSortcode() {
        Map<String, Object> out = runner.run("UPDACC", request(99999, "CURRENT")).result().commarea().asMap();

        assertThat(out).containsEntry("COMM-SUCCESS", "N").containsEntry("COMM-SCODE", "987654")
                .containsEntry("COMM-ACC-TYPE", "CURRENT");
    }

    @Test
    void updateAccountWritesNoProcTranRow() {
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM PROCTRAN", Long.class);

        runner.run("UPDACC", request(2, "CURRENT"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PROCTRAN", Long.class)).isEqualTo(before);
    }

    @Test
    void updateAccountReturnsTypeWithoutTrailingPadding() {
        Map<String, Object> out = runner.run("UPDACC", request(1L, "LOAN    ")).result().commarea().asMap();

        assertThat(out).containsEntry("COMM-SUCCESS", "Y").containsEntry("COMM-ACC-TYPE", "LOAN");
        assertThat(accounts.find("987654", "00000001").orElseThrow().type()).isEqualTo("LOAN");
    }
}
