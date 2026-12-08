package com.kestrelbank.core.customer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CustomerRulesTest {

    @ParameterizedTest
    @ValueSource(strings = {"Professor A B", "Mr A B", "Mrs A B", "Miss A B", "Ms A B", "Dr A B", "Drs A B",
            "Lord A B", "Sir A B", "Lady A B", ""})
    void titleCheckAcceptsEveryAllowedTitleAndABlankName(String name) {
        assertThat(CustomerRules.hasAllowedTitle(name)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Captain Jack Sparrow", "mr lower case", "Mister A B", "Rev A B", "MR A B"})
    void titleCheckRejectsTitlesNotInTheAllowedList(String name) {
        assertThat(CustomerRules.hasAllowedTitle(name)).isFalse();
    }

    @Test
    void titleCheckTreatsALeadingSpaceAsABlankTitle() {
        assertThat(CustomerRules.hasAllowedTitle(" Anything Goes")).isTrue();
    }

    @Test
    void titleCheckOnlyComparesTheFirstNineCharactersOfTheFirstWord() {
        assertThat(CustomerRules.hasAllowedTitle("Professorial Smith")).isTrue();
        assertThat(CustomerRules.hasAllowedTitle("Mrs")).isTrue();
    }

    @Test
    void datesAreCarriedAsDdmmyyyyNumbersAndZeroWhenAbsent() {
        assertThat(CustomerRules.ddmmyyyy(LocalDate.of(1912, 6, 23))).isEqualTo(23061912);
        assertThat(CustomerRules.ddmmyyyy(null)).isZero();
        assertThat(CustomerRules.fromDdmmyyyy(1012030)).isEqualTo(LocalDate.of(2030, 1, 1));
        assertThat(CustomerRules.fromDdmmyyyy(15131990)).isNull();
    }

    @Test
    void customerProcTranDescriptionIsSortcodeNumberFirst14NameCharsAndSlashedDob() {
        assertThat(CustomerRules.customerProcTranDescription("987654", "0000000031", "Mr Alan T Turing", 23061912))
                .isEqualTo("9876540000000031Mr Alan T Turi23/06/1912");
        assertThat(CustomerRules.customerProcTranDescription("987654", "0000000031", "Mr A", 1011980))
                .isEqualTo("9876540000000031Mr A          01/01/1980");
    }

    @Test
    void dateOfBirthCheckRejectsYearsBefore1601WithO() {
        assertThat(CreateCustomerProgram.dateOfBirthFailure(28061491, LocalDate.of(2026, 1, 15))).isEqualTo("O");
    }

    @Test
    void dateOfBirthCheckRejectsAnInvalidCalendarDateWithZ() {
        assertThat(CreateCustomerProgram.dateOfBirthFailure(15131990, LocalDate.of(2026, 1, 15))).isEqualTo("Z");
        assertThat(CreateCustomerProgram.dateOfBirthFailure(30022000, LocalDate.of(2026, 1, 15))).isEqualTo("Z");
    }

    @Test
    void dateOfBirthCheckRejectsCustomersOlderThan150YearsWithO() {
        assertThat(CreateCustomerProgram.dateOfBirthFailure(1011875, LocalDate.of(2026, 1, 15))).isEqualTo("O");
        assertThat(CreateCustomerProgram.dateOfBirthFailure(1011876, LocalDate.of(2026, 1, 15))).isNull();
    }

    @Test
    void dateOfBirthCheckRejectsAFutureDateOfBirthWithY() {
        assertThat(CreateCustomerProgram.dateOfBirthFailure(16012026, LocalDate.of(2026, 1, 15))).isEqualTo("Y");
        assertThat(CreateCustomerProgram.dateOfBirthFailure(15012026, LocalDate.of(2026, 1, 15))).isNull();
    }
}
