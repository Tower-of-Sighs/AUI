package com.sighs.apricitytext.api;

import java.util.Objects;

/** Original UTF-16 position. Affinity selects the previous line end or the next line start. */
public record Caret(int offset, Affinity affinity) {
    public enum Affinity { UPSTREAM, DOWNSTREAM }

    public Caret {
        if (offset < 0) throw new IllegalArgumentException("Negative caret offset");
        Objects.requireNonNull(affinity);
    }

    public Caret(int offset) { this(offset, Affinity.DOWNSTREAM); }
}
