package com.kestrelbank.core.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class PackedMoneyTest {

    @Test
    void moneyIsHeldAtScale2WithExtraDecimalsTruncatedNotRounded() {
        assertThat(PackedMoney.of(new BigDecimal("12.349"))).isEqualTo(new BigDecimal("12.34"));
        assertThat(PackedMoney.of(new BigDecimal("-12.349"))).isEqualTo(new BigDecimal("-12.34"));
        assertThat(PackedMoney.of(new BigDecimal("5"))).isEqualTo(new BigDecimal("5.00"));
    }

    @Test
    void computeIntoS9of10V99DropsHighOrderDigitsBeyondTen() {
        assertThat(PackedMoney.of(new BigDecimal("12345678901.25"))).isEqualTo(new BigDecimal("2345678901.25"));
        assertThat(PackedMoney.of(new BigDecimal("-10000000000.01"))).isEqualTo(new BigDecimal("-0.01"));
        assertThat(PackedMoney.of(new BigDecimal("9999999999.99"))).isEqualTo(new BigDecimal("9999999999.99"));
    }
}
