package com.sighs.apricitytext.api;

import java.util.BitSet;
import java.util.Objects;

/** Immutable set of UTF-16 offsets. Traversal returns -1 when no such boundary exists. */
public final class Offsets {
    private final BitSet bits;

    public Offsets(BitSet bits) {
        this.bits = (BitSet) Objects.requireNonNull(bits).clone();
    }

    public static Offsets of(int... offsets) {
        BitSet bits = new BitSet();
        for (int offset : offsets) bits.set(offset);
        return new Offsets(bits);
    }

    public boolean contains(int offset) {
        return offset >= 0 && bits.get(offset);
    }

    /** Whether every UTF-16 position, including both endpoints, is a legal stop. */
    public boolean containsAll(Range range) {
        return bits.nextClearBit(range.start()) > range.end();
    }

    public int previous(int offset) {
        return offset <= 0 ? -1 : bits.previousSetBit(offset - 1);
    }

    public int next(int offset) {
        return offset == Integer.MAX_VALUE ? -1 : bits.nextSetBit(Math.max(0, offset + 1));
    }

    public int size() {
        return bits.cardinality();
    }

    /** Retain both endpoints and rebase the result to zero. */
    public Offsets slice(Range range) {
        return new Offsets(bits.get(range.start(), range.end() + 1));
    }

    public int[] toArray() {
        return bits.stream().toArray();
    }

    public BitSet toBitSet() {
        return (BitSet) bits.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Offsets offsets && bits.equals(offsets.bits);
    }

    @Override
    public int hashCode() {
        return bits.hashCode();
    }

    @Override
    public String toString() {
        return bits.toString();
    }
}
