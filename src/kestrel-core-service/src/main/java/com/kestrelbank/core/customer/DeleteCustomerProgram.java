package com.kestrelbank.core.customer;

import com.kestrelbank.core.cics.CicsAbend;
import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.cics.TaskContext;
import com.kestrelbank.core.data.Account;
import com.kestrelbank.core.data.AccountRepository;
import com.kestrelbank.core.data.Customer;
import com.kestrelbank.core.data.CustomerRepository;
import com.kestrelbank.core.support.ProcTranWriter;
import com.kestrelbank.core.support.SortCode;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * DELCUS: delete a customer and all of the customer's accounts. Each account is deleted the way DELACC
 * does it (ACCOUNT row deleted, ODA PROCTRAN row with the actual balance), then the CUSTOMER record is
 * deleted with an ODC PROCTRAN row. The account deletion is implemented here, not by calling DELACC.
 */
@Component
public class DeleteCustomerProgram implements CicsProgram {

    /** INQACCCU returns at most 20 accounts (COMM-ACCOUNT-DETAILS OCCURS 1 TO 20). */
    static final int MAX_ACCOUNTS = 20;
    private static final DateTimeFormatter DDMMYYYY = DateTimeFormatter.ofPattern("ddMMyyyy");

    private final CustomerRepository customers;
    private final AccountRepository accounts;
    private final ProcTranWriter procTran;

    public DeleteCustomerProgram(CustomerRepository customers, AccountRepository accounts,
            ProcTranWriter procTran) {
        this.customers = customers;
        this.accounts = accounts;
        this.procTran = procTran;
    }

    @Override
    public String name() {
        return "DELCUS";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea c = request.commarea();
        TaskContext task = request.task();
        BigDecimal custno = c.getNumber("COMM-CUSTNO");
        ProgramResult inq = task.link("INQCUST", new Commarea().set(custno, "INQCUST-CUSTNO"), 269);
        if (inq.abend() != null) {
            return new ProgramResult(c, inq.abend());
        }
        if (inq.commarea().getString("INQCUST-INQ-SUCCESS").equals("N")) {
            c.set("N", "COMM-DEL-SUCCESS");
            c.set(inq.commarea().getString("INQCUST-INQ-FAIL-CD"), "COMM-DEL-FAIL-CD");
            return new ProgramResult(c, null);
        }
        String key = String.format(Locale.ROOT, "%010d", custno.longValue());
        for (Account account : customerAccounts(key, task)) {
            task.event("LINK", "DELACC", "126");
            deleteAccount(account.number(), task);
        }
        deleteCustomer(c, key, task);
        c.set("Y", "COMM-DEL-SUCCESS");
        c.set("", "COMM-DEL-FAIL-CD");
        return new ProgramResult(c, null);
    }

    /**
     * GET-ACCOUNTS: the INQACCCU LINK. INQACCCU itself LINKs INQCUST to check the customer (skipped for
     * customer numbers 0000000000 and 9999999999) and then reads the account cursor.
     */
    private List<Account> customerAccounts(String key, TaskContext task) {
        task.event("LINK", "INQACCCU", "1985");
        long number = Long.parseLong(key);
        if (number == InquireCustomerProgram.RANDOM_CUSTOMER || number == InquireCustomerProgram.LAST_CUSTOMER) {
            return List.of();
        }
        ProgramResult check = task.link("INQCUST", new Commarea().set(number, "INQCUST-CUSTNO"), 269);
        if (!check.commarea().getString("INQCUST-INQ-SUCCESS").equals("Y")) {
            return List.of();
        }
        List<Account> found = accounts.findByCustomer(SortCode.VALUE, key);
        return found.size() > MAX_ACCOUNTS ? found.subList(0, MAX_ACCOUNTS) : found;
    }

    /** DELACC: delete one account and write its ODA PROCTRAN row (a missing account is skipped). */
    private void deleteAccount(String accountNumber, TaskContext task) {
        // Same per-account ENQ as the payment programs, so a concurrent payment cannot change the balance
        // between this SELECT and the DELETE (held until the end of the task).
        task.enq("ACCOUNT-" + SortCode.VALUE + "-" + accountNumber);
        Optional<Account> found = accounts.find(SortCode.VALUE, accountNumber);
        if (found.isEmpty() || accounts.delete(SortCode.VALUE, accountNumber) != 1) {
            return;
        }
        Account a = found.get();
        String description = String.format(Locale.ROOT, "%-10s%-8s%s%sDELETE", a.customerNumber(), a.type(),
                a.lastStatement() == null ? "00000000" : a.lastStatement().format(DDMMYYYY),
                a.nextStatement() == null ? "00000000" : a.nextStatement().format(DDMMYYYY));
        procTran.write(task.clock(), SortCode.VALUE, a.number(), String.format(Locale.ROOT, "%012d", task.taskNumber()), "ODA",
                description, a.actualBalance());
    }

    /**
     * DEL-CUST-VSAM: read the customer for update (NOTFND ends quietly), copy it into the COMMAREA, delete
     * it and write the ODC PROCTRAN row.
     */
    private void deleteCustomer(Commarea c, String key, TaskContext task) {
        Optional<Customer> found = customers.find(SortCode.VALUE, key);
        if (found.isEmpty()) {
            return;
        }
        Customer customer = found.get();
        int dob = CustomerRules.ddmmyyyy(customer.dateOfBirth());
        c.set(customer.eyecatcher(), "COMM-EYE");
        c.set(customer.sortcode(), "COMM-SCODE");
        c.set(customer.number(), "COMM-CUSTNO");
        c.set(customer.name(), "COMM-NAME");
        c.set(customer.address(), "COMM-ADDR");
        c.set(dob, "COMM-DOB");
        c.set(customer.creditScore() == null ? 0 : customer.creditScore(), "COMM-CREDIT-SCORE");
        c.set(CustomerRules.ddmmyyyy(customer.csReviewDate()), "COMM-CS-REVIEW-DATE");
        if (customers.delete(SortCode.VALUE, key) != 1) {
            throw new CicsAbend("WPV7", task.currentProgram());
        }
        procTran.write(task.clock(), SortCode.VALUE, "00000000", String.format(Locale.ROOT, "%012d", task.taskNumber()), "ODC",
                CustomerRules.customerProcTranDescription(customer.sortcode(), customer.number(), customer.name(),
                        dob),
                BigDecimal.ZERO);
    }
}
