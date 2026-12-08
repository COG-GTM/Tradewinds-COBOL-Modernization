package com.kestrelbank.core.customer;

import com.kestrelbank.core.cics.CicsProgram;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.ProgramRequest;
import com.kestrelbank.core.cics.ProgramResult;
import com.kestrelbank.core.data.Customer;
import com.kestrelbank.core.data.CustomerRepository;
import com.kestrelbank.core.support.SortCode;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * UPDCUST: change a customer's name and/or address. Date of birth and credit score in the COMMAREA are
 * ignored; the stored record is returned in the COMMAREA.
 */
@Component
public class UpdateCustomerProgram implements CicsProgram {

    private final CustomerRepository customers;

    public UpdateCustomerProgram(CustomerRepository customers) {
        this.customers = customers;
    }

    @Override
    public String name() {
        return "UPDCUST";
    }

    @Override
    public ProgramResult execute(ProgramRequest request) {
        Commarea c = request.commarea();
        c.set(SortCode.VALUE, "COMM-SCODE");
        String name = c.getString("COMM-NAME");
        String address = c.getString("COMM-ADDR");
        if (!CustomerRules.hasAllowedTitle(name)) {
            return fail(c, "T");
        }
        Optional<Customer> stored;
        try {
            stored = customers.find(SortCode.VALUE, c.getString("COMM-CUSTNO"));
        } catch (DataAccessException e) {
            return fail(c, "2");
        }
        if (stored.isEmpty()) {
            return fail(c, "1");
        }
        // COMM-NAME = SPACES OR COMM-NAME(1:1) = ' ' (the same test for COMM-ADDR).
        boolean nameBlank = name.isEmpty() || name.charAt(0) == ' ';
        boolean addressBlank = address.isEmpty() || address.charAt(0) == ' ';
        if (nameBlank && addressBlank) {
            return fail(c, "4");
        }
        Customer old = stored.get();
        String newName = old.name();
        String newAddress = old.address();
        if (nameBlank && !address.isBlank()) {
            newAddress = address;
        }
        if (addressBlank && !name.isBlank()) {
            newName = name;
        }
        if (!nameBlank && !addressBlank) {
            newName = name;
            newAddress = address;
        }
        Customer updated = new Customer(old.eyecatcher(), old.sortcode(), old.number(), newName, newAddress,
                old.dateOfBirth(), old.creditScore(), old.csReviewDate());
        try {
            if (customers.update(updated) != 1) {
                return fail(c, "3");
            }
        } catch (DataAccessException e) {
            return fail(c, "3");
        }
        c.set(updated.eyecatcher(), "COMM-EYE");
        c.set(updated.sortcode(), "COMM-SCODE");
        c.set(updated.number(), "COMM-CUSTNO");
        c.set(updated.name(), "COMM-NAME");
        c.set(updated.address(), "COMM-ADDR");
        c.set(CustomerRules.ddmmyyyy(updated.dateOfBirth()), "COMM-DOB");
        c.set(updated.creditScore() == null ? 0 : updated.creditScore(), "COMM-CREDIT-SCORE");
        c.set(CustomerRules.ddmmyyyy(updated.csReviewDate()), "COMM-CS-REVIEW-DATE");
        c.set("Y", "COMM-UPD-SUCCESS");
        return new ProgramResult(c, null);
    }

    private static ProgramResult fail(Commarea c, String code) {
        c.set("N", "COMM-UPD-SUCCESS");
        c.set(code, "COMM-UPD-FAIL-CD");
        return new ProgramResult(c, null);
    }
}
