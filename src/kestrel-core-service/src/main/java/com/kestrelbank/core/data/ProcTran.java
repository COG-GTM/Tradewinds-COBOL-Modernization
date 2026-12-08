package com.kestrelbank.core.data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Row of PROCTRAN (DB2 table PROCTRAN, copybook PROCDB2). */
public record ProcTran(String eyecatcher, String sortcode, String number, LocalDate date, String time,
        String ref, String type, String description, BigDecimal amount) {
}
