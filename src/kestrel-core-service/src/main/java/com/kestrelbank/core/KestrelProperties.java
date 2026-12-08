package com.kestrelbank.core;

import java.time.Instant;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Default task environment, equivalent to the legacy harness variables CBSA_FIXED_TIME,
 * CBSA_RANDOM_SEED and CBSA_TASKN (which also pins COBOL FUNCTION CURRENT-DATE).
 */
@ConfigurationProperties("kestrel")
public record KestrelProperties(Instant fixedTime, long randomSeed, long taskNumber, Seed seed) {

    public record Seed(String location, boolean onStartup) {
    }
}
