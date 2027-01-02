package com.sighs.apricitytext.api;

import java.util.Objects;

/** Atomic host content. Baseline is measured down from the top edge. */
public record InlineBox(double width, double height, double baseline, VerticalAlign align) {
    public InlineBox {
        Objects.requireNonNull(align);
        if (!Double.isFinite(width) || !Double.isFinite(height) || !Double.isFinite(baseline)
                || width < 0 || height < 0) throw new IllegalArgumentException("Invalid inline box");
    }

    public InlineBox(double width, double height, double baseline) {
        this(width, height, baseline, VerticalAlign.BASELINE);
    }

    /** Replaced content without an intrinsic baseline sits on its bottom edge. */
    public InlineBox(double width, double height) {
        this(width, height, height);
    }
}
