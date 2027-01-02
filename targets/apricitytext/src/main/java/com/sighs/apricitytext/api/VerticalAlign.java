package com.sighs.apricitytext.api;

import java.util.Objects;

/** Baseline offsets are in logical pixels, positive upwards. */
public record VerticalAlign(Mode mode, double offset) {
    public enum Mode { BASELINE, MIDDLE, TOP, BOTTOM }

    public static final VerticalAlign BASELINE = new VerticalAlign(Mode.BASELINE, 0);
    public static final VerticalAlign MIDDLE = new VerticalAlign(Mode.MIDDLE, 0);
    public static final VerticalAlign TOP = new VerticalAlign(Mode.TOP, 0);
    public static final VerticalAlign BOTTOM = new VerticalAlign(Mode.BOTTOM, 0);

    public VerticalAlign {
        Objects.requireNonNull(mode);
        if (!Double.isFinite(offset) || mode != Mode.BASELINE && offset != 0) {
            throw new IllegalArgumentException("Invalid baseline shift");
        }
    }

    public static VerticalAlign raise(double pixels) {
        return new VerticalAlign(Mode.BASELINE, pixels);
    }
}
