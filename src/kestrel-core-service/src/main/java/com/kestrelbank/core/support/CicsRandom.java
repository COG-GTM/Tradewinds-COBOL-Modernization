package com.kestrelbank.core.support;

import java.util.Random;

/**
 * COBOL {@code FUNCTION RANDOM} as implemented by the legacy harness:
 * {@code RANDOM(arg)} reseeds with {@code new java.util.Random(seedBase + arg)} and returns
 * {@code nextDouble()}; {@code RANDOM} without argument continues the current sequence
 * (initial generator state 0 if never seeded, i.e. {@code new Random(0x5DEECE66DL)}).
 */
public final class CicsRandom {

    private static final long UNSEEDED = 0x5DEECE66DL;

    private final long seedBase;
    private Random generator = new Random(UNSEEDED);

    public CicsRandom(long seedBase) {
        this.seedBase = seedBase;
    }

    public double random(long arg) {
        generator = new Random(seedBase + arg);
        return generator.nextDouble();
    }

    public double random() {
        return generator.nextDouble();
    }
}
