package com.kestrelbank.core.payment;

import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.cics.TaskContext;
import com.kestrelbank.core.data.Account;
import com.kestrelbank.core.data.AccountRepository;
import com.kestrelbank.core.support.ProcTranWriter;
import com.kestrelbank.core.support.SortCode;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * DBCRFUN (copybook PAYDBCR): teller (counter) and payment-interface debit / credit of one account.
 * A negative COMM-AMT is a debit, zero or positive a credit. COMM-FACILTYPE 496 marks a
 * payment-interface caller, which may not touch MORTGAGE or LOAN accounts and may not take the
 * available balance below zero (the account's overdraft limit is NOT consulted; teller debits are
 * not checked at all). Both balances move by COMM-AMT and one PROCTRAN row records the movement.
 */
@Component
public class DebitCreditProgram implements CicsProgram {

    static final int PAYMENT_INTERFACE = 496;

    private final AccountRepository accounts;
    private final ProcTranWriter procTran;

    public DebitCreditProgram(AccountRepository accounts, ProcTranWriter procTran) {
        this.accounts = accounts;
        this.procTran = procTran;
    }

    @Override
    public String name() {
        return "DBCRFUN";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea c = request.commarea();
        TaskContext task = request.task();
        // A010: initialise the reply and force the installation sort code.
        c.set("N", "COMM-SUCCESS");
        c.set("0", "COMM-FAIL-CODE");
        c.set(Integer.valueOf(SortCode.VALUE), "COMM-SORTC");

        BigDecimal amount = PackedMoney.of(c.getNumber("COMM-AMT"));
        boolean paymentInterface = c.getNumber("COMM-ORIGIN", "COMM-FACILTYPE").intValue() == PAYMENT_INTERFACE;
        // MOVE COMM-ACCNO (X(8)) TO DESIRED-ACC-NO (9(8)) TO HV-ACCOUNT-ACC-NO (X(8)).
        String accno = String.format(Locale.ROOT, "%-8.8s", c.getString("COMM-ACCNO")).trim();
        String accountNumber = accno.matches("\\d{1,8}") ? String.format(Locale.ROOT, "%08d", Long.parseLong(accno))
                : String.format(Locale.ROOT, "%-8.8s", c.getString("COMM-ACCNO"));

        Optional<Account> found;
        // ENQ the row so a concurrent task cannot change the balance between this SELECT and the UPDATE.
        task.enq("ACCOUNT-" + SortCode.VALUE + "-" + accountNumber);
        try {
            found = accounts.find(SortCode.VALUE, accountNumber);
        } catch (DataAccessException e) {
            c.set("2", "COMM-FAIL-CODE");
            return new ProgramResult(c, null);
        }
        if (found.isEmpty()) {
            c.set("1", "COMM-FAIL-CODE");
            return new ProgramResult(c, null);
        }
        Account account = found.get();
        boolean restrictedType = account.type().trim().equals("MORTGAGE") || account.type().trim().equals("LOAN");

        if (amount.signum() < 0) {
            if (restrictedType && paymentInterface) {
                c.set("4", "COMM-FAIL-CODE");
                return new ProgramResult(c, null);
            }
            BigDecimal difference = PackedMoney.of(account.availableBalance().add(amount));
            if (difference.signum() < 0 && paymentInterface) {
                c.set("3", "COMM-FAIL-CODE");
                return new ProgramResult(c, null);
            }
        }
        if (restrictedType && paymentInterface) {
            c.set("4", "COMM-FAIL-CODE");
            return new ProgramResult(c, null);
        }

        BigDecimal available = PackedMoney.of(account.availableBalance().add(amount));
        BigDecimal actual = PackedMoney.of(account.actualBalance().add(amount));
        int updated;
        try {
            updated = accounts.update(new Account(account.eyecatcher(), account.customerNumber(), account.sortcode(),
                    account.number(), account.type(), account.interestRate(), account.opened(),
                    account.overdraftLimit(), account.lastStatement(), account.nextStatement(), available, actual));
        } catch (DataAccessException e) {
            updated = 0;
        }
        // The new balances reach the COMMAREA before the UPDATE's SQLCODE is checked.
        c.set(available, "COMM-AV-BAL");
        c.set(actual, "COMM-ACT-BAL");
        if (updated != 1) {
            c.set("2", "COMM-FAIL-CODE");
            return new ProgramResult(c, null);
        }

        writeProcTran(task, c, amount, paymentInterface);
        return new ProgramResult(c, null);
    }

    /** WRITE-TO-PROCTRAN-DB2: DEB / CRE counter rows, PDR / PCR payment rows described by COMM-ORIGIN(1:14). */
    private void writeProcTran(TaskContext task, Commarea c, BigDecimal amount, boolean paymentInterface) {
        String origin = String.format(Locale.ROOT, "%-8.8s%-8.8s", c.getString("COMM-ORIGIN", "COMM-APPLID"),
                c.getString("COMM-ORIGIN", "COMM-USERID")).substring(0, 14);
        String type;
        String description;
        if (amount.signum() < 0) {
            type = paymentInterface ? "PDR" : "DEB";
            description = paymentInterface ? origin : "COUNTER WTHDRW";
        } else {
            type = paymentInterface ? "PCR" : "CRE";
            description = paymentInterface ? origin : "COUNTER RECVED";
        }
        try {
            procTran.write(task.clock(), SortCode.VALUE, String.format(Locale.ROOT, "%-8.8s", c.getString("COMM-ACCNO")),
                    String.format(Locale.ROOT, "%012d", task.taskNumber() % 1_000_000_000_000L), type, description, amount);
        } catch (DataAccessException e) {
            // SYNCPOINT ROLLBACK backs out the balance update; MOVE '02' TO COMM-FAIL-CODE (PIC X) keeps '0'.
            task.rollback();
            c.set("N", "COMM-SUCCESS");
            c.set("0", "COMM-FAIL-CODE");
            return;
        }
        c.set("Y", "COMM-SUCCESS");
        c.set("0", "COMM-FAIL-CODE");
    }
}
