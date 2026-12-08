package com.kestrelbank.core.account;

import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.data.Account;
import com.kestrelbank.core.data.AccountRepository;
import com.kestrelbank.core.support.SortCode;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * UPDACC: update an account's type, interest rate and overdraft limit (copybook UPDACC). COMM-SCODE is
 * always overwritten with the installation sort code. A blank type (or one starting with a space) is
 * rejected, any other type is written unvalidated. Only ACCOUNT_TYPE, ACCOUNT_INTEREST_RATE and
 * ACCOUNT_OVERDRAFT_LIMIT are updated (a zero-row or failed UPDATE sets success N); balances in the
 * COMMAREA are ignored and the response carries the stored row.
 */
@Component
public class UpdateAccountProgram implements CicsProgram {

    private final AccountRepository accounts;
    private final JdbcTemplate jdbc;

    public UpdateAccountProgram(AccountRepository accounts, JdbcTemplate jdbc) {
        this.accounts = accounts;
        this.jdbc = jdbc;
    }

    @Override
    public String name() {
        return "UPDACC";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea commarea = request.commarea();
        commarea.set(SortCode.VALUE, "COMM-SCODE");
        Optional<Account> found;
        try {
            found = accounts.find(SortCode.VALUE,
                    String.format(Locale.ROOT, "%08d", commarea.getNumber("COMM-ACCNO").longValue()));
        } catch (DataAccessException e) {
            found = Optional.empty();
        }
        String type = commarea.getString("COMM-ACC-TYPE");
        if (found.isEmpty() || type.isBlank() || type.charAt(0) == ' ') {
            commarea.set("N", "COMM-SUCCESS");
            return new ProgramResult(commarea, null);
        }
        Account a = found.get();
        Account updated = new Account(a.eyecatcher(), a.customerNumber(), a.sortcode(), a.number(),
                type.stripTrailing(), commarea.getNumber("COMM-INT-RATE"), a.opened(),
                commarea.getNumber("COMM-OVERDRAFT").intValue(),
                a.lastStatement(), a.nextStatement(), a.availableBalance(), a.actualBalance());
        int rows;
        try {
            rows = jdbc.update("UPDATE ACCOUNT SET ACCOUNT_TYPE = ?, ACCOUNT_INTEREST_RATE = ?, "
                    + "ACCOUNT_OVERDRAFT_LIMIT = ? WHERE ACCOUNT_SORTCODE = ? AND ACCOUNT_NUMBER = ?",
                    updated.type(), updated.interestRate(), updated.overdraftLimit(), a.sortcode(), a.number());
        } catch (DataAccessException e) {
            rows = 0;
        }
        if (rows != 1) {
            commarea.set("N", "COMM-SUCCESS");
            return new ProgramResult(commarea, null);
        }
        AccountFields.put(commarea.asMap(), "COMM-", updated, false);
        commarea.set("Y", "COMM-SUCCESS");
        return new ProgramResult(commarea, null);
    }
}
