package com.kestrelbank.core.account;

import com.kestrelbank.core.cics.CicsAbend;
import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.cics.TaskContext;
import com.kestrelbank.core.data.Account;
import com.kestrelbank.core.data.AccountRepository;
import com.kestrelbank.core.support.ControlRecords;
import com.kestrelbank.core.support.ProcTranWriter;
import com.kestrelbank.core.support.SortCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * CREACC: open an account (copybook CREACC). Checks, in order: the customer exists (LINK INQCUST,
 * fail code 1), the customer's accounts can be counted (LINK INQACCCU, fail code 9) and number at most
 * 9 (fail code 8), and the type starts with ISA, MORTGAGE, SAVING, CURRENT or LOAN (case-sensitive,
 * fail code A). Under ENQ CBSAACCT + sort code it then takes the next number from the
 * {@code <sortcode>-ACCOUNT-LAST} control row, bumps {@code <sortcode>-ACCOUNT-COUNT} (abend HNCS if
 * either is missing), inserts the ACCOUNT row (opened and last statement today, next statement today + 30
 * days; fail code 7 if the insert fails) and writes the OCA PROCTRAN row (abend HWPT if that fails).
 */
@Component
public class CreateAccountProgram implements CicsProgram {

    static final int INQACCCU_LENGTH = 1985;
    static final int MAX_EXISTING_ACCOUNTS = 9;
    static final List<String> ACCOUNT_TYPES = List.of("ISA", "MORTGAGE", "SAVING", "CURRENT", "LOAN");

    private static final DateTimeFormatter DDMMYYYY = DateTimeFormatter.ofPattern("ddMMyyyy");
    private static final String ENQ_RESOURCE = "CBSAACCT" + SortCode.VALUE + "  ";

    private final CustomerCheck customerCheck;
    private final ControlRecords control;
    private final AccountRepository accounts;
    private final ProcTranWriter procTran;

    public CreateAccountProgram(CustomerCheck customerCheck, ControlRecords control, AccountRepository accounts,
            ProcTranWriter procTran) {
        this.customerCheck = customerCheck;
        this.control = control;
        this.accounts = accounts;
        this.procTran = procTran;
    }

    @Override
    public String name() {
        return "CREACC";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea commarea = request.commarea();
        TaskContext task = request.task();
        BigDecimal customerNumber = commarea.getNumber("COMM-CUSTNO");
        if (!customerCheck.exists(task, customerNumber)) {
            return new ProgramResult(commarea.set("N", "COMM-SUCCESS").set("1", "COMM-FAIL-CODE"), null);
        }
        Commarea count = task.link("INQACCCU", new Commarea().set(20L, "NUMBER-OF-ACCOUNTS")
                .set(customerNumber.longValue(), "CUSTOMER-NUMBER").set(null, "COMM-PCB-POINTER"), INQACCCU_LENGTH)
                .commarea();
        if (count.getString("COMM-SUCCESS").equals("N")) {
            return new ProgramResult(commarea.set("N", "COMM-SUCCESS").set("9", "COMM-FAIL-CODE"), null);
        }
        if (count.getNumber("NUMBER-OF-ACCOUNTS").intValue() > MAX_EXISTING_ACCOUNTS) {
            return new ProgramResult(commarea.set("N", "COMM-SUCCESS").set("8", "COMM-FAIL-CODE"), null);
        }
        String type = commarea.getString("COMM-ACC-TYPE");
        if (ACCOUNT_TYPES.stream().noneMatch(type::startsWith)) {
            return new ProgramResult(commarea.set("N", "COMM-SUCCESS").set("A", "COMM-FAIL-CODE"), null);
        }

        task.enq(ENQ_RESOURCE);
        long next;
        try {
            next = control.increment(SortCode.VALUE + "-ACCOUNT-LAST");
            control.increment(SortCode.VALUE + "-ACCOUNT-COUNT");
        } catch (IllegalStateException e) {
            throw new CicsAbend("HNCS", task.currentProgram());
        }
        String accountNumber = String.format(Locale.ROOT, "%08d", next % 100_000_000L);
        LocalDate today = task.clock().today();
        Account account = new Account("ACCT", String.format(Locale.ROOT, "%010d", customerNumber.longValue()),
                SortCode.VALUE, accountNumber, type, commarea.getNumber("COMM-INT-RT"), today,
                commarea.getNumber("COMM-OVERDR-LIM").intValue(), today, today.plusDays(30),
                commarea.getNumber("COMM-AVAIL-BAL"), commarea.getNumber("COMM-ACT-BAL"));
        try {
            accounts.insert(account);
        } catch (DataAccessException e) {
            task.deq(ENQ_RESOURCE);
            return new ProgramResult(commarea.set("N", "COMM-SUCCESS").set("7", "COMM-FAIL-CODE"), null);
        }
        String description = account.customerNumber() + String.format(Locale.ROOT, "%-8.8s", type)
                + today.format(DDMMYYYY) + account.nextStatement().format(DDMMYYYY);
        try {
            procTran.write(task.clock(), SortCode.VALUE, accountNumber,
                    String.format(Locale.ROOT, "%012d", task.taskNumber()), "OCA", description, BigDecimal.ZERO);
        } catch (DataAccessException e) {
            task.deq(ENQ_RESOURCE);
            throw new CicsAbend("HWPT", task.currentProgram());
        }
        task.deq(ENQ_RESOURCE);

        long opened = Long.parseLong(today.format(DDMMYYYY));
        commarea.set(Long.parseLong(SortCode.VALUE), "COMM-KEY", "COMM-SORTCODE")
                .set(Long.parseLong(accountNumber), "COMM-KEY", "COMM-NUMBER")
                .set(opened, "COMM-OPENED").set(opened, "COMM-LAST-STMT-DT")
                .set(Long.parseLong(account.nextStatement().format(DDMMYYYY)), "COMM-NEXT-STMT-DT")
                .set("ACCT", "COMM-EYECATCHER").set("Y", "COMM-SUCCESS").set("", "COMM-FAIL-CODE");
        return new ProgramResult(commarea, null);
    }
}
