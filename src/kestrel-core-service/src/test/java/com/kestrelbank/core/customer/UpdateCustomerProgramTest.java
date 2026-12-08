package com.kestrelbank.core.customer;

import static org.assertj.core.api.Assertions.assertThat;

import com.kestrelbank.core.cics.CicsTaskRunner;
import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.data.Customer;
import com.kestrelbank.core.data.CustomerRepository;
import com.kestrelbank.core.data.SeedLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class UpdateCustomerProgramTest {

    private static final String ORIGINAL_NAME = "Ms Natalie U Walker";

    @Autowired
    CicsTaskRunner runner;

    @Autowired
    SeedLoader seed;

    @Autowired
    CustomerRepository customers;

    @AfterEach
    void reseed() {
        seed.reset();
    }

    private Commarea update(String custno, String name, String address) {
        return runner.run("UPDCUST", new Commarea().set("CUST", "COMM-EYE").set("987654", "COMM-SCODE")
                .set(custno, "COMM-CUSTNO").set(name, "COMM-NAME").set(address, "COMM-ADDR")
                .set(1011999, "COMM-DOB").set(999, "COMM-CREDIT-SCORE")).result().commarea();
    }

    private Customer customer3() {
        return customers.find("987654", "0000000003").orElseThrow();
    }

    @Test
    void updateCustomerRejectsTitleNotInAllowedList() {
        Commarea c = update("0000000003", "Captain New Name", "1 New Road");

        assertThat(c.getString("COMM-UPD-SUCCESS")).isEqualTo("N");
        assertThat(c.getString("COMM-UPD-FAIL-CD")).isEqualTo("T");
        assertThat(customer3().name()).isEqualTo(ORIGINAL_NAME);
    }

    @Test
    void updateCustomerNotFoundFailsWithCode1() {
        Commarea c = update("0000000999", "Mr Nobody", "Nowhere");

        assertThat(c.getString("COMM-UPD-SUCCESS")).isEqualTo("N");
        assertThat(c.getString("COMM-UPD-FAIL-CD")).isEqualTo("1");
    }

    @Test
    void updateCustomerRejectsBlankNameAndBlankAddressWithCode4() {
        Commarea c = update("0000000003", "", "");

        assertThat(c.getString("COMM-UPD-SUCCESS")).isEqualTo("N");
        assertThat(c.getString("COMM-UPD-FAIL-CD")).isEqualTo("4");
    }

    @Test
    void updateCustomerTreatsALeadingSpaceAsABlankField() {
        Commarea c = update("0000000003", " Mr Leading", " 1 Leading Lane");

        assertThat(c.getString("COMM-UPD-FAIL-CD")).isEqualTo("4");
    }

    @Test
    void updateCustomerWithOnlyAnAddressChangesTheAddressAndKeepsTheName() {
        Commarea c = update("0000000003", "", "7 Changed Avenue, Derby");

        assertThat(c.getString("COMM-UPD-SUCCESS")).isEqualTo("Y");
        assertThat(c.getString("COMM-NAME")).isEqualTo(ORIGINAL_NAME);
        assertThat(customer3().address()).isEqualTo("7 Changed Avenue, Derby");
        assertThat(customer3().name()).isEqualTo(ORIGINAL_NAME);
    }

    @Test
    void updateCustomerWithOnlyANameChangesTheNameAndKeepsTheAddress() {
        String address = customer3().address();

        Commarea c = update("0000000003", "Dr New Name", "");

        assertThat(c.getString("COMM-UPD-SUCCESS")).isEqualTo("Y");
        assertThat(customer3().name()).isEqualTo("Dr New Name");
        assertThat(customer3().address()).isEqualTo(address);
        assertThat(c.getString("COMM-ADDR")).isEqualTo(address);
    }

    @Test
    void updateCustomerWithNameAndAddressChangesBoth() {
        update("0000000003", "Mrs Both Changed", "2 Both Street");

        assertThat(customer3().name()).isEqualTo("Mrs Both Changed");
        assertThat(customer3().address()).isEqualTo("2 Both Street");
    }

    @Test
    void updateCustomerIgnoresDateOfBirthAndCreditScoreAndReturnsTheStoredValues() {
        Customer before = customer3();

        Commarea c = update("0000000003", "Mrs Both Changed", "2 Both Street");

        assertThat(customer3().dateOfBirth()).isEqualTo(before.dateOfBirth());
        assertThat(customer3().creditScore()).isEqualTo(before.creditScore());
        assertThat(c.get("COMM-DOB")).isEqualTo(CustomerRules.ddmmyyyy(before.dateOfBirth()));
        assertThat(c.get("COMM-CREDIT-SCORE")).isEqualTo(before.creditScore());
    }
}
