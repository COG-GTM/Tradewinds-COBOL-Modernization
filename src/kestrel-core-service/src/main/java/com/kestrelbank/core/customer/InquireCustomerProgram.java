package com.kestrelbank.core.customer;

import com.kestrelbank.core.cics.CicsAbend;
import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.cics.TaskContext;
import com.kestrelbank.core.data.Customer;
import com.kestrelbank.core.data.CustomerRepository;
import com.kestrelbank.core.support.SortCode;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * INQCUST: read one CUSTOMER record into the INQCUST COMMAREA. Customer number 0000000000 asks for a
 * random customer, 9999999999 for the last (highest) customer on file.
 */
@Component
public class InquireCustomerProgram implements CicsProgram {

    static final long RANDOM_CUSTOMER = 0L;
    static final long LAST_CUSTOMER = 9_999_999_999L;
    static final int MAX_RANDOM_RETRIES = 1000;

    private final CustomerRepository customers;

    public InquireCustomerProgram(CustomerRepository customers) {
        this.customers = customers;
    }

    @Override
    public String name() {
        return "INQCUST";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea c = request.commarea();
        TaskContext task = request.task();
        c.set("N", "INQCUST-INQ-SUCCESS");
        c.set("0", "INQCUST-INQ-FAIL-CD");
        long requested = c.getNumber("INQCUST-CUSTNO").longValue();
        long highest = 0;
        long required = requested;
        if (requested == RANDOM_CUSTOMER || requested == LAST_CUSTOMER) {
            // READ-CUSTOMER-NCS / GET-LAST-CUSTOMER-VSAM: STARTBR at HIGH-VALUES + READPREV.
            // With no customers, READPREV lands on the control record (key 000000 9999999999).
            Optional<Customer> last = customers.lastAtOrBelow(SortCode.VALUE, "9999999999");
            c.set("Y", "INQCUST-INQ-SUCCESS");
            highest = last.map(customer -> Long.parseLong(customer.number())).orElse(LAST_CUSTOMER);
            required = highest;
        }
        // COMPUTE RANDOM-CUSTOMER = ((NCS-CUST-NO-VALUE - 1) * FUNCTION RANDOM(EIBTASKN)) + 1. With
        // NCS-CUST-NO-VALUE PIC 9(16) COMP the legacy runtime (-std=ibm) keeps no decimal places in the
        // intermediate product, so the RANDOM fraction is truncated away before the multiply.
        BigDecimal random = requested == RANDOM_CUSTOMER ? task.random().random(task.taskNumber()) : BigDecimal.ZERO;
        int retry = 0;
        boolean lastRetried = false;
        while (true) {
            if (requested == RANDOM_CUSTOMER) {
                required = (highest - 1) * random.longValue() + 1;
            }
            Optional<Customer> found = customers.find(SortCode.VALUE, String.format(Locale.ROOT, "%010d", required));
            if (found.isPresent()) {
                copyCustomer(c, found.get());
                return new ProgramResult(c, null);
            }
            if (requested == RANDOM_CUSTOMER) {
                if (retry >= MAX_RANDOM_RETRIES) {
                    c.set("N", "INQCUST-INQ-SUCCESS");
                    c.set("1", "INQCUST-INQ-FAIL-CD");
                    return new ProgramResult(c, null);
                }
                retry++;
                random = task.random().random();
            } else if (requested == LAST_CUSTOMER && !lastRetried) {
                // GET-LAST-CUSTOMER-VSAM is re-run but NCS-CUST-NO-VALUE is not refreshed, so the same
                // key is read again.
                lastRetried = true;
            } else if (requested != LAST_CUSTOMER) {
                c.set("N", "INQCUST-INQ-SUCCESS");
                c.set("1", "INQCUST-INQ-FAIL-CD");
                c.set("", "INQCUST-ADDR");
                c.set("", "INQCUST-NAME");
                return new ProgramResult(c, null);
            } else {
                throw new CicsAbend("CVR1", task.currentProgram());
            }
        }
    }

    private static void copyCustomer(Commarea c, Customer customer) {
        int dob = CustomerRules.ddmmyyyy(customer.dateOfBirth());
        int review = CustomerRules.ddmmyyyy(customer.csReviewDate());
        c.set(customer.eyecatcher(), "INQCUST-EYE");
        c.set(customer.sortcode(), "INQCUST-SCODE");
        c.set(Long.parseLong(customer.number()), "INQCUST-CUSTNO");
        c.set(customer.name(), "INQCUST-NAME");
        c.set(customer.address(), "INQCUST-ADDR");
        c.set(dob / 1_000_000, "INQCUST-DOB", "INQCUST-DOB-DD");
        c.set(dob / 10_000 % 100, "INQCUST-DOB", "INQCUST-DOB-MM");
        c.set(dob % 10_000, "INQCUST-DOB", "INQCUST-DOB-YYYY");
        c.set(customer.creditScore() == null ? 0 : customer.creditScore(), "INQCUST-CREDIT-SCORE");
        c.set(review / 1_000_000, "INQCUST-CS-REVIEW-DT", "INQCUST-CS-REVIEW-DD");
        c.set(review / 10_000 % 100, "INQCUST-CS-REVIEW-DT", "INQCUST-CS-REVIEW-MM");
        c.set(review % 10_000, "INQCUST-CS-REVIEW-DT", "INQCUST-CS-REVIEW-YYYY");
        c.set("Y", "INQCUST-INQ-SUCCESS");
    }
}
