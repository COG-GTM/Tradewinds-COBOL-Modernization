package com.kestrelbank.core.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Random;
import org.junit.jupiter.api.Test;

class CicsRandomTest {

    @Test
    void RANDOM_with_argument_is_java_util_Random_of_seed_plus_argument() {
        CicsRandom random = new CicsRandom(42);

        assertThat(random.random(100)).isEqualTo(nine(new Random(142).nextDouble()));
    }

    @Test
    void RANDOM_without_argument_continues_the_sequence_of_the_last_seed() {
        CicsRandom random = new CicsRandom(42);
        Random expected = new Random(142);

        random.random(100);
        expected.nextDouble();

        assertThat(random.random()).isEqualTo(nine(expected.nextDouble()));
    }

    @Test
    void RANDOM_without_any_prior_seed_continues_from_the_task_start_seed_CBSA_RANDOM_SEED() {
        assertThat(new CicsRandom(42).random()).isEqualTo(nine(new Random(42).nextDouble()));
    }

    @Test
    void RANDOM_value_is_truncated_not_rounded_to_nine_decimals_like_rnd_out() {
        double raw = new Random(142).nextDouble();
        assertThat(new CicsRandom(42).random(100))
                .isEqualByComparingTo(new BigDecimal(raw).setScale(9, RoundingMode.DOWN));
    }

    private static BigDecimal nine(double d) {
        return BigDecimal.valueOf((long) (d * 1_000_000_000d), 9);
    }
}
