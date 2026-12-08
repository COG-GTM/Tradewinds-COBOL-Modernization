package com.kestrelbank.core.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.CicsTaskRunner.TaskOutcome;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramResult;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InquireAccountProgramTest extends AccountProgramTestSupport {

    @Test
    void inquireAccountReturnsStoredAccountWithDatesAsDdmmyyyy() {
        Map<String, Object> out = runner.run("INQACC", new Commarea().set(987654L, "INQACC-SCODE")
                .set(1L, "INQACC-ACCNO")).result().commarea().asMap();

        assertThat(out).containsEntry("INQACC-SUCCESS", "Y").containsEntry("INQACC-EYE", "ACCT")
                .containsEntry("INQACC-CUSTNO", 1L).containsEntry("INQACC-SCODE", 987654L)
                .containsEntry("INQACC-ACCNO", 1L).containsEntry("INQACC-ACC-TYPE", "ISA")
                .containsEntry("INQACC-OPENED", 21101967L).containsEntry("INQACC-OVERDRAFT", 0L)
                .containsEntry("INQACC-LAST-STMT-DT", 1072021L).containsEntry("INQACC-NEXT-STMT-DT", 1082021L);
        assertThat((BigDecimal) out.get("INQACC-INT-RATE")).isEqualByComparingTo("2.10");
        assertThat((BigDecimal) out.get("INQACC-ACTUAL-BAL")).isEqualByComparingTo("623375.58");
    }

    @Test
    void inquireAccountNotFoundSetsSuccessNAndLeavesCommareaAsReceived() {
        Map<String, Object> out = runner.run("INQACC", new Commarea().set("XXXX", "INQACC-EYE")
                .set(0L, "INQACC-SCODE").set(99999L, "INQACC-ACCNO")).result().commarea().asMap();

        assertThat(out).isEqualTo(Map.of("INQACC-EYE", "XXXX", "INQACC-SCODE", 0L, "INQACC-ACCNO", 99999L,
                "INQACC-SUCCESS", "N"));
    }

    @Test
    void inquireAccount99999999ReturnsHighestNumberedAccount() {
        Map<String, Object> out = runner.run("INQACC", new Commarea().set(99999999L, "INQACC-ACCNO"))
                .result().commarea().asMap();

        assertThat(out).containsEntry("INQACC-ACCNO", 76L).containsEntry("INQACC-SUCCESS", "Y");
    }

    @Test
    void inquireAccountWithBlankAccountTypeIsTreatedAsNotFound() {
        jdbc.update("UPDATE ACCOUNT SET ACCOUNT_TYPE = '' WHERE ACCOUNT_NUMBER = '00000003'");

        Map<String, Object> out = runner.run("INQACC", new Commarea().set(3L, "INQACC-ACCNO"))
                .result().commarea().asMap();

        assertThat(out).isEqualTo(Map.of("INQACC-ACCNO", 3L, "INQACC-SUCCESS", "N"));
    }

    @Test
    void inquireAccountLooksUpAccountsWithAsciiDigitsInAnyLocale() {
        Locale original = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("ar-EG"));
        try {
            Map<String, Object> out = runner.run("INQACC", new Commarea().set(3L, "INQACC-ACCNO"))
                    .result().commarea().asMap();

            assertThat(out).containsEntry("INQACC-SUCCESS", "Y").containsEntry("INQACC-ACCNO", 3L);
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    void inquireLastAccountWithNoAccountsAbendsHncs() {
        jdbc.update("DELETE FROM ACCOUNT");

        TaskOutcome outcome = runner.run("INQACC", new Commarea().set(99999999L, "INQACC-ACCNO"));

        assertThat(outcome.result().abend()).isEqualTo(new ProgramResult.Abend("HNCS", "INQACC"));
    }
}
