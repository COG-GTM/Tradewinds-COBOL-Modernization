package com.kestrelbank.core.account;

import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRegistry;
import com.kestrelbank.core.cics.TaskContext;
import com.kestrelbank.core.data.CustomerRepository;
import com.kestrelbank.core.support.SortCode;
import java.math.BigDecimal;
import java.util.Locale;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * {@code EXEC CICS LINK PROGRAM('INQCUST ') COMMAREA(INQCUST-COMMAREA)} as CREACC (P010) and
 * INQACCCU (CUSTOMER-CHECK) issue it, returning {@code INQCUST-INQ-SUCCESS = 'Y'}. Uses the INQCUST
 * port when it is registered; otherwise records the same LINK trace and reads CUSTOMER directly with
 * INQCUST's semantics (customer 0 = random existing customer, 9999999999 = last customer; both succeed
 * when the customer file is not empty).
 */
@Component
class CustomerCheck {

    static final int INQCUST_LENGTH = 269;

    private final ProgramRegistry registry;
    private final CustomerRepository customers;

    CustomerCheck(@Lazy ProgramRegistry registry, CustomerRepository customers) {
        this.registry = registry;
        this.customers = customers;
    }

    boolean exists(TaskContext task, BigDecimal customerNumber) {
        if (registry.find("INQCUST").isPresent()) {
            Commarea inqcust = new Commarea().set(customerNumber.longValue(), "INQCUST-CUSTNO");
            return task.link("INQCUST", inqcust, INQCUST_LENGTH).commarea().getString("INQCUST-INQ-SUCCESS")
                    .equals("Y");
        }
        task.event("LINK", "INQCUST", String.valueOf(INQCUST_LENGTH));
        long number = customerNumber.longValue();
        if (number == 0L || number == 9_999_999_999L) {
            return customers.lastAtOrBelow(SortCode.VALUE, "9999999999").isPresent();
        }
        return customers.find(SortCode.VALUE, String.format(Locale.ROOT, "%010d", number)).isPresent();
    }
}
