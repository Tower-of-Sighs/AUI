package com.sighs.apricitytext.api;

/** Host-computed padding and border. Vertical decorations only enlarge the paint rectangle. */
public record InlineEdges(double start, double end, double top, double bottom) {
    public static final InlineEdges NONE = new InlineEdges(0, 0);

    public InlineEdges {
        if (!Double.isFinite(start + end + top + bottom) || start < 0 || end < 0 || top < 0 || bottom < 0) {
            throw new IllegalArgumentException("Invalid inline edges");
        }
    }

    public InlineEdges(double start, double end) {
        this(start, end, 0, 0);
    }
}
