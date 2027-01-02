package com.sighs.apricitytext.api;

import java.util.Objects;

/** The family is a host-defined identifier, including any fallback choice. */
public record FontKey(String family, double size, int weight, boolean oblique, double strokeWidth) {
    public FontKey {
        Objects.requireNonNull(family);
        if (!Double.isFinite(size) || size <= 0 || weight < 1 || weight > 1000
                || !Double.isFinite(strokeWidth) || strokeWidth < 0) {
            throw new IllegalArgumentException("Invalid font size or weight");
        }
    }

    public FontKey(String family, double size, int weight, boolean oblique) {
        this(family, size, weight, oblique, 0);
    }

    public FontKey(String family, double size) {
        this(family, size, 400, false);
    }
}
