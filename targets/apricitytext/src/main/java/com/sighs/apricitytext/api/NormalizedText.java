package com.sighs.apricitytext.api;

import com.sighs.apricitytext.internal.MeasurementPlan;

import java.util.List;

/** Unwrapped DOM text after white-space processing. Offsets are in the original UTF-16 string. */
public record NormalizedText(String text, List<Range> sources, List<Range> skipped) {
    public NormalizedText {
        sources = List.copyOf(sources);
        skipped = List.copyOf(skipped);
    }

    /** Same whitespace rules, without materializing per-character source ranges. */
    public static String content(String text, WrapStyle.WhiteSpace mode) {
        return MeasurementPlan.normalizeContent(text, mode);
    }

    public static NormalizedText of(String text, WrapStyle.WhiteSpace mode) {
        return MeasurementPlan.normalize(text, mode);
    }
}
