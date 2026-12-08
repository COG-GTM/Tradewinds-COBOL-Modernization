package com.kestrelbank.core.payment;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * COBOL {@code PIC S9(10)V99 COMP-3} money (COMM-AMT, HV-ACCOUNT-AVAIL-BAL, WS-DIFFERENCE, ...).
 * A COMPUTE or MOVE into such a field without ROUNDED or ON SIZE ERROR truncates extra decimal
 * places and silently drops high-order integer digits beyond the 10 the PIC holds.
 */
final class PackedMoney {

    private static final BigDecimal INTEGER_LIMIT = BigDecimal.TEN.pow(10);

    private PackedMoney() {
    }

    static BigDecimal of(BigDecimal value) {
        BigDecimal truncated = value.setScale(2, RoundingMode.DOWN);
        BigDecimal wrapped = truncated.remainder(INTEGER_LIMIT);
        return wrapped.setScale(2, RoundingMode.UNNECESSARY);
    }
}
