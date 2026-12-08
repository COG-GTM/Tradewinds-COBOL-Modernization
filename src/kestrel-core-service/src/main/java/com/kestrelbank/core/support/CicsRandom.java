package com.kestrelbank.core.support;

import java.math.BigDecimal;
import java.util.Random;

/**
 * COBOL {@code FUNCTION RANDOM} as implemented by the legacy harness:
 * {@code RANDOM(arg)} reseeds with {@code new java.util.Random(seedBase + arg)} and returns
 * {@code nextDouble()}; {@code RANDOM} without argument continues the current sequence
 * (the runtime seeds the generator with {@code seedBase} at task start). Like the runtime's
 * {@code rnd_out}, each draw is truncated to the 9 decimals the COBOL receiving field gets.
 */
public final class CicsRandom {

    private final long seedBase;
    private Random generator;

    public CicsRandom(long seedBase) {
        this.seedBase = seedBase;
        this.generator = new Random(seedBase);
    }

    public BigDecimal random(long arg) {
        generator = new Random(seedBase + arg);
        return random();
    }

    public BigDecimal random() {
        return BigDecimal.valueOf((long) (generator.nextDouble() * 1_000_000_000d), 9);
    }
}
