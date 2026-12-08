package com.kestrelbank.core.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.abend.AbendFile;
import com.kestrelbank.core.cics.CicsTaskRunner.TaskOutcome;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.data.ProcTran;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** XFRFUN legacy rules (src/base/cobol_src/XFRFUN.cbl). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class TransferProgramTest extends PaymentTestSupport {

    private static final List<String> ROLLBACK = List.of("ROLLBACK", "XFRFUN");

    @Autowired
    AbendFile abendFile;

    @AfterEach
    void clearAbendFile() {
        abendFile.clear();
    }

    @Test
    void transferDebitsFromAndCreditsToBothBalancesAndWritesTfrRow() {
        TaskOutcome outcome = run("XFRFUN", transfer(1, 2, "250.00"));
        Commarea c = outcome.result().commarea();

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("Y");
        assertThat(c.getString("COMM-FAIL-CODE")).isEmpty();
        assertThat(c.getNumber("COMM-FAVBAL")).isEqualByComparingTo("623125.58");
        assertThat(c.getNumber("COMM-FACTBAL")).isEqualByComparingTo("623125.58");
        assertThat(c.getNumber("COMM-TAVBAL")).isEqualByComparingTo("329536.06");
        assertThat(c.getNumber("COMM-TACTBAL")).isEqualByComparingTo("329536.06");
        assertThat(account(1).actualBalance()).isEqualByComparingTo("623125.58");
        assertThat(account(2).actualBalance()).isEqualByComparingTo("329536.06");
        ProcTran row = newProcTranRows().get(0);
        assertThat(row.type()).isEqualTo("TFR");
        assertThat(row.number()).isEqualTo("00000001");
        assertThat(row.description()).isEqualTo("TRANSFER                  98765400000002");
        assertThat(row.amount()).isEqualByComparingTo("250.00");
        assertThat(row.ref()).isEqualTo("000000000100");
    }

    @Test
    void transferFromHigherToLowerAccountLocksToAccountFirstAndStillSucceeds() {
        Commarea c = run("XFRFUN", transfer(9, 5, "1.00")).result().commarea();

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("Y");
        assertThat(account(9).availableBalance()).isEqualByComparingTo("932839.50");
        assertThat(account(5).availableBalance()).isEqualByComparingTo("211073.75");
        assertThat(newProcTranRows().get(0).number()).isEqualTo("00000009");
    }

    @Test
    void transferHasNoFundsCheckAndMayOverdrawFromAccount() {
        Commarea c = run("XFRFUN", transfer(76, 1, "600.00")).result().commarea();

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("Y");
        assertThat(account(76).availableBalance()).isEqualByComparingTo("-600.00");
    }

    @Test
    void transferOfZeroAmountFailsWithCode4() {
        Commarea c = run("XFRFUN", transfer(1, 2, "0.00")).result().commarea();

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("N");
        assertThat(c.getString("COMM-FAIL-CODE")).isEqualTo("4");
        assertThat(newProcTranRows()).isEmpty();
    }

    @Test
    void transferOfNegativeAmountFailsWithCode4() {
        Commarea c = run("XFRFUN", transfer(1, 2, "-5.00")).result().commarea();

        assertThat(c.getString("COMM-FAIL-CODE")).isEqualTo("4");
        assertThat(account(1).availableBalance()).isEqualByComparingTo("623375.58");
    }

    @Test
    void transferOfSmallestPositiveAmountSucceeds() {
        run("XFRFUN", transfer(2, 1, "0.01"));

        assertThat(account(1).availableBalance()).isEqualByComparingTo("623375.59");
        assertThat(account(2).availableBalance()).isEqualByComparingTo("329286.05");
    }

    @Test
    void transferToSameAccountLinksAbndprocAndAbendsSame() {
        TaskOutcome outcome = run("XFRFUN", transfer(3, 3, "10.00"));

        assertThat(outcome.result().abend().code()).isEqualTo("SAME");
        assertThat(outcome.result().abend().program()).isEqualTo("XFRFUN");
        assertThat(outcome.result().commarea().getString("COMM-SUCCESS")).isEqualTo("N");
        assertThat(outcome.events().get(0)).containsExactly("LINK", "ABNDPROC", "681");
        assertThat(outcome.events().get(1).get(2)).isEqualTo("\\x009wF\\x18\\x00\\x00\\x0c0100CBSAHARNCBSA"
                + "15/01/202610:30:30SAMEXFRFUN  +00000000+00000000+00000000"
                + "UAD010 - Cannot transfer to the same account  EIBRESP=+00000000 RESP2=+00000000");
        assertThat(abendFile.records()).hasSize(1);
        assertThat(account(3).availableBalance()).isEqualByComparingTo("510249.31");
    }

    @Test
    void fromAccountNotFoundFailsWithCode1AndRollsBackOnce() {
        TaskOutcome outcome = run("XFRFUN", transfer(99998, 99999, "1.00"));

        assertThat(outcome.result().commarea().getString("COMM-FAIL-CODE")).isEqualTo("1");
        assertThat(outcome.events()).containsExactly(ROLLBACK);
    }

    @Test
    void fromAccountNotFoundAfterToAccountUpdateRollsBackToAccountButReturnsItsNewBalance() {
        TaskOutcome outcome = run("XFRFUN", transfer(99999, 1, "1.00"));
        Commarea c = outcome.result().commarea();

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("N");
        assertThat(c.getString("COMM-FAIL-CODE")).isEqualTo("1");
        assertThat(c.getNumber("COMM-TAVBAL")).isEqualByComparingTo("623376.58");
        assertThat(account(1).availableBalance()).isEqualByComparingTo("623375.58");
        assertThat(outcome.events()).containsExactly(ROLLBACK);
        assertThat(newProcTranRows()).isEmpty();
    }

    @Test
    void toAccountNotFoundFailsWithCode2AndRollsBackTwiceUndoingFromUpdate() {
        TaskOutcome outcome = run("XFRFUN", transfer(1, 99999, "1.00"));
        Commarea c = outcome.result().commarea();

        assertThat(c.getString("COMM-FAIL-CODE")).isEqualTo("2");
        assertThat(c.getNumber("COMM-FAVBAL")).isEqualByComparingTo("623374.58");
        assertThat(account(1).availableBalance()).isEqualByComparingTo("623375.58");
        assertThat(outcome.events()).containsExactly(ROLLBACK, ROLLBACK);
        assertThat(newProcTranRows()).isEmpty();
    }

    @Test
    void toAccountNotFoundWhenLockedFirstFailsWithCode2AndRollsBackTwice() {
        TaskOutcome outcome = run("XFRFUN", transfer(1, 0, "1.00"));

        assertThat(outcome.result().commarea().getString("COMM-FAIL-CODE")).isEqualTo("2");
        assertThat(outcome.result().commarea().getNumber("COMM-FAVBAL")).isEqualByComparingTo("0");
        assertThat(outcome.events()).containsExactly(ROLLBACK, ROLLBACK);
    }
}
