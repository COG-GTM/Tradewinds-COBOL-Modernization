package com.kestrelbank.core.account;

import com.kestrelbank.core.cics.CicsAbend;
import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.data.Account;
import com.kestrelbank.core.data.AccountRepository;
import com.kestrelbank.core.support.ProcTranWriter;
import com.kestrelbank.core.support.SortCode;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * DELACC: delete an account (copybook DELACC). A missing account sets DEL-FAIL-CD 1; otherwise the
 * deleted row is returned, the ACCOUNT row deleted (DEL-FAIL-CD 3 on failure) and a branch delete-account
 * PROCTRAN row (type ODA, amount = actual balance, description customer / type / last and next statement
 * dates / DELETE) written; a failed PROCTRAN insert abends HWPT.
 */
@Component
public class DeleteAccountProgram implements CicsProgram {

    private static final DateTimeFormatter DDMMYYYY = DateTimeFormatter.ofPattern("ddMMyyyy");

    private final AccountRepository accounts;
    private final ProcTranWriter procTran;

    public DeleteAccountProgram(AccountRepository accounts, ProcTranWriter procTran) {
        this.accounts = accounts;
        this.procTran = procTran;
    }

    @Override
    public String name() {
        return "DELACC";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea commarea = request.commarea();
        Optional<Account> found;
        try {
            found = accounts.find(SortCode.VALUE,
                    String.format(Locale.ROOT, "%08d", commarea.getNumber("DELACC-ACCNO").longValue()));
        } catch (DataAccessException e) {
            throw new CicsAbend("HRAC", request.task().currentProgram());
        }
        if (found.isEmpty()) {
            commarea.set("N", "DELACC-DEL-SUCCESS").set("1", "DELACC-DEL-FAIL-CD");
            return new ProgramResult(commarea, null);
        }
        Account a = found.get();
        commarea.set("", "DELACC-SUCCESS").set("Y", "DELACC-DEL-SUCCESS").set("", "DELACC-DEL-FAIL-CD");
        AccountFields.put(commarea.asMap(), "DELACC-", a, false);
        int deleted;
        try {
            deleted = accounts.delete(a.sortcode(), a.number());
        } catch (DataAccessException e) {
            deleted = 0;
        }
        if (deleted != 1) {
            commarea.set("", "DELACC-SUCCESS").set("N", "DELACC-DEL-SUCCESS").set("3", "DELACC-DEL-FAIL-CD");
            return new ProgramResult(commarea, null);
        }
        String description = a.customerNumber() + String.format(Locale.ROOT, "%-8.8s", a.type())
                + a.lastStatement().format(DDMMYYYY) + a.nextStatement().format(DDMMYYYY) + "DELETE";
        try {
            procTran.write(request.task().clock(), a.sortcode(), a.number(),
                    String.format(Locale.ROOT, "%012d", request.task().taskNumber()), "ODA", description,
                    a.actualBalance());
        } catch (DataAccessException e) {
            throw new CicsAbend("HWPT", request.task().currentProgram());
        }
        return new ProgramResult(commarea, null);
    }
}
