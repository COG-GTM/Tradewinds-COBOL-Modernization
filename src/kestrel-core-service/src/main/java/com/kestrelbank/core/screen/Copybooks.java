package com.kestrelbank.core.screen;

import static com.kestrelbank.core.screen.CobolRecord.item;

import com.kestrelbank.core.screen.CobolRecord.Item;

/** The business-program COMMAREA copybooks (src/base/cobol_copy) the screens LINK with. */
final class Copybooks {

    private Copybooks() {
    }

    private static final String MONEY = "S9(10)V9(2)";

    static final Item INQCUST = item("INQCUST", "",
            item("INQCUST-EYE", "X(4)"), item("INQCUST-SCODE", "X(6)"), item("INQCUST-CUSTNO", "9(10)"),
            item("INQCUST-NAME", "X(60)"), item("INQCUST-ADDR", "X(160)"),
            item("INQCUST-DOB", "", item("INQCUST-DOB-DD", "9(2)"), item("INQCUST-DOB-MM", "9(2)"),
                    item("INQCUST-DOB-YYYY", "9(4)")),
            item("INQCUST-CREDIT-SCORE", "9(3)"),
            item("INQCUST-CS-REVIEW-DT", "", item("INQCUST-CS-REVIEW-DD", "9(2)"),
                    item("INQCUST-CS-REVIEW-MM", "9(2)"), item("INQCUST-CS-REVIEW-YYYY", "9(4)")),
            item("INQCUST-INQ-SUCCESS", "X(1)"), item("INQCUST-INQ-FAIL-CD", "X(1)"),
            item("INQCUST-PCB-POINTER", "POINTER"));

    static final Item CRECUST = item("CRECUST", "",
            item("COMM-EYECATCHER", "X(4)"),
            item("COMM-KEY", "", item("COMM-SORTCODE", "9(6)"), item("COMM-NUMBER", "9(10)")),
            item("COMM-NAME", "X(60)"), item("COMM-ADDRESS", "X(160)"), item("COMM-DATE-OF-BIRTH", "9(8)"),
            item("COMM-CREDIT-SCORE", "9(3)"), item("COMM-CS-REVIEW-DATE", "9(8)"),
            item("COMM-SUCCESS", "X(1)"), item("COMM-FAIL-CODE", "X(1)"));

    static final Item DELCUS = item("DELCUS", "",
            item("COMM-EYE", "X(4)"), item("COMM-SCODE", "X(6)"), item("COMM-CUSTNO", "X(10)"),
            item("COMM-NAME", "X(60)"), item("COMM-ADDR", "X(160)"), item("COMM-DOB", "9(8)"),
            item("COMM-CREDIT-SCORE", "9(3)"), item("COMM-CS-REVIEW-DATE", "9(8)"),
            item("COMM-DEL-SUCCESS", "X(1)"), item("COMM-DEL-FAIL-CD", "X(1)"));

    static final Item UPDCUST = item("UPDCUST", "",
            item("COMM-EYE", "X(4)"), item("COMM-SCODE", "X(6)"), item("COMM-CUSTNO", "X(10)"),
            item("COMM-NAME", "X(60)"), item("COMM-ADDR", "X(160)"), item("COMM-DOB", "9(8)"),
            item("COMM-CREDIT-SCORE", "9(3)"), item("COMM-CS-REVIEW-DATE", "9(8)"),
            item("COMM-UPD-SUCCESS", "X(1)"), item("COMM-UPD-FAIL-CD", "X(1)"));

    static final Item INQACC = item("INQACC", "",
            item("INQACC-EYE", "X(4)"), item("INQACC-CUSTNO", "9(10)"), item("INQACC-SCODE", "9(6)"),
            item("INQACC-ACCNO", "9(8)"), item("INQACC-ACC-TYPE", "X(8)"), item("INQACC-INT-RATE", "9(4)V9(2)"),
            item("INQACC-OPENED", "9(8)"), item("INQACC-OVERDRAFT", "9(8)"), item("INQACC-LAST-STMT-DT", "9(8)"),
            item("INQACC-NEXT-STMT-DT", "9(8)"), item("INQACC-AVAIL-BAL", MONEY),
            item("INQACC-ACTUAL-BAL", MONEY), item("INQACC-SUCCESS", "X(1)"),
            item("INQACC-PCB1-POINTER", "POINTER"));

    static final Item CREACC = item("CREACC", "",
            item("COMM-EYECATCHER", "X(4)"), item("COMM-CUSTNO", "9(10)"),
            item("COMM-KEY", "", item("COMM-SORTCODE", "9(6)"), item("COMM-NUMBER", "9(8)")),
            item("COMM-ACC-TYPE", "X(8)"), item("COMM-INT-RT", "9(4)V9(2)"), item("COMM-OPENED", "9(8)"),
            item("COMM-OVERDR-LIM", "9(8)"), item("COMM-LAST-STMT-DT", "9(8)"), item("COMM-NEXT-STMT-DT", "9(8)"),
            item("COMM-AVAIL-BAL", MONEY), item("COMM-ACT-BAL", MONEY), item("COMM-SUCCESS", "X(1)"),
            item("COMM-FAIL-CODE", "X(1)"));

    static final Item UPDACC = item("UPDACC", "",
            item("COMM-EYE", "X(4)"), item("COMM-CUSTNO", "X(10)"), item("COMM-SCODE", "X(6)"),
            item("COMM-ACCNO", "9(8)"), item("COMM-ACC-TYPE", "X(8)"), item("COMM-INT-RATE", "9(4)V9(2)"),
            item("COMM-OPENED", "9(8)"), item("COMM-OVERDRAFT", "9(8)"), item("COMM-LAST-STMT-DT", "9(8)"),
            item("COMM-NEXT-STMT-DT", "9(8)"), item("COMM-AVAIL-BAL", MONEY), item("COMM-ACTUAL-BAL", MONEY),
            item("COMM-SUCCESS", "X(1)"));

    static final Item DELACC = item("DELACC", "",
            item("DELACC-EYE", "X(4)"), item("DELACC-CUSTNO", "X(10)"), item("DELACC-SCODE", "X(6)"),
            item("DELACC-ACCNO", "9(8)"), item("DELACC-ACC-TYPE", "X(8)"), item("DELACC-INT-RATE", "9(4)V9(2)"),
            item("DELACC-OPENED", "9(8)"), item("DELACC-OVERDRAFT", "9(8)"), item("DELACC-LAST-STMT-DT", "9(8)"),
            item("DELACC-NEXT-STMT-DT", "9(8)"), item("DELACC-AVAIL-BAL", MONEY),
            item("DELACC-ACTUAL-BAL", MONEY), item("DELACC-SUCCESS", "X(1)"), item("DELACC-FAIL-CD", "X(1)"),
            item("DELACC-DEL-SUCCESS", "X(1)"), item("DELACC-DEL-FAIL-CD", "X(1)"),
            item("DELACC-DEL-APPLID", "X(8)"), item("DELACC-DEL-PCB1", "POINTER"),
            item("DELACC-DEL-PCB2", "POINTER"), item("DELACC-DEL-PCB3", "POINTER"));

    static final Item INQACCCU = item("INQACCCU", "",
            item("NUMBER-OF-ACCOUNTS", "S9(8) COMP"), item("CUSTOMER-NUMBER", "9(10)"),
            item("COMM-SUCCESS", "X(1)"), item("COMM-FAIL-CODE", "X(1)"), item("CUSTOMER-FOUND", "X(1)"),
            item("COMM-PCB-POINTER", "POINTER"),
            item("ACCOUNT-DETAILS", "OCCURS 20 DEPENDING ON NUMBER-OF-ACCOUNTS",
                    item("COMM-EYE", "X(4)"), item("COMM-CUSTNO", "X(10)"), item("COMM-SCODE", "X(6)"),
                    item("COMM-ACCNO", "9(8)"), item("COMM-ACC-TYPE", "X(8)"),
                    item("COMM-INT-RATE", "9(4)V9(2)"), item("COMM-OPENED", "9(8)"),
                    item("COMM-OVERDRAFT", "9(8)"), item("COMM-LAST-STMT-DT", "9(8)"),
                    item("COMM-NEXT-STMT-DT", "9(8)"), item("COMM-AVAIL-BAL", MONEY),
                    item("COMM-ACTUAL-BAL", MONEY)));

    static final Item PAYDBCR = item("PAYDBCR", "",
            item("COMM-ACCNO", "X(8)"), item("COMM-AMT", MONEY), item("COMM-SORTC", "9(6)"),
            item("COMM-AV-BAL", MONEY), item("COMM-ACT-BAL", MONEY),
            item("COMM-ORIGIN", "", item("COMM-APPLID", "X(8)"), item("COMM-USERID", "X(8)"),
                    item("COMM-FACILITY-NAME", "X(8)"), item("COMM-NETWRK-ID", "X(8)"),
                    item("COMM-FACILTYPE", "S9(8) COMP"), item("FILLER", "X(4)")),
            item("COMM-SUCCESS", "X(1)"), item("COMM-FAIL-CODE", "X(1)"));

    static final Item XFRFUN = item("XFRFUN", "",
            item("COMM-FACCNO", "9(8)"), item("COMM-FSCODE", "9(6)"), item("COMM-TACCNO", "9(8)"),
            item("COMM-TSCODE", "9(6)"), item("COMM-AMT", MONEY), item("COMM-FAVBAL", MONEY),
            item("COMM-FACTBAL", MONEY), item("COMM-TAVBAL", MONEY), item("COMM-TACTBAL", MONEY),
            item("COMM-FAIL-CODE", "X(1)"), item("COMM-SUCCESS", "X(1)"));
}
