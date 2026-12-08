package com.kestrelbank.core.customer;

import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.cics.TaskContext;
import com.kestrelbank.core.data.Customer;
import com.kestrelbank.core.data.CustomerRepository;
import com.kestrelbank.core.support.ControlRecords;
import com.kestrelbank.core.support.ProcTranWriter;
import com.kestrelbank.core.support.SortCode;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * CRECUST: validate the title, run the asynchronous credit check (five CRDTAGYn child tasks), validate
 * the date of birth, then allocate the next customer number, write CUSTOMER and an OCC PROCTRAN row.
 */
@Component
public class CreateCustomerProgram implements CicsProgram {

    static final String CHANNEL = "CIPCREDCHANN";
    static final int AGENCIES = 5;
    static final Duration CREDIT_CHECK_WAIT = Duration.ofSeconds(3);
    static final String CUSTOMER_COUNT = SortCode.VALUE + "-CUSTOMER-COUNT";
    static final String CUSTOMER_LAST = SortCode.VALUE + "-CUSTOMER-LAST";

    private final CustomerRepository customers;
    private final ControlRecords control;
    private final ProcTranWriter procTran;

    public CreateCustomerProgram(CustomerRepository customers, ControlRecords control, ProcTranWriter procTran) {
        this.customers = customers;
        this.control = control;
        this.procTran = procTran;
    }

    @Override
    public String name() {
        return "CRECUST";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea c = request.commarea();
        TaskContext task = request.task();
        if (!CustomerRules.hasAllowedTitle(c.getString("COMM-NAME"))) {
            return fail(c, "T");
        }
        LocalDate origDate = task.clock().today();
        String creditFailure = creditCheck(c, task, origDate);
        if (creditFailure != null) {
            c.set(0, "COMM-CREDIT-SCORE");
            c.set(CustomerRules.ddmmyyyy(origDate), "COMM-CS-REVIEW-DATE");
            return fail(c, creditFailure);
        }
        String dobFailure = dateOfBirthFailure(c.getNumber("COMM-DATE-OF-BIRTH").longValue(), task.clock().today());
        if (dobFailure != null) {
            return fail(c, dobFailure);
        }
        String counter = "CBSACUST" + SortCode.VALUE;
        task.enq(counter);
        // UPD-NCS / GET-LAST-CUSTOMER-VSAM: the last-customer counter is bumped before the WRITE.
        long number = control.increment(CUSTOMER_LAST);
        c.set(number, "COMM-KEY", "COMM-NUMBER");
        String key = String.format(Locale.ROOT, "%010d", number);
        if (customers.find(SortCode.VALUE, key).isPresent()) {
            task.deq(counter);
            return fail(c, "1");
        }
        long dob = c.getNumber("COMM-DATE-OF-BIRTH").longValue();
        customers.insert(new Customer("CUST", SortCode.VALUE, key, c.getString("COMM-NAME"),
                c.getString("COMM-ADDRESS"), CustomerRules.fromDdmmyyyy(dob),
                c.getNumber("COMM-CREDIT-SCORE").intValue(),
                CustomerRules.fromDdmmyyyy(c.getNumber("COMM-CS-REVIEW-DATE").longValue())));
        control.increment(CUSTOMER_COUNT);
        control.setNumber(CUSTOMER_LAST, number);
        procTran.write(task.clock(), SortCode.VALUE, "00000000", String.format(Locale.ROOT, "%012d", task.taskNumber()), "OCC",
                CustomerRules.customerProcTranDescription(SortCode.VALUE, key, c.getString("COMM-NAME"), dob),
                BigDecimal.ZERO);
        task.deq(counter);
        c.set("CUST", "COMM-EYECATCHER");
        c.set(Integer.parseInt(SortCode.VALUE), "COMM-KEY", "COMM-SORTCODE");
        c.set("Y", "COMM-SUCCESS");
        c.set("", "COMM-FAIL-CODE");
        return new ProgramResult(c, null);
    }

    private static ProgramResult fail(Commarea c, String code) {
        c.set("N", "COMM-SUCCESS");
        c.set(code, "COMM-FAIL-CODE");
        return new ProgramResult(c, null);
    }

    private record Child(int agency, String token, Instant doneAt, Commarea container) {
    }

    /**
     * CREDIT-CHECK: PUT a copy of the COMMAREA into containers CIPA-CIPE, RUN TRANSID OCR1-OCR5, DELAY 3
     * seconds, then FETCH ANY NOSUSPEND every child that has finished and average the scores. On success
     * sets COMM-CREDIT-SCORE and COMM-CS-REVIEW-DATE and returns null; otherwise returns the fail code.
     */
    private static String creditCheck(Commarea c, TaskContext task, LocalDate origDate) {
        List<Child> children = new ArrayList<>();
        for (int agency = 1; agency <= AGENCIES; agency++) {
            Commarea container = Commarea.copyOf(c.asMap());
            String token = String.format(Locale.ROOT, "CHILDTKN%08d", agency);
            task.event("RUN_TRANSID", "OCR" + agency, CHANNEL, token);
            Duration took = CreditAgency.run(agency, container, task);
            task.event("CHILD_DONE", token, "CRDTAGY" + agency,
                    String.format(Locale.ROOT, "%.3f", took.toMillis() / 1000.0));
            children.add(new Child(agency, token, task.clock().now().plus(took), container));
        }
        task.clock().delay(CREDIT_CHECK_WAIT);
        Instant now = task.clock().now();
        children.sort(Comparator.comparing(Child::doneAt));
        int retrieved = 0;
        long total = 0;
        for (Child child : children) {
            if (child.doneAt().isAfter(now)) {
                // FETCH ANY NOSUSPEND -> NOTFINISHED: the remaining agencies timed out.
                break;
            }
            task.event("FETCH_CHILD", child.token(), "OCR" + child.agency());
            retrieved++;
            total += child.container().getNumber("COMM-CREDIT-SCORE").longValue();
        }
        if (retrieved == 0) {
            return children.isEmpty() ? "G" : "C";
        }
        c.set((int) (total / retrieved), "COMM-CREDIT-SCORE");
        // COMPUTE WS-REVIEW-DATE-ADD = ((21 - 1) * FUNCTION RANDOM(EIBTASKN)) + 1.
        long add = task.random().random(task.taskNumber()).multiply(BigDecimal.valueOf(20)).longValue() + 1;
        c.set(CustomerRules.ddmmyyyy(origDate.plusDays(add)), "COMM-CS-REVIEW-DATE");
        return null;
    }

    /** DATE-OF-BIRTH-CHECK: year < 1601 -> O, not a calendar date -> Z, older than 150 -> O, future -> Y. */
    static String dateOfBirthFailure(long dob, LocalDate today) {
        int year = (int) (dob % 10_000);
        if (year < 1601) {
            return "O";
        }
        LocalDate birth = CustomerRules.fromDdmmyyyy(dob);
        if (birth == null) {
            return "Z";
        }
        if (today.getYear() - year > 150) {
            return "O";
        }
        return today.isBefore(birth) ? "Y" : null;
    }
}
