package com.algorithmic.music.render;

/**
 * Seed derivation for the renderer's random streams.
 *
 * <p>Seeds that differ by a small amount (1, 2, 3 for {@code --variants}) or by a structured
 * amount must still give unrelated streams. Feeding them to a generator directly does not: a
 * {@link java.util.SplittableRandom} seeded with {@code s * 0x9E3779B97F4A7C15L} is the stream of
 * seed {@code s - 1} shifted by one draw, because that constant is the generator's own step, and
 * an xorshift generator seeded with a small number starts with many near-identical outputs. Every
 * seed therefore goes through the SplitMix64 finalizer first.
 */
public final class Seeds {

    private Seeds() {
    }

    /** SplitMix64 finalizer (Stafford's Mix13): a bijection on 64 bits with full avalanche. */
    public static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** Seed for the named stream {@code stream} of a track rendered with {@code seed}. */
    public static long derive(long seed, String stream) {
        return mix(mix(seed) + stream.hashCode());
    }
}
