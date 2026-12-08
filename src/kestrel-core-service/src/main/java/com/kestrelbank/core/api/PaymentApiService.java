package com.kestrelbank.core.api;

import static com.kestrelbank.core.api.LegacyFormat.ERROR;

import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.data.AccountRepository;
import com.kestrelbank.core.support.SortCode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

/**
 * Liberty AccountsResource money movement on the port seam: debit/credit = DBCRFUN, transfer = XFRFUN.
 * Amount, overdraft, account-type and same-account rules are decided by the programs.
 */
@Service
public class PaymentApiService {

    /** EIBFACILITYTYPE the payment interface passes in COMM-FACILTYPE (DBCRFUN applies payment rules for it). */
    static final int PAYMENT_FACILITY_TYPE = 496;

    static final long MAX_ACCOUNT = 99_999_999L;

    private final ProgramGateway programs;
    private final AccountRepository accounts;

    public PaymentApiService(ProgramGateway programs, AccountRepository accounts) {
        this.programs = programs;
        this.accounts = accounts;
    }

    /** COMM-AMT is PIC S9(10)V99: reject amounts that cannot fit before any program converts them. */
    private static boolean outOfRange(BigDecimal amount) {
        return amount.scale() > 100 || amount.precision() - amount.scale() > 10;
    }

    /** Liberty replies with the account's interest rate as {@code BigDecimal.valueOf(double)}; read before posting. */
    private Object interestRate(String account) {
        return accounts.find(SortCode.VALUE, account)
                .map(a -> a.interestRate() == null ? null : (Object) BigDecimal.valueOf(a.interestRate().doubleValue()))
                .orElse(null);
    }

    /** {@code origin} is TELLER (default, branch counter) or PAYMENT (payment interface). */
    public record DebitCreditRequest(BigDecimal amount, String origin) {
    }

    public record TransferRequest(Long targetAccount, BigDecimal amount) {
    }

    public ResponseEntity<Map<String, Object>> debitCredit(long accountNumber, DebitCreditRequest r, boolean debit) {
        if (r.amount() == null) {
            return ResponseEntity.status(400).body(Map.of(ERROR, "Amount is null"));
        }
        if (r.origin() != null && !r.origin().equals("TELLER") && !r.origin().equals("PAYMENT")) {
            return ResponseEntity.status(400).body(Map.of(ERROR, "Origin must be TELLER or PAYMENT"));
        }
        if (outOfRange(r.amount())) {
            return ResponseEntity.status(400).body(Map.of(ERROR, "Amount is out of range"));
        }
        if (accountNumber < 0 || accountNumber > MAX_ACCOUNT) {
            return ResponseEntity.status(404).body(Map.of(ERROR, "Account " + accountNumber + " not found"));
        }
        Commarea c = programs.commarea("DBCRFUN");
        c.set(String.format("%08d", accountNumber), "COMM-ACCNO");
        c.set(debit ? r.amount().negate() : r.amount(), "COMM-AMT");
        c.set(Integer.parseInt(SortCode.VALUE), "COMM-SORTC");
        c.set("PAYMENT".equals(r.origin()) ? PAYMENT_FACILITY_TYPE : 0, "COMM-ORIGIN", "COMM-FACILTYPE");
        Object rate = interestRate(String.format("%08d", accountNumber));
        Commarea out = programs.call("DBCRFUN", c);
        if (!"Y".equals(out.getString("COMM-SUCCESS"))) {
            return switch (out.getString("COMM-FAIL-CODE")) {
                case "1" -> ResponseEntity.status(404).body(Map.of(ERROR, "Account " + accountNumber + " not found"));
                case "3" -> ResponseEntity.status(400)
                        .body(Map.of(ERROR, "Insufficient funds in account " + String.format("%08d", accountNumber)));
                case "4" -> ResponseEntity.status(400)
                        .body(Map.of(ERROR, "Payments cannot be made to or from LOAN or MORTGAGE accounts"));
                default -> ResponseEntity.status(500).body(Map.of(ERROR,
                        "Failed to " + (debit ? "debit" : "credit") + " account " + accountNumber));
            };
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sortCode", SortCode.VALUE);
        body.put("id", String.format("%08d", accountNumber));
        body.put("availableBalance", out.getNumber("COMM-AV-BAL"));
        body.put("actualBalance", out.getNumber("COMM-ACT-BAL"));
        body.put("interestRate", rate);
        return ResponseEntity.ok(body);
    }

    public ResponseEntity<Map<String, Object>> transfer(long accountNumber, TransferRequest r) {
        if (r.targetAccount() == null || r.amount() == null) {
            return ResponseEntity.status(400).body(Map.of(ERROR, "Target account and amount are required"));
        }
        if (outOfRange(r.amount()) || outOfRange(r.amount().setScale(2, RoundingMode.HALF_UP))) {
            return ResponseEntity.status(400).body(Map.of(ERROR, "Amount is out of range"));
        }
        if (accountNumber < 0 || accountNumber > MAX_ACCOUNT) {
            return ResponseEntity.status(404)
                    .body(Map.of(ERROR, "Source account number " + accountNumber + " cannot be found."));
        }
        if (r.targetAccount() < 0 || r.targetAccount() > MAX_ACCOUNT) {
            return ResponseEntity.status(404)
                    .body(Map.of(ERROR, "Target account number " + r.targetAccount() + " cannot be found."));
        }
        Commarea c = programs.commarea("XFRFUN");
        c.set(accountNumber, "COMM-FACCNO");
        c.set(Integer.parseInt(SortCode.VALUE), "COMM-FSCODE");
        c.set(r.targetAccount(), "COMM-TACCNO");
        c.set(Integer.parseInt(SortCode.VALUE), "COMM-TSCODE");
        c.set(r.amount().setScale(2, RoundingMode.HALF_UP), "COMM-AMT");
        Object rate = interestRate(String.format("%08d", r.targetAccount()));
        Commarea out;
        try {
            out = programs.call("XFRFUN", c);
        } catch (ProgramGateway.ProgramAbendException e) {
            if ("SAME".equals(e.abend().code())) {
                return ResponseEntity.status(400).body(Map.of(ERROR, "Source and target accounts must be different"));
            }
            throw e;
        }
        if (!"Y".equals(out.getString("COMM-SUCCESS"))) {
            return switch (out.getString("COMM-FAIL-CODE")) {
                case "1" -> ResponseEntity.status(404)
                        .body(Map.of(ERROR, "Source account number " + accountNumber + " cannot be found."));
                case "2" -> ResponseEntity.status(404)
                        .body(Map.of(ERROR, "Target account number " + r.targetAccount() + " cannot be found."));
                case "4" -> ResponseEntity.status(400).body(Map.of(ERROR, "Amount to transfer must be positive"));
                default -> ResponseEntity.status(500).body(Map.of(ERROR, "Failed to transfer from account "
                        + accountNumber + " to account " + r.targetAccount()));
            };
        }
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("id", String.format("%08d", accountNumber));
        source.put("availableBalance", out.getNumber("COMM-FAVBAL"));
        source.put("actualBalance", out.getNumber("COMM-FACTBAL"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sortCode", SortCode.VALUE);
        body.put("id", String.format("%08d", r.targetAccount()));
        body.put("availableBalance", out.getNumber("COMM-TAVBAL"));
        body.put("actualBalance", out.getNumber("COMM-TACTBAL"));
        body.put("interestRate", rate);
        body.put("sourceAccount", source);
        return ResponseEntity.ok(body);
    }
}
