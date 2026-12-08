package com.kestrelbank.core.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

import com.kestrelbank.core.cics.CicsTaskRunner.TaskOutcome;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.data.AccountRepository;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DataAccessResourceFailureException;

/** Legacy SQLCODE error paths, forced by failing ACCOUNT reads. */
class AccountQueryFailureTest extends AccountProgramTestSupport {

    @SpyBean
    AccountRepository failingAccounts;

    @Test
    void inquireCustomerAccountsQueryFailureRollsBackWithFailCode2() {
        doThrow(new DataAccessResourceFailureException("cursor open failed")).when(failingAccounts)
                .findByCustomer(anyString(), anyString());

        TaskOutcome outcome = runner.run("INQACCCU", new Commarea().set(1L, "CUSTOMER-NUMBER"));

        assertThat(outcome.result().commarea().asMap()).containsEntry("COMM-SUCCESS", "N")
                .containsEntry("COMM-FAIL-CODE", "2").containsEntry("CUSTOMER-FOUND", "N")
                .containsEntry("NUMBER-OF-ACCOUNTS", 0L).containsEntry("ACCOUNT-DETAILS", List.of());
        assertThat(outcome.events()).containsExactly(List.of("LINK", "INQCUST", "269"),
                List.of("ROLLBACK", "INQACCCU"));
    }

    @Test
    void createAccountFailsWithCode9WhenAccountQueryFails() {
        doThrow(new DataAccessResourceFailureException("cursor open failed")).when(failingAccounts)
                .findByCustomer(anyString(), anyString());
        Commarea in = new Commarea().set("ACCT", "COMM-EYECATCHER").set(1L, "COMM-CUSTNO")
                .set(987654L, "COMM-KEY", "COMM-SORTCODE").set(0L, "COMM-KEY", "COMM-NUMBER")
                .set("SAVING", "COMM-ACC-TYPE").set(new BigDecimal("1.5"), "COMM-INT-RT")
                .set(250L, "COMM-OVERDR-LIM").set(BigDecimal.ZERO, "COMM-AVAIL-BAL")
                .set(BigDecimal.ZERO, "COMM-ACT-BAL");

        assertThat(runner.run("CREACC", in).result().commarea().asMap()).containsEntry("COMM-SUCCESS", "N")
                .containsEntry("COMM-FAIL-CODE", "9");
    }

    @Test
    void updateAccountReadFailureReturnsSuccessN() {
        doThrow(new DataAccessResourceFailureException("select failed")).when(failingAccounts)
                .find(anyString(), anyString());
        Commarea in = new Commarea().set("000000", "COMM-SCODE").set(1L, "COMM-ACCNO")
                .set("SAVING", "COMM-ACC-TYPE").set(new BigDecimal("0.5"), "COMM-INT-RATE")
                .set(300L, "COMM-OVERDRAFT").set(BigDecimal.ONE, "COMM-AVAIL-BAL")
                .set(BigDecimal.ONE, "COMM-ACTUAL-BAL");

        assertThat(runner.run("UPDACC", in).result().commarea().asMap()).containsEntry("COMM-SUCCESS", "N");
    }

    @Test
    void inquireAccountReadFailureAbendsHrac() {
        doThrow(new DataAccessResourceFailureException("select failed")).when(failingAccounts)
                .find(anyString(), anyString());

        assertThat(runner.run("INQACC", new Commarea().set(1L, "INQACC-ACCNO")).result().abend())
                .isEqualTo(new ProgramResult.Abend("HRAC", "INQACC"));
    }

    @Test
    void deleteAccountReadFailureAbendsHrac() {
        doThrow(new DataAccessResourceFailureException("select failed")).when(failingAccounts)
                .find(anyString(), anyString());

        assertThat(runner.run("DELACC", new Commarea().set(1L, "DELACC-ACCNO")).result().abend())
                .isEqualTo(new ProgramResult.Abend("HRAC", "DELACC"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ACCOUNT WHERE ACCOUNT_NUMBER = '00000001'",
                Integer.class)).isEqualTo(1);
    }
}
