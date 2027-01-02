package com.sighs.apricitytext.api;

import java.util.Objects;

/** Computed values. The host resolves CSS inheritance and aliases such as word-wrap. */
public record WrapStyle(WhiteSpace whiteSpace, WordBreak wordBreak, OverflowWrap overflowWrap) {
    public static final WrapStyle NORMAL = new WrapStyle(WhiteSpace.NORMAL);

    public enum WhiteSpace {
        NORMAL(true, false, true), NOWRAP(true, false, false), PRE(false, true, false),
        PRE_WRAP(false, true, true), PRE_LINE(true, true, true), BREAK_SPACES(false, true, true);

        private final boolean collapse;
        private final boolean preserveBreaks;
        private final boolean wrap;

        WhiteSpace(boolean collapse, boolean preserveBreaks, boolean wrap) {
            this.collapse = collapse;
            this.preserveBreaks = preserveBreaks;
            this.wrap = wrap;
        }

        public boolean collapses() { return collapse; }
        public boolean preservesBreaks() { return preserveBreaks; }
        public boolean wraps() { return wrap; }
    }

    public enum WordBreak { NORMAL, BREAK_ALL, KEEP_ALL, BREAK_WORD }
    public enum OverflowWrap { NORMAL, BREAK_WORD, ANYWHERE }

    public WrapStyle {
        Objects.requireNonNull(whiteSpace);
        Objects.requireNonNull(wordBreak);
        Objects.requireNonNull(overflowWrap);
        if (wordBreak == WordBreak.BREAK_WORD) {
            wordBreak = WordBreak.NORMAL;
            overflowWrap = OverflowWrap.ANYWHERE;
        }
    }

    public WrapStyle(WhiteSpace whiteSpace) {
        this(whiteSpace, WordBreak.NORMAL, OverflowWrap.NORMAL);
    }
}
