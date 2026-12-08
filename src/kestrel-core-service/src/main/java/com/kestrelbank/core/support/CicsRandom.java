package com.kestrelbank.core.support;

import java.util.Random;

/**
 * COBOL {@code FUNCTION RANDOM} as implemented by the legacy harness:
 * {@code RANDOM(arg)} reseeds with {@code new java.util.Random(seedBase + arg)} and returns
 * {@code nextDouble()}; {@code RANDOM} without argument continues the current sequence
 * (the runtime seeds the generator with {@code seedBase} at task start).
 */
public final class CicsRandom {

    private final long seedBase;
    private Random generator;

    public CicsRandom(long seedBase) {
        this.seedBase = seedBase;
        this.generator = new Random(seedBase);
    }

    public double random(long arg) {
        generator = new Random(seedBase + arg);
        return generator.nextDouble();
    }

    public double random() {
        return generator.nextDouble();
    }
}
