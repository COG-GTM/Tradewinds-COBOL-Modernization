package com.kestrelbank.core.support;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/**
 * Deterministic task clock: the fixed instant (legacy CBSA_FIXED_TIME / COB_CURRENT_DATE) plus
 * virtual time added by {@code EXEC CICS DELAY}. Times are UTC, as in the harness.
 */
public final class TaskClock {

    private final Instant start;
    private Duration elapsed = Duration.ZERO;

    public TaskClock(Instant start) {
        this.start = start;
    }

    public Instant now() {
        return start.plus(elapsed);
    }

    public LocalDateTime localNow() {
        return LocalDateTime.ofInstant(now(), ZoneOffset.UTC);
    }

    /** COBOL {@code FUNCTION CURRENT-DATE}: pinned to task start (COB_CURRENT_DATE), unaffected by DELAY. */
    public LocalDateTime currentDate() {
        return LocalDateTime.ofInstant(start.truncatedTo(ChronoUnit.SECONDS), ZoneOffset.UTC);
    }

    /** {@code ASKTIME}/{@code FORMATTIME} date: includes virtual DELAY time. */
    public LocalDate today() {
        return localNow().toLocalDate();
    }

    public LocalTime timeOfDay() {
        return localNow().toLocalTime();
    }

    /** {@code EXEC CICS DELAY FOR SECONDS(n)}: advances virtual time, never sleeps. */
    public void delay(Duration duration) {
        elapsed = elapsed.plus(duration);
    }
}
