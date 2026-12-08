package com.kestrelbank.core.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Random;
import org.junit.jupiter.api.Test;

class CicsRandomTest {

    @Test
    void RANDOM_with_argument_is_java_util_Random_of_seed_plus_argument() {
        CicsRandom random = new CicsRandom(42);

        assertThat(random.random(100)).isEqualTo(new Random(142).nextDouble());
    }

    @Test
    void RANDOM_without_argument_continues_the_sequence_of_the_last_seed() {
        CicsRandom random = new CicsRandom(42);
        Random expected = new Random(142);

        random.random(100);
        expected.nextDouble();

        assertThat(random.random()).isEqualTo(expected.nextDouble());
    }

    @Test
    void RANDOM_without_any_prior_seed_continues_from_the_task_start_seed_CBSA_RANDOM_SEED() {
        assertThat(new CicsRandom(42).random()).isEqualTo(new Random(42).nextDouble());
    }
}
