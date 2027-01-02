package com.sighs.apricitytext.api;

/** A nearest-caret hit in empty space or on a marker has no source. */
public record Hit(Caret caret, int lineIndex, Fragment fragment, SpanBox box) {
    public Long sourceId() {
        if (fragment != null) return fragment.sourceId();
        if (box != null) return box.sourceId();
        return null;
    }
}
