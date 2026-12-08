package com.kestrelbank.core.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.CicsTaskRunner.TaskOutcome;
import com.kestrelbank.core.cics.Commarea;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InquireCustomerAccountsProgramTest extends AccountProgramTestSupport {

    @Test
    void inquireCustomerAccountsListsAccountsInAccountNumberOrder() {
        TaskOutcome outcome = runner.run("INQACCCU", new Commarea().set(1L, "CUSTOMER-NUMBER"));
        Map<String, Object> out = outcome.result().commarea().asMap();

        assertThat(out).containsEntry("NUMBER-OF-ACCOUNTS", 4L).containsEntry("COMM-SUCCESS", "Y")
                .containsEntry("COMM-FAIL-CODE", "0").containsEntry("CUSTOMER-FOUND", "Y");
        assertThat(((List<?>) out.get("ACCOUNT-DETAILS")).stream()
                .<Object>map(d -> ((Map<?, ?>) d).get("COMM-ACCNO")).toList())
                .containsExactly(1L, 2L, 3L, 4L);
        assertThat(outcome.events()).containsExactly(List.of("LINK", "INQCUST", "269"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void inquireCustomerAccountsReturnsCustomerNumberAndSortcodeAsText() {
        Map<String, Object> out = runner.run("INQACCCU", new Commarea().set(19L, "CUSTOMER-NUMBER"))
                .result().commarea().asMap();

        assertThat(out).containsEntry("NUMBER-OF-ACCOUNTS", 1L);
        assertThat((Map<String, Object>) ((List<?>) out.get("ACCOUNT-DETAILS")).get(0))
                .containsEntry("COMM-CUSTNO", "0000000019").containsEntry("COMM-SCODE", "987654")
                .containsEntry("COMM-ACCNO", 50L);
    }

    @Test
    void inquireCustomerAccountsUnknownCustomerFailsWithCode1() {
        TaskOutcome outcome = runner.run("INQACCCU", new Commarea().set(999L, "CUSTOMER-NUMBER"));

        assertThat(outcome.result().commarea().asMap()).containsEntry("NUMBER-OF-ACCOUNTS", 0L)
                .containsEntry("COMM-SUCCESS", "N").containsEntry("COMM-FAIL-CODE", "1")
                .containsEntry("CUSTOMER-FOUND", "N").containsEntry("ACCOUNT-DETAILS", List.of());
        assertThat(outcome.events()).containsExactly(List.of("LINK", "INQCUST", "269"));
    }

    @Test
    void inquireCustomerAccountsCustomerZeroAndAllNinesAreNotFoundWithoutInqcust() {
        for (long customer : new long[] {0L, 9_999_999_999L}) {
            TaskOutcome outcome = runner.run("INQACCCU", new Commarea().set(customer, "CUSTOMER-NUMBER"));

            assertThat(outcome.result().commarea().asMap()).containsEntry("COMM-SUCCESS", "N")
                    .containsEntry("COMM-FAIL-CODE", "1").containsEntry("CUSTOMER-FOUND", "N");
            assertThat(outcome.events()).isEmpty();
        }
    }

    @Test
    void inquireCustomerAccountsCustomerWithNoAccountsSucceeds() {
        jdbc.update("DELETE FROM ACCOUNT WHERE ACCOUNT_CUSTOMER_NUMBER = '0000000030'");

        Map<String, Object> out = runner.run("INQACCCU", new Commarea().set(30L, "CUSTOMER-NUMBER"))
                .result().commarea().asMap();

        assertThat(out).containsEntry("NUMBER-OF-ACCOUNTS", 0L).containsEntry("COMM-SUCCESS", "Y")
                .containsEntry("COMM-FAIL-CODE", "0").containsEntry("CUSTOMER-FOUND", "Y");
    }

    @Test
    void inquireCustomerAccountsReturnsAtMostTwentyAccounts() {
        addAccounts(30, 25, 300);

        Map<String, Object> out = runner.run("INQACCCU", new Commarea().set(30L, "CUSTOMER-NUMBER"))
                .result().commarea().asMap();

        assertThat(out).containsEntry("NUMBER-OF-ACCOUNTS", 20L).containsEntry("COMM-SUCCESS", "Y");
        assertThat(out.get("ACCOUNT-DETAILS")).asList().hasSize(20);
    }
}
