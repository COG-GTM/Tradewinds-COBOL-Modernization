package com.kestrelbank.core.account;

import com.kestrelbank.core.data.Account;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.function.Function;

/**
 * The twelve account fields the account COMMAREAs share (copybooks INQACC, INQACCCU, UPDACC, DELACC:
 * {@code <prefix>EYE ... <prefix>ACTUAL-BAL}), filled from an ACCOUNT row the way the COBOL MOVEs do:
 * dates as DDMMYYYY numbers (DB2-DATE-REFORMAT), unsigned {@code 9(4)V99} interest rate and {@code 9(8)}
 * overdraft. INQACC declares CUSTNO / SCODE numeric ({@code 9(10)} / {@code 9(6)}), the others
 * alphanumeric.
 */
final class AccountFields {

    private AccountFields() {
    }

    static Map<String, Object> put(Map<String, Object> target, String prefix, Account a, boolean numericKeys) {
        Function<LocalDate, Long> ddmmyyyy = d -> d == null ? 0L
                : d.getDayOfMonth() * 1_000_000L + d.getMonthValue() * 10_000L + d.getYear();
        target.put(prefix + "EYE", a.eyecatcher());
        target.put(prefix + "CUSTNO", numericKeys ? Long.parseLong(a.customerNumber()) : a.customerNumber());
        target.put(prefix + "SCODE", numericKeys ? Long.parseLong(a.sortcode()) : a.sortcode());
        target.put(prefix + "ACCNO", Long.parseLong(a.number()));
        target.put(prefix + "ACC-TYPE", a.type());
        target.put(prefix + "INT-RATE", a.interestRate() == null ? BigDecimal.ZERO : a.interestRate().abs());
        target.put(prefix + "OPENED", ddmmyyyy.apply(a.opened()));
        target.put(prefix + "OVERDRAFT", a.overdraftLimit() == null ? 0L : Math.abs(a.overdraftLimit() % 100_000_000L));
        target.put(prefix + "LAST-STMT-DT", ddmmyyyy.apply(a.lastStatement()));
        target.put(prefix + "NEXT-STMT-DT", ddmmyyyy.apply(a.nextStatement()));
        target.put(prefix + "AVAIL-BAL", a.availableBalance());
        target.put(prefix + "ACTUAL-BAL", a.actualBalance());
        return target;
    }
}
