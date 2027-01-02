package com.sighs.apricitytext.api;

/** Distances above and below the baseline, with the host's preferred line height. */
public record FontMetrics(double ascent, double descent, double naturalHeight, double xHeight) {
    public FontMetrics {
        if (!Double.isFinite(ascent) || !Double.isFinite(descent) || !Double.isFinite(naturalHeight)
                || !Double.isFinite(xHeight) || ascent < 0 || descent < 0 || naturalHeight < 0 || xHeight < 0) {
            throw new IllegalArgumentException("Invalid font metrics");
        }
    }

    /** Approximate x-height by half the font box if the host cannot provide it. */
    public FontMetrics(double ascent, double descent, double naturalHeight) {
        this(ascent, descent, naturalHeight, (ascent + descent) * 0.5);
    }

    public double baseline(double lineHeight) {
        return ascent + (lineHeight - ascent - descent) * 0.5;
    }
}
