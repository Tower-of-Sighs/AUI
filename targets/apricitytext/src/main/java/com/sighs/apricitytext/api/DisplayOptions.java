package com.sighs.apricitytext.api;

import java.util.Objects;

/** Visibility after layout. Zero maxLines means unlimited. Wrapping is set by the paragraph. */
public record DisplayOptions(int maxLines, Overflow overflow) {
    public enum Overflow { VISIBLE, CLIP, ELLIPSIS }

    public static final DisplayOptions ALL = new DisplayOptions(0, Overflow.VISIBLE);

    public DisplayOptions {
        if (maxLines < 0) throw new IllegalArgumentException("Negative line limit");
        Objects.requireNonNull(overflow);
    }

    public static DisplayOptions ellipsis(int maxLines) {
        return new DisplayOptions(maxLines, Overflow.ELLIPSIS);
    }

    public static DisplayOptions clip(int maxLines) {
        return new DisplayOptions(maxLines, Overflow.CLIP);
    }
}
