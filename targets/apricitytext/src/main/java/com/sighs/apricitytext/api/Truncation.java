package com.sighs.apricitytext.api;

/** One hidden original interval. Partial clipping can have an empty hidden range. */
public record Truncation(int lineIndex, Range hidden, Caret anchor, Marker marker) {
    /** Synthetic paint with no source range. Null marker on a truncation means clipping only. */
    public record Marker(String text, RunStyle style, MeasuredRun measurement, Rect bounds, double baseline) {}
}
