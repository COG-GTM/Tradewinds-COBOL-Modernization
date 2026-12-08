package com.kestrelbank.core.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class TaskClockTest {

    @Test
    void CURRENT_DATE_is_pinned_to_the_fixed_harness_time_in_UTC() {
        TaskClock clock = new TaskClock(Instant.parse("2026-01-15T10:30:00Z"));

        assertThat(clock.today()).isEqualTo(LocalDate.of(2026, 1, 15));
        assertThat(clock.timeOfDay()).isEqualTo(LocalTime.of(10, 30));
    }

    @Test
    void DELAY_advances_virtual_time_without_sleeping() {
        TaskClock clock = new TaskClock(Instant.parse("2026-01-15T10:30:00Z"));

        clock.delay(Duration.ofSeconds(3));

        assertThat(clock.now()).isEqualTo(Instant.parse("2026-01-15T10:30:03Z"));
    }

    @Test
    void CURRENT_DATE_stays_at_task_start_when_DELAY_crosses_midnight_while_ASKTIME_moves_on() {
        TaskClock clock = new TaskClock(Instant.parse("2026-01-15T23:59:58.250Z"));

        clock.delay(Duration.ofSeconds(3));

        assertThat(clock.currentDate()).isEqualTo(LocalDateTime.of(2026, 1, 15, 23, 59, 58));
        assertThat(clock.today()).isEqualTo(LocalDate.of(2026, 1, 16));
    }
}
