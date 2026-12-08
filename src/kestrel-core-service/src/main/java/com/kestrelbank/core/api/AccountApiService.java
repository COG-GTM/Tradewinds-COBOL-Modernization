package com.kestrelbank.core.api;

import static com.kestrelbank.core.api.LegacyFormat.ERROR;
import static com.kestrelbank.core.api.LegacyFormat.isoDate;

import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.support.SortCode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Liberty AccountsResource (account maintenance) on the port seam: GET = INQACC,
 * retrieveByCustomerNumber = INQACCCU, POST = CREACC, PUT = UPDACC, DELETE = DELACC.
 */
@Service
public class AccountApiService {

    /** COMMAREA fields in Liberty JSON order: sort code, account, customer, type, balances, rate, overdraft, dates. */
    private static final String[] INQACC = {"INQACC-SCODE", "INQACC-ACCNO", "INQACC-CUSTNO", "INQACC-ACC-TYPE",
        "INQACC-AVAIL-BAL", "INQACC-ACTUAL-BAL", "INQACC-INT-RATE", "INQACC-OVERDRAFT", "INQACC-LAST-STMT-DT",
        "INQACC-NEXT-STMT-DT", "INQACC-OPENED"};
    private static final String[] ACCOUNT_DETAILS = {"COMM-SCODE", "COMM-ACCNO", "COMM-CUSTNO", "COMM-ACC-TYPE",
        "COMM-AVAIL-BAL", "COMM-ACTUAL-BAL", "COMM-INT-RATE", "COMM-OVERDRAFT", "COMM-LAST-STMT-DT",
        "COMM-NEXT-STMT-DT", "COMM-OPENED"};
    private static final String[] CREACC = {"COMM-KEY/COMM-SORTCODE", "COMM-KEY/COMM-NUMBER", "COMM-CUSTNO",
        "COMM-ACC-TYPE", "COMM-AVAIL-BAL", "COMM-ACT-BAL", "COMM-INT-RT", "COMM-OVERDR-LIM", "COMM-LAST-STMT-DT",
        "COMM-NEXT-STMT-DT", "COMM-OPENED"};
    private static final String[] DELACC = {"DELACC-SCODE", "DELACC-ACCNO", "DELACC-CUSTNO", "DELACC-ACC-TYPE",
        "DELACC-AVAIL-BAL", "DELACC-ACTUAL-BAL", "DELACC-INT-RATE", "DELACC-OVERDRAFT", "DELACC-LAST-STMT-DT",
        "DELACC-NEXT-STMT-DT", "DELACC-OPENED"};

    private final ProgramGateway programs;

    public AccountApiService(ProgramGateway programs) {
        this.programs = programs;
    }

    public record AccountRequest(String sortCode, String customerNumber, String accountType, BigDecimal interestRate,
            Integer overdraft, BigDecimal availableBalance, BigDecimal actualBalance) {
    }

    public ResponseEntity<Map<String, Object>> inquire(long accountNumber) {
        Commarea c = programs.commarea("INQACC");
        c.set(Integer.parseInt(SortCode.VALUE), "INQACC-SCODE");
        c.set(accountNumber, "INQACC-ACCNO");
        Commarea out = programs.call("INQACC", c);
        if (!"Y".equals(out.getString("INQACC-SUCCESS"))) {
            return ResponseEntity.status(404).body(Map.of(ERROR, "Account " + accountNumber + " not found"));
        }
        return ResponseEntity.ok(account(out, INQACC));
    }

    public ResponseEntity<Map<String, Object>> byCustomer(long customerNumber) {
        Commarea c = programs.commarea("INQACCCU");
        c.set(customerNumber, "CUSTOMER-NUMBER");
        Commarea out = programs.call("INQACCCU", c);
        if (!"Y".equals(out.getString("COMM-SUCCESS"))) {
            return "1".equals(out.getString("COMM-FAIL-CODE"))
                    ? ResponseEntity.status(404)
                            .body(Map.of(ERROR, "Customer number " + customerNumber + " cannot be found."))
                    : ResponseEntity.status(500)
                            .body(Map.of(ERROR, "Accounts for customer " + customerNumber + " cannot be accessed"));
        }
        int count = out.getNumber("NUMBER-OF-ACCOUNTS").intValue();
        List<Map<String, Object>> accounts = new ArrayList<>();
        if (out.get("ACCOUNT-DETAILS") instanceof List<?> details) {
            for (Object detail : details.subList(0, Math.min(count, details.size()))) {
                @SuppressWarnings("unchecked")
                Map<String, Object> fields = (Map<String, Object>) detail;
                accounts.add(account(new Commarea(fields), ACCOUNT_DETAILS));
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerNumber", String.format("%010d", customerNumber));
        body.put("numberOfAccounts", count);
        body.put("accounts", accounts);
        return ResponseEntity.ok(body);
    }

    public ResponseEntity<Map<String, Object>> create(AccountRequest r) {
        ResponseEntity<Map<String, Object>> invalid = r.customerNumber() == null
                ? ResponseEntity.status(400).body(Map.of(ERROR, "Customer number is null"))
                : r.accountType() == null ? ResponseEntity.status(400).body(Map.of(ERROR, "Account type is null"))
                : StringUtils.trimTrailingCharacter(r.accountType(), ' ').length() > 8
                ? ResponseEntity.status(400).body(Map.of(ERROR, "Account type " + r.accountType() + " is not supported."))
                : r.overdraft() != null && r.overdraft() < 0
                ? ResponseEntity.status(400).body(Map.of(ERROR, "Overdraft limit cannot be less than zero."))
                : validateSortCode(r);
        if (invalid == null) {
            invalid = validateInterestRate(r);
        }
        if (invalid != null) {
            return invalid;
        }
        long customer = Long.parseLong(r.customerNumber().trim());
        Commarea c = programs.commarea("CREACC");
        c.set("ACCT", "COMM-EYECATCHER");
        c.set(customer, "COMM-CUSTNO");
        c.set(Integer.parseInt(SortCode.VALUE), "COMM-KEY", "COMM-SORTCODE");
        c.set(r.accountType(), "COMM-ACC-TYPE");
        c.set(r.interestRate() == null ? BigDecimal.ZERO : r.interestRate(), "COMM-INT-RT");
        c.set(r.overdraft() == null ? 0 : r.overdraft(), "COMM-OVERDR-LIM");
        c.set(r.availableBalance() == null ? BigDecimal.ZERO : r.availableBalance(), "COMM-AVAIL-BAL");
        c.set(r.actualBalance() == null ? BigDecimal.ZERO : r.actualBalance(), "COMM-ACT-BAL");
        Commarea out = programs.call("CREACC", c);
        if (!"Y".equals(out.getString("COMM-SUCCESS"))) {
            return switch (out.getString("COMM-FAIL-CODE")) {
                case "1" -> ResponseEntity.status(404)
                        .body(Map.of(ERROR, "Customer number " + customer + " cannot be found."));
                case "A" -> ResponseEntity.status(400)
                        .body(Map.of(ERROR, "Account type " + r.accountType() + " is not supported."));
                case "8" -> ResponseEntity.status(400)
                        .body(Map.of(ERROR, "Customer number " + customer + " cannot have more than ten accounts."));
                default -> ResponseEntity.status(500).body(Map.of(ERROR, "Failed to create account"));
            };
        }
        return ResponseEntity.status(201).body(account(out, CREACC));
    }

    public ResponseEntity<Map<String, Object>> update(long accountNumber, AccountRequest r) {
        ResponseEntity<Map<String, Object>> invalid = validateSortCode(r);
        if (invalid != null) {
            return invalid;
        }
        ResponseEntity<Map<String, Object>> badRate = validateInterestRate(r);
        if (badRate != null) {
            return badRate;
        }
        Commarea c = programs.commarea("UPDACC");
        c.set("ACCT", "COMM-EYE");
        c.set(SortCode.VALUE, "COMM-SCODE");
        c.set(accountNumber, "COMM-ACCNO");
        c.set(r.accountType() == null ? "" : r.accountType(), "COMM-ACC-TYPE");
        c.set(r.interestRate() == null ? BigDecimal.ZERO : r.interestRate(), "COMM-INT-RATE");
        c.set(r.overdraft() == null ? 0 : r.overdraft(), "COMM-OVERDRAFT");
        if (r.availableBalance() != null) {
            c.set(r.availableBalance(), "COMM-AVAIL-BAL");
        }
        if (r.actualBalance() != null) {
            c.set(r.actualBalance(), "COMM-ACTUAL-BAL");
        }
        Commarea out = programs.call("UPDACC", c);
        if (!"Y".equals(out.getString("COMM-SUCCESS"))) {
            return r.accountType() == null || r.accountType().isBlank()
                    ? ResponseEntity.status(400)
                            .body(Map.of(ERROR, "Account type must not be blank"))
                    : ResponseEntity.status(404).body(Map.of(ERROR, "Failed to read account " + accountNumber));
        }
        return ResponseEntity.ok(account(out, ACCOUNT_DETAILS));
    }

    public ResponseEntity<Map<String, Object>> delete(long accountNumber) {
        Commarea c = programs.commarea("DELACC");
        c.set(SortCode.VALUE, "DELACC-SCODE");
        c.set(accountNumber, "DELACC-ACCNO");
        Commarea out = programs.call("DELACC", c);
        if (!"Y".equals(out.getString("DELACC-DEL-SUCCESS"))) {
            return "1".equals(out.getString("DELACC-DEL-FAIL-CD"))
                    ? ResponseEntity.status(404).body(Map.of(ERROR, "Account " + accountNumber + " not found"))
                    : ResponseEntity.status(500).body(Map.of(ERROR, "Failed to delete account " + accountNumber));
        }
        return ResponseEntity.ok(account(out, DELACC));
    }

    /** Liberty's interest-rate checks; the scale message is not expanded to plain digits (e.g. 1E-99999999). */
    private static ResponseEntity<Map<String, Object>> validateInterestRate(AccountRequest r) {
        if (r.interestRate() != null && (r.interestRate().signum() < 0
                || r.interestRate().compareTo(new BigDecimal("9999.99")) > 0)) {
            return ResponseEntity.status(400).body(Map.of(ERROR, "Interest rate cannot be greater than 9999.99%."));
        }
        if (r.interestRate() != null && r.interestRate().scale() > 2) {
            return ResponseEntity.status(400).body(Map.of(ERROR,
                    "Interest rate cannot have more than 2 decimal places. " + r.interestRate()));
        }
        return null;
    }

    private static ResponseEntity<Map<String, Object>> validateSortCode(AccountRequest r) {
        if (r.sortCode() == null) {
            return ResponseEntity.status(400).body(Map.of(ERROR, "Sort Code is null"));
        }
        return SortCode.VALUE.equals(r.sortCode().trim()) ? null : ResponseEntity.status(400).body(Map.of(ERROR,
                "Sortcode " + r.sortCode() + " not valid for this bank (" + SortCode.VALUE + ")"));
    }

    /** Liberty account JSON from the COMMAREA fields named in {@code f} (see {@link #INQACC} for the order). */
    private static Map<String, Object> account(Commarea c, String[] f) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sortCode", String.format("%06d", c.getNumber(f[0].split("/")).longValue()));
        body.put("id", String.format("%08d", c.getNumber(f[1].split("/")).longValue()));
        body.put("customerNumber", String.format("%010d", c.getNumber(f[2]).longValue()));
        body.put("accountType", c.getString(f[3]).trim());
        body.put("availableBalance", c.getNumber(f[4]));
        body.put("actualBalance", c.getNumber(f[5]));
        body.put("interestRate", c.getNumber(f[6]));
        body.put("overdraft", c.getNumber(f[7]).intValue());
        body.put("lastStatementDate", isoDate(c.getNumber(f[8])));
        body.put("nextStatementDate", isoDate(c.getNumber(f[9])));
        body.put("dateOpened", isoDate(c.getNumber(f[10])));
        return body;
    }
}
