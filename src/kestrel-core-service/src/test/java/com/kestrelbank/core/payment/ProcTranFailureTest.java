package com.kestrelbank.core.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import com.kestrelbank.core.abend.AbendFile;
import com.kestrelbank.core.cics.CicsTaskRunner.TaskOutcome;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.data.ProcTranRepository;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DataIntegrityViolationException;

/** PROCTRAN INSERT failures (SQLCODE not 0) in DBCRFUN and XFRFUN. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ProcTranFailureTest extends PaymentTestSupport {

    @SpyBean
    ProcTranRepository failingProcTrans;

    @Autowired
    AbendFile abendFile;

    @BeforeEach
    void failProcTranInserts() {
        doThrow(new DataIntegrityViolationException("PROCTRAN insert rejected")).when(failingProcTrans).insert(any());
    }

    @AfterEach
    void clearAbendFile() {
        abendFile.clear();
    }

    @Test
    void debitCreditProcTranFailureRollsBackBalanceUpdateAndKeepsFailCode0() {
        TaskOutcome outcome = run("DBCRFUN", pay(1, "100.00", 0));
        Commarea c = outcome.result().commarea();

        assertThat(outcome.result().abend()).isNull();
        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("N");
        assertThat(c.getString("COMM-FAIL-CODE")).isEqualTo("0");
        assertThat(c.getNumber("COMM-AV-BAL")).isEqualByComparingTo("623475.58");
        assertThat(outcome.events()).containsExactly(List.of("ROLLBACK", "DBCRFUN"));
        assertThat(account(1).availableBalance()).isEqualByComparingTo("623375.58");
    }

    @Test
    void transferProcTranFailureLinksAbndprocAndAbendsWpcdBackingOutBothUpdates() {
        TaskOutcome outcome = run("XFRFUN", transfer(1, 2, "250.00"));

        assertThat(outcome.result().abend().code()).isEqualTo("WPCD");
        assertThat(outcome.events().get(0)).containsExactly("LINK", "ABNDPROC", "681");
        assertThat(outcome.events().get(1).get(2)).contains("WPCDXFRFUN").contains("WTPD010 - Unable to WRITE");
        assertThat(account(1).availableBalance()).isEqualByComparingTo("623375.58");
        assertThat(account(2).availableBalance()).isEqualByComparingTo("329286.06");
    }
}
