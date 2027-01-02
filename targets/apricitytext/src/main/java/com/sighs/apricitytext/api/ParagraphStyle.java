package com.sighs.apricitytext.api;

import java.util.Locale;
import java.util.Objects;

public record ParagraphStyle(RunStyle defaultStyle, Locale language, Direction direction,
                             WrapStyle wrap, boolean hyphenBreak, boolean preserveEmptyLines,
                             TextAlign align, double indent) {
    public ParagraphStyle {
        Objects.requireNonNull(defaultStyle);
        Objects.requireNonNull(language);
        Objects.requireNonNull(direction);
        Objects.requireNonNull(wrap);
        Objects.requireNonNull(align);
        if (!Double.isFinite(indent)) throw new IllegalArgumentException("Invalid first-line indent");
    }

    public ParagraphStyle(RunStyle defaultStyle, Locale language, Direction direction, WrapStyle wrap,
                          boolean hyphenBreak, boolean preserveEmptyLines) {
        this(defaultStyle, language, direction, wrap, hyphenBreak, preserveEmptyLines, TextAlign.START, 0);
    }

    public ParagraphStyle withAlignment(TextAlign alignment, double firstLineIndent) {
        return new ParagraphStyle(defaultStyle, language, direction, wrap, hyphenBreak, preserveEmptyLines,
                alignment, firstLineIndent);
    }

    public ParagraphStyle(RunStyle defaultStyle, Locale language, Direction direction) {
        this(defaultStyle, language, direction, WrapStyle.NORMAL, true, false);
    }

    public ParagraphStyle(RunStyle defaultStyle, WrapStyle wrap) {
        this(defaultStyle, Locale.ROOT, Direction.LTR, wrap, true, false);
    }

    public ParagraphStyle withHyphenBreak(boolean enabled) {
        return new ParagraphStyle(defaultStyle, language, direction, wrap, enabled, preserveEmptyLines, align, indent);
    }

    /** Reserve a caret line for empty input and after a terminal hard break. */
    public ParagraphStyle withEmptyLines(boolean preserve) {
        return new ParagraphStyle(defaultStyle, language, direction, wrap, hyphenBreak, preserve, align, indent);
    }

    public ParagraphStyle(RunStyle defaultStyle) {
        this(defaultStyle, Locale.ROOT, Direction.LTR);
    }
}
