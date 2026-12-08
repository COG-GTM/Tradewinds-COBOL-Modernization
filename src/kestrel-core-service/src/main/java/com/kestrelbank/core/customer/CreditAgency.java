package com.kestrelbank.core.customer;

import com.kestrelbank.core.cics.Commarea;
import com.kestrelbank.core.cics.TaskContext;
import com.kestrelbank.core.support.CicsRandom;
import java.math.BigDecimal;
import java.time.Duration;

/**
 * CRDTAGY1-CRDTAGY5: the five credit agencies CRECUST starts as asynchronous child tasks (transactions
 * OCR1-OCR5). Each runs as its own CICS task (task number = parent EIBTASKN + child number), waits a
 * random 1-2 seconds, then puts a random credit score 1-998 into its container (CIPA-CIPE).
 */
final class CreditAgency {

    static final String[] CONTAINERS = {"CIPA", "CIPB", "CIPC", "CIPD", "CIPE"};

    private CreditAgency() {
    }

    /**
     * Runs agency {@code agency} (1-5) against its container and returns how long the child task took.
     * The container is the copy of DFHCOMMAREA CRECUST PUT on channel CIPCREDCHANN; the agency sets its
     * COMM-CREDIT-SCORE.
     */
    static Duration run(int agency, Commarea container, TaskContext parent) {
        parent.event("LINK", "CRDTAGY" + agency, "0");
        CicsRandom random = new CicsRandom(parent.environment().randomSeed());
        // COMPUTE WS-DELAY-AMT = ((3 - 1) * FUNCTION RANDOM(WS-SEED)) + 1, WS-SEED = EIBTASKN.
        long delay = random.random(parent.taskNumber() + agency).multiply(BigDecimal.TWO).longValue() + 1;
        // COMPUTE WS-NEW-CREDSCORE = ((999 - 1) * FUNCTION RANDOM) + 1.
        container.set(random.random().multiply(BigDecimal.valueOf(998)).intValue() + 1, "COMM-CREDIT-SCORE");
        return Duration.ofSeconds(delay);
    }
}
