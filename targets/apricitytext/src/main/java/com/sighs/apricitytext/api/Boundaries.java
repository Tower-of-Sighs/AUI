package com.sighs.apricitytext.api;

import java.util.Objects;

/**
 * All offsets refer to the supplied string. Unicode line opportunities precede
 * CSS tailoring and must be intersected with graphemes for actual wrapping.
 * Mandatory breaks are caused by separators, not by the implicit end of text.
 */
public record Boundaries(Offsets graphemes, Offsets words, Offsets lineBreaks,
                         Offsets mandatoryBreaks, Offsets edits) {
    public Boundaries {
        Objects.requireNonNull(graphemes);
        Objects.requireNonNull(words);
        Objects.requireNonNull(lineBreaks);
        Objects.requireNonNull(mandatoryBreaks);
        Objects.requireNonNull(edits);
    }
}
