package com.kestrelbank.core.account;

import com.kestrelbank.core.cics.CicsAbend;
import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.data.Account;
import com.kestrelbank.core.data.AccountRepository;
import com.kestrelbank.core.support.SortCode;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * INQACC: inquire one account (copybook INQACC). Account number 99999999 reads the highest-numbered
 * account (GET-LAST-ACCOUNT-DB2, abend HNCS when there is none); otherwise ACC-CURSOR by sort code and
 * number. A missing row or blank ACCOUNT-TYPE only sets {@code INQACC-SUCCESS = 'N'}; the rest of the
 * COMMAREA is returned as received.
 */
@Component
public class InquireAccountProgram implements CicsProgram {

    private final AccountRepository accounts;
    private final JdbcTemplate jdbc;

    public InquireAccountProgram(AccountRepository accounts, JdbcTemplate jdbc) {
        this.accounts = accounts;
        this.jdbc = jdbc;
    }

    @Override
    public String name() {
        return "INQACC";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea commarea = request.commarea();
        long accountNumber = commarea.getNumber("INQACC-ACCNO").longValue();
        Optional<Account> account;
        try {
            if (accountNumber == 99_999_999L) {
                List<String> last = jdbc.queryForList(
                        "SELECT MAX(ACCOUNT_NUMBER) FROM ACCOUNT WHERE ACCOUNT_SORTCODE = ?", String.class,
                        SortCode.VALUE);
                if (last.isEmpty() || last.get(0) == null) {
                    throw new CicsAbend("HNCS", request.task().currentProgram());
                }
                account = accounts.find(SortCode.VALUE, last.get(0).stripTrailing());
            } else {
                account = accounts.find(SortCode.VALUE, String.format(Locale.ROOT, "%08d", accountNumber));
            }
        } catch (DataAccessException e) {
            throw new CicsAbend("HRAC", request.task().currentProgram());
        }
        if (account.isEmpty() || account.get().type() == null || account.get().type().isBlank()) {
            commarea.set("N", "INQACC-SUCCESS");
        } else {
            AccountFields.put(commarea.asMap(), "INQACC-", account.get(), true);
            commarea.set("Y", "INQACC-SUCCESS");
        }
        return new ProgramResult(commarea, null);
    }
}
