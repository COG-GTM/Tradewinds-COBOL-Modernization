package com.kestrelbank.core.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.CicsTaskRunner.TaskOutcome;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.data.ProcTran;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** DBCRFUN legacy rules (src/base/cobol_src/DBCRFUN.cbl). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class DebitCreditProgramTest extends PaymentTestSupport {

    private static final int PAYMENT_API = 496;
    private static final int TELLER = 0;

    private Commarea dbcr(Map<String, Object> in) {
        TaskOutcome outcome = run("DBCRFUN", in);
        assertThat(outcome.result().abend()).isNull();
        return outcome.result().commarea();
    }

    private static void assertFailed(Commarea c, String failCode) {
        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("N");
        assertThat(c.getString("COMM-FAIL-CODE")).isEqualTo(failCode);
    }

    @Test
    void sortCodeIsForcedToInstallationSortCode() {
        Commarea c = dbcr(pay(1, "1.00", TELLER));

        assertThat(c.getNumber("COMM-SORTC")).isEqualByComparingTo("987654");
    }

    @Test
    void tellerCreditAddsAmountToBothBalancesAndWritesCreCounterReceivedRow() {
        Commarea c = dbcr(pay(1, "100.00", TELLER));

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("Y");
        assertThat(c.getString("COMM-FAIL-CODE")).isEqualTo("0");
        assertThat(c.getNumber("COMM-AV-BAL")).isEqualByComparingTo("623475.58");
        assertThat(c.getNumber("COMM-ACT-BAL")).isEqualByComparingTo("623475.58");
        assertThat(account(1).availableBalance()).isEqualByComparingTo("623475.58");
        assertThat(account(1).actualBalance()).isEqualByComparingTo("623475.58");
        ProcTran row = newProcTranRows().get(0);
        assertThat(row.type()).isEqualTo("CRE");
        assertThat(row.description().trim()).isEqualTo("COUNTER RECVED");
        assertThat(row.amount()).isEqualByComparingTo("100.00");
    }

    @Test
    void tellerDebitWritesDebCounterWithdrawalRowWithNegativeAmount() {
        Commarea c = dbcr(pay(7, "-55.55", TELLER));

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("Y");
        assertThat(c.getNumber("COMM-AV-BAL")).isEqualByComparingTo("311684.47");
        ProcTran row = newProcTranRows().get(0);
        assertThat(row.type()).isEqualTo("DEB");
        assertThat(row.description().trim()).isEqualTo("COUNTER WTHDRW");
        assertThat(row.amount()).isEqualByComparingTo("-55.55");
    }

    @Test
    void tellerDebitHasNoFundsCheckAndMayOverdrawBeyondOverdraftLimit() {
        Commarea c = dbcr(pay(76, "-600.00", TELLER));

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("Y");
        assertThat(account(76).availableBalance()).isEqualByComparingTo("-600.00");
    }

    @Test
    void paymentApiCreditWritesPcrRowDescribedByFirst14BytesOfOrigin() {
        Map<String, Object> in = pay(9, "1.01", PAYMENT_API);
        @SuppressWarnings("unchecked")
        Map<String, Object> origin = (Map<String, Object>) in.get("COMM-ORIGIN");
        origin.put("COMM-APPLID", "KESTPAY1");
        origin.put("COMM-USERID", "PAYUSER9");

        Commarea c = dbcr(in);

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("Y");
        ProcTran row = newProcTranRows().get(0);
        assertThat(row.type()).isEqualTo("PCR");
        assertThat(row.description().trim()).isEqualTo("KESTPAY1PAYUSE");
    }

    @Test
    void paymentApiDebitWritesPdrRow() {
        Commarea c = dbcr(pay(11, "-10.00", PAYMENT_API));

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("Y");
        assertThat(c.getNumber("COMM-AV-BAL")).isEqualByComparingTo("956247.97");
        assertThat(newProcTranRows().get(0).type()).isEqualTo("PDR");
    }

    @Test
    void paymentApiDebitRejectedWhenAvailableBalanceWouldGoNegative() {
        Commarea c = dbcr(pay(76, "-600.00", PAYMENT_API));

        assertFailed(c, "3");
        assertThat(account(76).availableBalance()).isEqualByComparingTo("0.00");
        assertThat(newProcTranRows()).isEmpty();
    }

    @Test
    void paymentApiDebitIgnoresOverdraftLimit() {
        assertFailed(dbcr(pay(76, "-400.00", PAYMENT_API)), "3");
        assertFailed(dbcr(pay(3, "-510249.32", PAYMENT_API)), "3");
        assertThat(account(3).overdraftLimit()).isEqualTo(100);
    }

    @Test
    void paymentApiDebitOfExactAvailableBalanceIsAllowed() {
        Commarea c = dbcr(pay(3, "-510249.31", PAYMENT_API));

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("Y");
        assertThat(account(3).availableBalance()).isEqualByComparingTo("0.00");
    }

    @Test
    void paymentApiDebitRejectedForMortgageAccount() {
        assertFailed(dbcr(pay(74, "-10.00", PAYMENT_API)), "4");
        assertThat(account(74).availableBalance()).isEqualByComparingTo("-150000.00");
    }

    @Test
    void paymentApiDebitRejectedForLoanAccount() {
        assertFailed(dbcr(pay(4, "-10.00", PAYMENT_API)), "4");
    }

    @Test
    void paymentApiCreditRejectedForLoanAccount() {
        assertFailed(dbcr(pay(4, "10.00", PAYMENT_API)), "4");
        assertThat(newProcTranRows()).isEmpty();
    }

    @Test
    void paymentApiCreditRejectedForMortgageAccount() {
        assertFailed(dbcr(pay(74, "10.00", PAYMENT_API)), "4");
    }

    @Test
    void tellerMayCreditLoanAccountAndDebitMortgageAccount() {
        assertThat(dbcr(pay(4, "10.00", TELLER)).getString("COMM-SUCCESS")).isEqualTo("Y");
        assertThat(dbcr(pay(74, "-10.00", TELLER)).getString("COMM-SUCCESS")).isEqualTo("Y");
        assertThat(account(74).actualBalance()).isEqualByComparingTo("-150010.00");
    }

    @Test
    void accountNotFoundSetsFailCode1AndLeavesBalancesUntouched() {
        Commarea c = dbcr(pay(99999, "-1.00", TELLER));

        assertFailed(c, "1");
        assertThat(c.getNumber("COMM-AV-BAL")).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(newProcTranRows()).isEmpty();
    }

    @Test
    void zeroAmountIsTreatedAsCreditAndStillWritesCreRow() {
        Commarea c = dbcr(pay(1, "0.00", TELLER));

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("Y");
        ProcTran row = newProcTranRows().get(0);
        assertThat(row.type()).isEqualTo("CRE");
        assertThat(row.amount()).isEqualByComparingTo("0.00");
    }

    @Test
    void procTranRowCarriesTaskNumberReferenceAndPinnedDateTime() {
        dbcr(pay(1, "1.00", TELLER));

        ProcTran row = newProcTranRows().get(0);
        assertThat(row.eyecatcher()).isEqualTo("PRTR");
        assertThat(row.sortcode()).isEqualTo("987654");
        assertThat(row.number()).isEqualTo("00000001");
        assertThat(row.ref()).isEqualTo("000000000100");
        assertThat(row.date()).isEqualTo(LocalDate.of(2026, 1, 15));
        assertThat(row.time()).isEqualTo("103000");
    }

    @Test
    void concurrentCreditsToSameAccountDoNotLoseBalanceUpdates() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<TaskOutcome>> outcomes = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                outcomes.add(pool.submit(() -> run("DBCRFUN", pay(1, "1.00", TELLER))));
            }
            for (Future<TaskOutcome> outcome : outcomes) {
                assertThat(outcome.get().result().commarea().getString("COMM-SUCCESS")).isEqualTo("Y");
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(30, TimeUnit.SECONDS);
        }

        assertThat(account(1).availableBalance()).isEqualByComparingTo("623415.58");
        assertThat(newProcTranRows()).hasSize(40);
    }

    @Test
    void accountNumberIsTheFirst8BytesOfCommAccnoForLookupAndProcTran() {
        Map<String, Object> in = pay(1, "1.00", TELLER);
        in.put("COMM-ACCNO", "0000000199");

        Commarea c = dbcr(in);

        assertThat(c.getString("COMM-SUCCESS")).isEqualTo("Y");
        assertThat(account(1).availableBalance()).isEqualByComparingTo("623376.58");
        assertThat(newProcTranRows().get(0).number()).isEqualTo("00000001");
    }
}
