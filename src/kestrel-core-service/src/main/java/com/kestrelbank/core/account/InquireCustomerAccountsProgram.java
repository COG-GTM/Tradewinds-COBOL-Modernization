package com.kestrelbank.core.account;

import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.data.AccountRepository;
import com.kestrelbank.core.support.SortCode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * INQACCCU: the accounts of one customer (copybook INQACCCU). Customer 0 and 9999999999 are "not
 * found" without a LINK; otherwise INQCUST must find the customer (fail code 1). ACC-CURSOR returns
 * the customer's accounts in account-number order, at most 20 ({@code ACCOUNT-DETAILS OCCURS 1 TO 20}).
 * A failed account query rolls back the unit of work and returns fail code 2.
 */
@Component
public class InquireCustomerAccountsProgram implements CicsProgram {

    static final int MAX_ACCOUNTS = 20;

    private final AccountRepository accounts;
    private final CustomerCheck customerCheck;

    public InquireCustomerAccountsProgram(AccountRepository accounts, CustomerCheck customerCheck) {
        this.accounts = accounts;
        this.customerCheck = customerCheck;
    }

    @Override
    public String name() {
        return "INQACCCU";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea commarea = request.commarea();
        commarea.set("N", "COMM-SUCCESS").set("0", "COMM-FAIL-CODE");
        BigDecimal customerNumber = commarea.getNumber("CUSTOMER-NUMBER");
        long number = customerNumber.longValue();
        boolean found = number != 0L && number != 9_999_999_999L
                && customerCheck.exists(request.task(), customerNumber);
        if (!found) {
            commarea.set("N", "CUSTOMER-FOUND").set(0L, "NUMBER-OF-ACCOUNTS").set(new ArrayList<>(), "ACCOUNT-DETAILS")
                    .set("1", "COMM-FAIL-CODE");
            return new ProgramResult(commarea, null);
        }
        List<Map<String, Object>> details = new ArrayList<>();
        try {
            accounts.findByCustomer(SortCode.VALUE, String.format(Locale.ROOT, "%010d", number)).stream()
                    .limit(MAX_ACCOUNTS)
                    .forEach(a -> details.add(AccountFields.put(new LinkedHashMap<>(), "COMM-", a, false)));
        } catch (DataAccessException e) {
            request.task().rollback();
            commarea.set("N", "CUSTOMER-FOUND").set("2", "COMM-FAIL-CODE").set(0L, "NUMBER-OF-ACCOUNTS")
                    .set(new ArrayList<>(), "ACCOUNT-DETAILS");
            return new ProgramResult(commarea, null);
        }
        commarea.set("Y", "CUSTOMER-FOUND").set((long) details.size(), "NUMBER-OF-ACCOUNTS")
                .set(details, "ACCOUNT-DETAILS").set("Y", "COMM-SUCCESS");
        return new ProgramResult(commarea, null);
    }
}
