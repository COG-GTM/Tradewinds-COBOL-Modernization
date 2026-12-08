package com.kestrelbank.core.cics;

import java.time.Instant;

/** Per-task determinism inputs: start time, RANDOM seed base and EIBTASKN. */
public record TaskEnvironment(Instant fixedTime, long randomSeed, long taskNumber) {
}
