package com.sighs.apricitytext.api;

import com.sighs.apricitytext.spi.LineAreaProvider;

import java.util.Objects;

/** Intrinsic queries have no numeric sentinel. A fixed width of zero is a real constraint. */
public sealed interface Constraints {
    enum Intrinsic implements Constraints { MIN_CONTENT, MAX_CONTENT }

    record Width(double pixels) implements Constraints {
        public Width {
            if (!Double.isFinite(pixels) || pixels < 0) throw new IllegalArgumentException("Invalid width");
        }
    }

    record Areas(LineAreaProvider provider) implements Constraints {
        public Areas { Objects.requireNonNull(provider); }
    }

    static Areas areas(LineAreaProvider provider) { return new Areas(provider); }
    static Width width(double pixels) { return new Width(pixels); }
    static Intrinsic minContent() { return Intrinsic.MIN_CONTENT; }
    static Intrinsic maxContent() { return Intrinsic.MAX_CONTENT; }
}
