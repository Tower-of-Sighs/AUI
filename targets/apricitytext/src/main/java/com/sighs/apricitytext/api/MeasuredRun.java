package com.sighs.apricitytext.api;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** Host result in logical pixels. Interior stops need not have equal or distinct advances. */
public final class MeasuredRun {
    /** Text range relative to the request, with the actual fallback font and local glyph origin. */
    public record Glyph(FontKey font, int id, Range cluster, double x, double y) {
        public Glyph {
            Objects.requireNonNull(font);
            Objects.requireNonNull(cluster);
            if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("Invalid glyph offset");
        }
    }

    private final FontMetrics metrics;
    private final double[] positions;
    private final boolean sliceSafe;
    private final List<Glyph> glyphs;

    /** Use sliceSafe only if cutting the run at any requested stop preserves all advances. */
    public MeasuredRun(FontMetrics metrics, double[] positions, boolean sliceSafe, List<Glyph> glyphs) {
        this.metrics = Objects.requireNonNull(metrics);
        this.positions = positions.clone();
        this.sliceSafe = sliceSafe;
        this.glyphs = List.copyOf(glyphs);
        if (positions.length == 0 || positions[0] != 0 || width() < 0) {
            throw new IllegalArgumentException("Missing initial zero or negative width");
        }
        for (double position : this.positions) {
            if (!Double.isFinite(position)) throw new IllegalArgumentException("Non-finite advance");
        }
    }

    public MeasuredRun(FontMetrics metrics, double... positions) {
        this(metrics, positions, false, List.of());
    }

    public FontMetrics metrics() { return metrics; }
    public double width() { return positions[positions.length - 1]; }
    public int stopCount() { return positions.length; }
    public double position(int index) { return positions[index]; }
    public boolean sliceSafe() { return sliceSafe; }
    public List<Glyph> glyphs() { return glyphs; }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof MeasuredRun run && sliceSafe == run.sliceSafe
                && metrics.equals(run.metrics) && glyphs.equals(run.glyphs) && Arrays.equals(positions, run.positions);
    }

    @Override
    public int hashCode() {
        return Objects.hash(metrics, sliceSafe, glyphs, Arrays.hashCode(positions));
    }
}
