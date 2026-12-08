package com.kestrelbank.core.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.kestrelbank.core.cics.ProgramRegistry;
import com.kestrelbank.core.data.SeedLoader;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Every REST endpoint end to end over HTTP against the merged program ports, on the profile's
 * database (H2 by default, PostgreSQL with -Pkestrel-postgres), from the canonical seed.
 * Expected values are the legacy transcripts' outputs (baseline/transcripts).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RestApiIntegrationTest {

    @Autowired
    TestRestTemplate http;

    @Autowired
    SeedLoader seed;

    @Autowired
    ProgramRegistry registry;

    @BeforeEach
    void reseed() {
        seed.reset();
    }

    private void ported(String... programs) {
        for (String p : programs) {
            assumeTrue(registry.find(p).isPresent(), p + " is not merged into this branch yet");
        }
    }

    private ResponseEntity<Map<String, Object>> call(HttpMethod method, String path, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange(path, method, new HttpEntity<>(body, headers),
                new ParameterizedTypeReference<Map<String, Object>>() {
                });
    }

    private static void assertError(ResponseEntity<Map<String, Object>> r, int status, String message) {
        assertThat(r.getStatusCode().value()).isEqualTo(status);
        assertThat(r.getBody()).containsExactly(Map.entry("errorMessage", message));
    }

    private static double num(Object v) {
        return ((Number) v).doubleValue();
    }

    @Test
    void GET_customer_returns_the_INQCUST_record_with_a_zero_padded_id_and_liberty_dates() {
        ported("INQCUST");
        var r = call(HttpMethod.GET, "/customer/1", null);
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody()).containsExactly(Map.entry("sortCode", "987654"), Map.entry("id", "0000000001"),
                Map.entry("customerName", "Drs Adam N Renton"),
                Map.entry("customerAddress", "18 Rowan Boulevard, Leicester"), Map.entry("dateOfBirth", "1967-10-21"),
                Map.entry("customerCreditScore", "397"), Map.entry("customerCreditScoreReviewDate", "2026-02-04"));
        assertThat(call(HttpMethod.GET, "/customer/9999999999", null).getBody()).containsEntry("id", "0000000030");
    }

    @Test
    void GET_customer_errors_are_404_with_errorMessage() {
        ported("INQCUST");
        assertError(call(HttpMethod.GET, "/customer/999", null), 404, "Customer 999 not found");
        assertError(call(HttpMethod.GET, "/customer/-1", null), 404, "Customer number cannot be negative");
        var invalid = call(HttpMethod.GET, "/customer/abc", null);
        assertThat(invalid.getStatusCode().value()).isEqualTo(400);
        assertThat(invalid.getBody().get("errorMessage").toString()).startsWith("Invalid number");
    }

    @Test
    void POST_customer_runs_CRECUST_and_returns_201_with_the_new_customer_number() {
        ported("CRECUST", "INQCUST");
        var r = call(HttpMethod.POST, "/customer", Map.of("sortCode", "987654", "customerName", "Mr Alan T Turing",
                "customerAddress", "1 Bletchley Park, Milton Keynes", "dateOfBirth", "1912-06-23"));
        assertThat(r.getStatusCode().value()).isEqualTo(201);
        assertThat(r.getBody()).containsExactly(Map.entry("id", "0000000031"), Map.entry("sortCode", "987654"),
                Map.entry("customerName", "Mr Alan T Turing"),
                Map.entry("customerAddress", "1 Bletchley Park, Milton Keynes"),
                Map.entry("dateOfBirth", "Jun 23, 1912"));
        assertThat(call(HttpMethod.GET, "/customer/31", null).getBody())
                .containsEntry("customerName", "Mr Alan T Turing");
    }

    @Test
    void POST_customer_documented_errors() {
        ported("CRECUST");
        Map<String, Object> base = Map.of("sortCode", "987654", "customerAddress", "1 Pearl Quay, Tortuga",
                "dateOfBirth", "1980-01-01");
        assertError(call(HttpMethod.POST, "/customer", with(base, "customerName", "Captain Jack Sparrow")), 400,
                "Customer title Captain is not valid");
        assertError(call(HttpMethod.POST, "/customer", with(with(base, "customerName", "Mr Future B Born"),
                "dateOfBirth", "2030-01-01")), 400, "Date of Birth is in the future");
        assertError(call(HttpMethod.POST, "/customer", with(with(base, "customerName", "Mr Very O Old"),
                "dateOfBirth", "1800-01-01")), 400, "Customer is over 150 years old");
        assertError(call(HttpMethod.POST, "/customer", base), 400, "Customer name is null");
        assertError(call(HttpMethod.POST, "/customer", with(with(base, "customerName", "Mr A B See"),
                "sortCode", "111111")), 400, "Sortcode 111111 not valid for this bank (987654)");
    }

    private static Map<String, Object> with(Map<String, Object> base, String key, Object value) {
        Map<String, Object> copy = new java.util.HashMap<>(base);
        copy.put(key, value);
        return copy;
    }

    @Test
    void PUT_customer_runs_UPDCUST() {
        ported("UPDCUST");
        var r = call(HttpMethod.PUT, "/customer/2", Map.of("sortCode", "987654", "customerName",
                "Mr Updated N Name", "customerAddress", "99 New Road, Norwich"));
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody()).containsExactly(Map.entry("id", "0000000002"), Map.entry("sortCode", "987654"),
                Map.entry("customerName", "Mr Updated N Name"), Map.entry("customerAddress", "99 New Road, Norwich"),
                Map.entry("dateOfBirth", "1979-07-03"));
        assertError(call(HttpMethod.PUT, "/customer/999", Map.of("sortCode", "987654", "customerName", "Mr Nobody",
                "customerAddress", "Nowhere")), 404, "Customer 999 not found");
        assertError(call(HttpMethod.PUT, "/customer/4", Map.of("sortCode", "987654", "customerName", "",
                "customerAddress", "")), 400, "Customer name and address cannot both be blank");
        assertError(call(HttpMethod.PUT, "/customer/5", Map.of("sortCode", "987654", "customerName",
                "Captain Jack Sparrow", "customerAddress", "1 Pearl Quay, Tortuga")), 400,
                "Customer title Captain is not valid");
    }

    @Test
    void DELETE_customer_runs_DELCUS_and_removes_the_customer_and_accounts() {
        ported("DELCUS", "INQCUST", "INQACCCU");
        var r = call(HttpMethod.DELETE, "/customer/9", null);
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody()).containsEntry("id", "0000000009").containsEntry("customerName", "Sir Patricia Q Corbett")
                .containsEntry("customerCreditScore", "627").containsEntry("customerCreditScoreReviewDate", "2026-01-30");
        assertError(call(HttpMethod.GET, "/customer/9", null), 404, "Customer 9 not found");
        assertError(call(HttpMethod.DELETE, "/customer/999", null), 404, "Customer 999 not found");
    }

    @Test
    void GET_account_runs_INQACC() {
        ported("INQACC");
        var r = call(HttpMethod.GET, "/account/1", null);
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody()).containsEntry("sortCode", "987654").containsEntry("id", "00000001")
                .containsEntry("customerNumber", "0000000001").containsEntry("accountType", "ISA")
                .containsEntry("overdraft", 0).containsEntry("lastStatementDate", "2021-07-01")
                .containsEntry("nextStatementDate", "2021-08-01").containsEntry("dateOpened", "1967-10-21");
        assertThat(num(r.getBody().get("availableBalance"))).isEqualTo(623375.58);
        assertThat(num(r.getBody().get("interestRate"))).isEqualTo(2.1);
        assertThat(call(HttpMethod.GET, "/account/99999999", null).getBody()).containsEntry("id", "00000076");
        assertError(call(HttpMethod.GET, "/account/99999", null), 404, "Account 99999 not found");
    }

    @Test
    @SuppressWarnings("unchecked")
    void GET_accounts_by_customer_runs_INQACCCU() {
        ported("INQACCCU", "INQCUST");
        var r = call(HttpMethod.GET, "/account/retrieveByCustomerNumber/5", null);
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody()).containsEntry("customerNumber", "0000000005").containsEntry("numberOfAccounts", 2);
        assertThat(((List<Map<String, Object>>) r.getBody().get("accounts")).stream().map(a -> a.get("id")))
                .containsExactly("00000016", "00000074");
        assertError(call(HttpMethod.GET, "/account/retrieveByCustomerNumber/999", null), 404,
                "Customer number 999 cannot be found.");
    }

    @Test
    void POST_account_runs_CREACC() {
        ported("CREACC", "INQCUST", "INQACCCU");
        var r = call(HttpMethod.POST, "/account", Map.of("sortCode", "987654", "customerNumber", "19",
                "accountType", "SAVING", "interestRate", 1.75, "overdraft", 0, "availableBalance", 100,
                "actualBalance", 100));
        assertThat(r.getStatusCode().value()).isEqualTo(201);
        assertThat(r.getBody()).containsEntry("id", "00000077").containsEntry("customerNumber", "0000000019")
                .containsEntry("dateOpened", "2026-01-15").containsEntry("nextStatementDate", "2026-02-14");
        Map<String, Object> cheque = Map.of("sortCode", "987654", "customerNumber", "9", "accountType", "CHEQUE",
                "interestRate", 1.5, "overdraft", 0);
        assertError(call(HttpMethod.POST, "/account", cheque), 400, "Account type CHEQUE is not supported.");
        assertError(call(HttpMethod.POST, "/account", with(cheque, "customerNumber", "999")), 404,
                "Customer number 999 cannot be found.");
        assertError(call(HttpMethod.POST, "/account", with(cheque, "accountType", "CURRENTPLUS")), 400,
                "Account type CURRENTPLUS is not supported.");
        assertError(call(HttpMethod.POST, "/account", with(cheque, "accountType", "MORTGAGE\t")), 400,
                "Account type MORTGAGE\t is not supported.");
        assertError(call(HttpMethod.POST, "/account", with(cheque, "accountType", "CURRENT \n")), 400,
                "Account type CURRENT \n is not supported.");
        assertError(call(HttpMethod.POST, "/account", with(with(cheque, "accountType", "SAVING"), "overdraft", -1)),
                400, "Overdraft limit cannot be less than zero.");
        assertError(call(HttpMethod.POST, "/account", with(with(cheque, "accountType", "SAVING"), "interestRate",
                -1)), 400, "Interest rate cannot be greater than 9999.99%.");
        assertError(call(HttpMethod.POST, "/account", with(with(cheque, "accountType", "SAVING"), "interestRate",
                new java.math.BigDecimal("1E-99999999"))), 400,
                "Interest rate cannot have more than 2 decimal places. 1E-99999999");
    }

    @Test
    void PUT_account_runs_UPDACC() {
        ported("UPDACC");
        var r = call(HttpMethod.PUT, "/account/2", Map.of("sortCode", "987654", "accountType", "CURRENT",
                "interestRate", 0.5, "overdraft", 300));
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody()).containsEntry("accountType", "CURRENT").containsEntry("overdraft", 300);
        assertError(call(HttpMethod.PUT, "/account/99999", Map.of("sortCode", "987654", "accountType", "SAVING",
                "interestRate", 1, "overdraft", 0)), 404, "Failed to read account 99999");
        assertError(call(HttpMethod.PUT, "/account/5", Map.of("sortCode", "987654", "accountType", "",
                "interestRate", 1, "overdraft", 0)), 400, "Account type must not be blank");
    }

    @Test
    void DELETE_account_runs_DELACC() {
        ported("DELACC", "INQACC");
        var r = call(HttpMethod.DELETE, "/account/2", null);
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody()).containsEntry("id", "00000002").containsEntry("accountType", "SAVING");
        assertError(call(HttpMethod.GET, "/account/2", null), 404, "Account 2 not found");
        assertError(call(HttpMethod.DELETE, "/account/99999", null), 404, "Account 99999 not found");
    }

    @Test
    void PUT_debit_and_credit_run_DBCRFUN() {
        ported("DBCRFUN");
        var debit = call(HttpMethod.PUT, "/account/debit/7", Map.of("amount", 55.55));
        assertThat(debit.getStatusCode().value()).isEqualTo(200);
        assertThat(debit.getBody()).containsEntry("id", "00000007");
        assertThat(num(debit.getBody().get("availableBalance"))).isEqualTo(311684.47);
        var credit = call(HttpMethod.PUT, "/account/credit/1", Map.of("amount", 100, "origin", "TELLER"));
        assertThat(num(credit.getBody().get("actualBalance"))).isEqualTo(623475.58);
        assertThat(num(credit.getBody().get("interestRate"))).isEqualTo(2.1);
        assertError(call(HttpMethod.PUT, "/account/debit/76", Map.of("amount", 600, "origin", "PAYMENT")), 400,
                "Insufficient funds in account 00000076");
        assertError(call(HttpMethod.PUT, "/account/credit/4", Map.of("amount", 10, "origin", "PAYMENT")), 400,
                "Payments cannot be made to or from LOAN or MORTGAGE accounts");
        assertError(call(HttpMethod.PUT, "/account/debit/99999", Map.of("amount", 1)), 404, "Account 99999 not found");
        var teller = call(HttpMethod.PUT, "/account/debit/76", Map.of("amount", 600, "origin", "TELLER"));
        assertThat(num(teller.getBody().get("availableBalance"))).isEqualTo(-600.0);
    }

    @Test
    @SuppressWarnings("unchecked")
    void PUT_transfer_runs_XFRFUN_and_returns_both_new_balances() {
        ported("XFRFUN");
        var r = call(HttpMethod.PUT, "/account/transfer/1", Map.of("targetAccount", 2, "amount", 250));
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody()).containsEntry("id", "00000002");
        assertThat(num(r.getBody().get("availableBalance"))).isEqualTo(329536.06);
        assertThat(num(r.getBody().get("interestRate"))).isEqualTo(1.75);
        Map<String, Object> source = (Map<String, Object>) r.getBody().get("sourceAccount");
        assertThat(source).containsEntry("id", "00000001");
        assertThat(num(source.get("availableBalance"))).isEqualTo(623125.58);
        for (String account : List.of("00000001", "00000002")) {
            var tx = call(HttpMethod.GET, "/processedTransaction?accountNumber=" + account, null);
            assertThat((List<Map<String, Object>>) tx.getBody().get("processedTransactions")).as(account)
                    .anySatisfy(t -> assertThat(t).containsEntry("type", "TFR").containsEntry("targetAccount", "00000002"));
        }
    }

    @Test
    void PUT_transfer_documented_errors() {
        ported("XFRFUN");
        assertError(call(HttpMethod.PUT, "/account/transfer/3", Map.of("targetAccount", 3, "amount", 10)), 400,
                "Source and target accounts must be different");
        assertError(call(HttpMethod.PUT, "/account/transfer/1", Map.of("targetAccount", 2, "amount", 0)), 400,
                "Amount to transfer must be positive");
        assertError(call(HttpMethod.PUT, "/account/transfer/99999", Map.of("targetAccount", 1, "amount", 1)), 404,
                "Source account number 99999 cannot be found.");
        assertError(call(HttpMethod.PUT, "/account/transfer/1", Map.of("targetAccount", 99999, "amount", 1)), 404,
                "Target account number 99999 cannot be found.");
        var overdrawn = call(HttpMethod.PUT, "/account/transfer/76", Map.of("targetAccount", 1, "amount", 600));
        assertThat(overdrawn.getStatusCode().value()).as("XFRFUN does not check the available balance").isEqualTo(200);
    }

    @Test
    void GET_processedTransaction_lists_PROCTRAN_like_liberty() {
        var r = call(HttpMethod.GET, "/processedTransaction", null);
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody()).containsEntry("numberOfProcessedTransactionRecords", 8).containsEntry("success", "Y");
        assertThat(call(HttpMethod.GET, "/processedTransaction?limit=3&offset=6", null).getBody())
                .containsEntry("numberOfProcessedTransactionRecords", 2);
    }

    @Test
    void GET_sortCode_and_companyName_run_GETSCODE_and_GETCOMPY() {
        ported("GETSCODE", "GETCOMPY");
        assertThat(call(HttpMethod.GET, "/sortCode", null).getBody()).containsExactly(Map.entry("sortCode", "987654"));
        assertThat(call(HttpMethod.GET, "/companyName", null).getBody())
                .containsExactly(Map.entry("companyName", "CICS Bank Sample Application"));
    }

    @Test
    void Invalid_JSON_is_a_400_errorMessage() {
        var r = call(HttpMethod.PUT, "/account/transfer/1", "{not json");
        assertError(r, 400, "Request body is not valid JSON for this resource");
    }

    @Test
    @SuppressWarnings("unchecked")
    void OpenAPI_document_is_served_and_documents_every_endpoint(
            @Autowired RequestMappingHandlerMapping mappings) {
        var r = call(HttpMethod.GET, "/v3/api-docs", null);
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody()).containsEntry("openapi", "3.0.3");
        Map<String, Map<String, Object>> paths = (Map<String, Map<String, Object>>) r.getBody().get("paths");
        mappings.getHandlerMethods().forEach((info, method) -> {
            if (method.getBeanType().getPackageName().equals(getClass().getPackageName())) {
                for (String pattern : info.getPatternValues()) {
                    for (var verb : info.getMethodsCondition().getMethods()) {
                        assertThat(paths).as(pattern).containsKey(pattern);
                        assertThat(paths.get(pattern)).as(verb + " " + pattern).containsKey(verb.name().toLowerCase());
                    }
                }
            }
        });
    }

    @Test
    void Kestrel_UI_is_served_at_root() {
        String html = http.getForObject("/", String.class);
        assertThat(html).contains("<h1>Kestrel Bank — Core Banking (Java 21)</h1>").containsOnlyOnce("<h1");
    }
}
