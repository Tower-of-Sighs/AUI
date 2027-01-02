package com.sighs.apricitytext.api;

import java.util.Objects;

/** Keep the anchor and direction across reflow. Only the focus moves during drag or Shift. */
public record Selection(Caret anchor, Caret focus) {
    public Selection {
        Objects.requireNonNull(anchor);
        Objects.requireNonNull(focus);
    }

    public Selection extend(Caret to) { return new Selection(anchor, to); }

    public Range range() {
        return new Range(Math.min(anchor.offset(), focus.offset()), Math.max(anchor.offset(), focus.offset()));
    }
}
