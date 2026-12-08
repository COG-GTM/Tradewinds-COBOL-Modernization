package com.kestrelbank.core.screen;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Screen-only validation rules of the BMS teller screens (no business program involved). */
class ScreenValidationTest {

    private static BmsMap keyed(BmsMap map, String... fieldValues) {
        for (int i = 0; i < fieldValues.length; i += 2) {
            map.receive(fieldValues[i], fieldValues[i + 1]);
        }
        return map;
    }

    private static BmsMap customerMap(String... fieldValues) {
        return keyed(new BmsMap("BNK1DC", "BNK1DCM", "COMPANY", 55, "CUSTNO", 10, "SORTC", 6, "CUSTNO2", 10,
                "CUSTNAM", 60, "CUSTAD1", 60, "CUSTAD2", 60, "CUSTAD3", 40, "DOBDD", 2, "DOBMM", 2, "DOBYY", 4,
                "CREDSC", 3, "SCRDTDD", 2, "SCRDTMM", 2, "SCRDTYY", 4, "MESSAGE", 79, "DUMMY", 1), fieldValues);
    }

    private static BmsMap createCustomerMap(String... fieldValues) {
        return keyed(new BmsMap("BNK1CC", "BNK1CCM", "COMPANY", 55, "CUSTTIT", 10, "CHRISTN", 20, "CUSTINS", 2,
                "CUSTSN", 20, "CUSTAD1", 60, "CUSTAD2", 60, "CUSTAD3", 40, "DOBDD", 2, "DOBMM", 2, "DOBYY", 4,
                "SORTC", 6, "CUSTNO2", 10, "CREDSC", 3, "SCRDTDD", 2, "SCRDTMM", 2, "SCRDTYY", 4, "MESSAGE", 79,
                "DUMMY", 1), fieldValues);
    }

    private static BmsMap createAccountMap(String... fieldValues) {
        return keyed(new BmsMap("BNK1CA", "BNK1CAM", "COMPANY", 61, "CUSTNO", 10, "ACCTYP", 8, "INTRT", 7,
                "OVERDR", 8, "MESSAGE", 79, "DUMMY", 1), fieldValues);
    }

    private static BmsMap updateAccountMap(String... fieldValues) {
        return keyed(new BmsMap("BNK1UA", "BNK1UAM", "COMPANY", 55, "ACCNO", 8, "CUSTNO", 10, "SORTC", 6,
                "ACCNO2", 8, "ACTYPE", 8, "INTRT", 7, "OPENDD", 2, "OPENMM", 2, "OPENYY", 4, "OVERDR", 8,
                "LSTMTDD", 2, "LSTMTMM", 2, "LSTMTYY", 4, "NSTMTDD", 2, "NSTMTMM", 2, "NSTMTYY", 4, "AVBAL", 14,
                "ACTBAL", 14, "MESSAGE", 79, "DUMMY", 1), fieldValues);
    }

    private static BmsMap amountMap(String amount) {
        return keyed(new BmsMap("BNK1CD", "BNK1CDM", "AMT", 13, "MESSAGE", 79), "AMT", amount);
    }

    @Test
    void BNKMENU_routes_each_menu_option_to_its_screen_transaction() {
        assertThat(MenuScreen.ROUTES).containsEntry("1", "ODCS").containsEntry("2", "ODAC")
                .containsEntry("3", "OCCS").containsEntry("4", "OCAC");
    }

    @Test
    void BNK1DCS_requires_a_customer_number() {
        BmsMap map = customerMap();
        assertThat(CustomerScreen.edit(map)).isFalse();
        assertThat(map.get("MESSAGE").stripTrailing()).isEqualTo("Please enter a customer number.");
    }

    @Test
    void BNK1DCS_rejects_delete_or_update_of_customer_zero_and_sort_code_zero() {
        BmsMap map = customerMap("CUSTNO", "0000000000");
        assertThat(CustomerScreen.validate(map, "987654")).isFalse();
        assertThat(map.get("MESSAGE").stripTrailing()).isEqualTo("The customer number is not VALID.");
        BmsMap other = customerMap("CUSTNO", "0000000001");
        assertThat(CustomerScreen.validate(other, "000000")).isFalse();
        assertThat(other.get("MESSAGE").stripTrailing())
                .isEqualTo("The Sort code / Customer number combination is not VALID.");
    }

    @Test
    void BNK1DCS_update_requires_a_known_title_and_a_non_blank_address() {
        BmsMap badTitle = customerMap("CUSTNAM", "King Arthur", "CUSTAD1", "1 Castle", "CUSTAD2", "", "CUSTAD3", "");
        assertThat(CustomerScreen.editUpdate(badTitle)).isFalse();
        assertThat(badTitle.get("MESSAGE").stripTrailing())
                .isEqualTo("Valid titles are: Mr,Mrs,Miss,Ms,Dr,Professor,Drs,Lord,Sir,Lady");
        BmsMap blankAddress = customerMap("CUSTNAM", "Mr Arthur", "CUSTAD1", "", "CUSTAD2", "", "CUSTAD3", "");
        assertThat(CustomerScreen.editUpdate(blankAddress)).isFalse();
        assertThat(blankAddress.get("MESSAGE").stripTrailing())
                .isEqualTo("Address must not be all spaces - please reenter");
    }

    @Test
    void BNK1CCS_refuses_to_create_while_a_previous_customer_is_shown() {
        BmsMap map = createCustomerMap("CUSTNO2", "0000000042");
        assertThat(CreateCustomerScreen.edit(map)).isFalse();
        assertThat(map.get("MESSAGE").stripTrailing()).isEqualTo("Please clear screen before creating new user");
    }

    @Test
    void BNK1CCS_blank_and_unknown_titles_get_differently_ordered_messages() {
        BmsMap blank = createCustomerMap();
        assertThat(CreateCustomerScreen.edit(blank)).isFalse();
        assertThat(blank.get("MESSAGE").stripTrailing())
                .isEqualTo("Valid titles are: Mr,Mrs,Miss,Ms,Dr,Professor,Drs,Lord,Sir,Lady");
        BmsMap unknown = createCustomerMap("CUSTTIT", "King");
        assertThat(CreateCustomerScreen.edit(unknown)).isFalse();
        assertThat(unknown.get("MESSAGE").stripTrailing())
                .isEqualTo("Valid titles are: Mr,Mrs,Miss,Ms,Dr,Drs,Professor,Lord,Sir,Lady");
    }

    @Test
    void BNK1CCS_normalises_the_title_and_requires_a_first_name() {
        BmsMap map = createCustomerMap("CUSTTIT", "MR");
        assertThat(CreateCustomerScreen.edit(map)).isFalse();
        assertThat(map.get("CUSTTIT").stripTrailing()).isEqualTo("Mr");
        assertThat(map.get("MESSAGE").stripTrailing()).isEqualTo("Please supply a valid First Name");
    }

    @Test
    void BNK1CCS_date_of_birth_must_be_numeric_and_a_real_day() {
        BmsMap nonNumeric = createCustomerMap("CUSTTIT", "Mr", "CHRISTN", "Arthur", "CUSTSN", "Pendragon",
                "CUSTAD1", "1 Castle", "DOBDD", "AB", "DOBMM", "01", "DOBYY", "1970");
        assertThat(CreateCustomerScreen.edit(nonNumeric)).isFalse();
        assertThat(nonNumeric.get("MESSAGE").stripTrailing()).isEqualTo("Non numeric Date of Birth DD entered");
        BmsMap badMonth = createCustomerMap("CUSTTIT", "Mr", "CHRISTN", "Arthur", "CUSTSN", "Pendragon",
                "CUSTAD1", "1 Castle", "DOBDD", "01", "DOBMM", "13", "DOBYY", "1970");
        assertThat(CreateCustomerScreen.edit(badMonth)).isFalse();
        assertThat(badMonth.get("MESSAGE").stripTrailing()).isEqualTo("Please supply a valid Date of Birth (MM)");
    }

    @Test
    void BNK1CAC_requires_a_customer_number_and_a_known_account_type() {
        assertThat(CreateAccountScreen.edit(createAccountMap())).isEqualTo("Please enter a 10 digit Customer Number");
        assertThat(CreateAccountScreen.edit(createAccountMap("CUSTNO", "1", "ACCTYP", "BOND")))
                .isEqualTo(CreateAccountScreen.TYPE_MESSAGE);
    }

    @Test
    void BNK1CAC_interest_rate_rules() {
        assertThat(CreateAccountScreen.editInterestRate(createAccountMap()))
                .isEqualTo("Please supply a numeric interest rate");
        assertThat(CreateAccountScreen.editInterestRate(createAccountMap("INTRT", "1.2.3")))
                .isEqualTo("Use one decimal point for interest rate only");
        assertThat(CreateAccountScreen.editInterestRate(createAccountMap("INTRT", "-1")))
                .isEqualTo("Please supply a zero or positive interest rate");
        assertThat(CreateAccountScreen.editInterestRate(createAccountMap("INTRT", "12345")))
                .isEqualTo("Please supply an interest rate less than 9999.99%");
        assertThat(CreateAccountScreen.editInterestRate(createAccountMap("INTRT", "1.25"))).isNull();
    }

    @Test
    void BNK1UAC_requires_an_interest_rate_before_PF5() {
        BmsMap map = updateAccountMap("ACTYPE", "CURRENT");
        assertThat(UpdateAccountScreen.validate(map)).isFalse();
        assertThat(map.get("MESSAGE").stripTrailing()).isEqualTo("Please supply a numeric interest rate then press PF5.");
    }

    @Test
    void BNK1UAC_loan_and_mortgage_accounts_cannot_have_a_zero_rate() {
        BmsMap map = updateAccountMap("ACTYPE", "LOAN", "INTRT", "0000.00");
        assertThat(UpdateAccountScreen.validate(map)).isFalse();
        assertThat(map.get("MESSAGE").stripTrailing())
                .isEqualTo("Interest rate cannot be 0 with this account type. Correct and press PF5.");
    }

    @Test
    void BNK1UAC_rejects_only_impossible_statement_days() {
        assertThat(UpdateAccountScreen.impossibleDay(31, 4)).isTrue();
        assertThat(UpdateAccountScreen.impossibleDay(30, 2)).isTrue();
        assertThat(UpdateAccountScreen.impossibleDay(29, 2)).isFalse();
        assertThat(UpdateAccountScreen.impossibleDay(31, 12)).isFalse();
    }

    @Test
    void BNK1UAC_reads_keyed_balances_as_sign_ten_digits_point_two_decimals() {
        assertThat(UpdateAccountScreen.keyedBalance("-0000000012.34")).isEqualByComparingTo(new BigDecimal("-12.34"));
        assertThat(UpdateAccountScreen.keyedBalance("+0000001000.00")).isEqualByComparingTo(new BigDecimal("1000"));
    }

    @Test
    void BNK1CRA_and_BNK1TFN_amount_must_be_keyed_and_numeric() {
        assertThat(AmountInput.validate(amountMap(""), false).message()).isEqualTo(AmountInput.NOT_NUMERIC);
        assertThat(AmountInput.validate(amountMap("12A"), false).message())
                .isEqualTo("Please supply a numeric amount.");
        assertThat(AmountInput.validate(amountMap("1.2.3"), true).message())
                .isEqualTo("Use one decimal point for amount only.");
        assertThat(AmountInput.validate(amountMap("12.50"), false).message()).isNull();
    }

    @Test
    void BNK1CRA_embedded_spaces_message_loses_its_last_word_but_BNK1TFN_keeps_it() {
        assertThat(AmountInput.validate(amountMap("1 2"), false).message())
                .isEqualTo("Please supply a numeric amount without embedded");
        assertThat(AmountInput.validate(amountMap("1 2"), true).message())
                .isEqualTo("Please supply a numeric amount without embedded  spaces.");
    }

    @Test
    void BNK1TFN_transfer_amount_must_be_positive() {
        assertThat(AmountInput.validate(amountMap("-5"), true).message()).isEqualTo(AmountInput.POSITIVE);
        assertThat(AmountInput.validate(amountMap("0"), true).message()).isEqualTo(AmountInput.POSITIVE);
    }
}
