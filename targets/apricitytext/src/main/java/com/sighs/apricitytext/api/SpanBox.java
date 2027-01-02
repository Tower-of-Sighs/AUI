package com.sighs.apricitytext.api;

/** One visible slice of a nested inline span. Fragment indices are local to the line. */
public record SpanBox(long sourceId, Range range, Rect bounds, Range fragments, boolean first, boolean last) {}
