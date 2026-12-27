package io.github.kmmarin.treaddash.race;

/** Deterministic random numbers (SplitMix64): the same seed gives the same race on every JVM / Android. */
public final class Rng {
    private long x;

    public Rng(long seed) { x = seed; }

    public long next() {
        long z = (x += 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** uniform in [0, 1) */
    public double unit() { return (next() >>> 11) * 0x1.0p-53; }

    /** uniform in [a, b) */
    public double range(double a, double b) { return a + (b - a) * unit(); }

    public int below(int n) { return (int) Math.floor(unit() * n); }
}
