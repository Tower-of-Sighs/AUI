package com.sighs.apricitytext.spi;

import com.sighs.apricitytext.api.FontKey;
import com.sighs.apricitytext.api.FontMetrics;
import com.sighs.apricitytext.api.MeasuredRun;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.ToDoubleBiFunction;

/** Host-provided font measurement. Implementations must also handle an empty range for empty lines. */
@FunctionalInterface
public interface FontMeasurer {
    MeasuredRun measure(MeasureRequest request);

    /** Increment when font resources, fallback, scaling or shaping settings change. */
    default long revision() { return 0; }

    /** Return false for U+2026 to use three measured dots for overflow markers. */
    default boolean hasGlyph(FontKey font, int codePoint) { return true; }

    /**
     * Short-text convenience for a fixed font environment with only whole-string widths.
     * Measuring prefixes can cost quadratic time. Use a batched provider for long text.
     */
    static FontMeasurer fromWidths(Function<FontKey, FontMetrics> metrics, ToDoubleBiFunction<FontKey, String> width) {
        Objects.requireNonNull(metrics);
        Objects.requireNonNull(width);
        return request -> {
            int[] stops = request.stops().toArray();
            double[] positions = new double[stops.length];
            int start = request.range().start();
            for (int i = 1; i < stops.length; i++) {
                String prefix = request.text().substring(start, start + stops[i]);
                positions[i] = width.applyAsDouble(request.font(), prefix);
            }
            return new MeasuredRun(metrics.apply(request.font()), positions);
        };
    }
}
