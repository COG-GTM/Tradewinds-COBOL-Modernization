package com.kestrelbank.core.data;

import java.time.LocalDate;

/** Row of CUSTOMER (relational form of the VSAM CUSTOMER KSDS, copybook CUSTOMER). */
public record Customer(String eyecatcher, String sortcode, String number, String name, String address,
        LocalDate dateOfBirth, Integer creditScore, LocalDate csReviewDate) {
}
