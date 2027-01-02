package com.sighs.apricitytext.api;

import java.util.Objects;

/** Geometry only. The host binds paint properties to source IDs separately. */
public record RunStyle(FontKey font, double letterSpacing, double lineHeight, VerticalAlign align) {
    public RunStyle {
        Objects.requireNonNull(font);
        Objects.requireNonNull(align);
        if (!Double.isFinite(letterSpacing) || !Double.isFinite(lineHeight) || lineHeight < 0) {
            throw new IllegalArgumentException("Invalid spacing or line height");
        }
    }

    public RunStyle(FontKey font, double letterSpacing, double lineHeight) {
        this(font, letterSpacing, lineHeight, VerticalAlign.BASELINE);
    }

    /** Zero lineHeight selects the measured natural height. */
    public RunStyle(FontKey font) {
        this(font, 0, 0);
    }
}
