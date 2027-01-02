package com.sighs.apricitytext.api;

import java.util.Objects;

/** A source may contribute disjoint slices. Offsets are never inferred from the displayed string. */
public record SourceSlice(long sourceId, int localStart, Range range, Kind kind, RunStyle style, InlineBox box) {
    public enum Kind { TEXT, HARD_BREAK, OBJECT }

    public SourceSlice {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(style);
        if (localStart < 0 || localStart > Integer.MAX_VALUE - range.length()
                || kind != Kind.TEXT && range.length() != 1 || (kind == Kind.OBJECT) != (box != null)) {
            throw new IllegalArgumentException("Invalid source or object range");
        }
    }

    public Range localRange() {
        return new Range(localStart, localStart + range.length());
    }
}
