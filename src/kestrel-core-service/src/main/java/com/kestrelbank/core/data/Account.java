package com.kestrelbank.core.data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Row of ACCOUNT (DB2 table ACCOUNT, copybook ACCDB2). */
public record Account(String eyecatcher, String customerNumber, String sortcode, String number, String type,
        BigDecimal interestRate, LocalDate opened, Integer overdraftLimit, LocalDate lastStatement,
        LocalDate nextStatement, BigDecimal availableBalance, BigDecimal actualBalance) {
}
