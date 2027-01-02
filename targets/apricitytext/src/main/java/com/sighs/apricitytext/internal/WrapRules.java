package com.sighs.apricitytext.internal;

import com.sighs.apricitytext.api.WrapStyle;
import com.sighs.apricitytext.api.WrapStyle.OverflowWrap;
import com.sighs.apricitytext.api.WrapStyle.WhiteSpace;
import com.sighs.apricitytext.api.WrapStyle.WordBreak;
import com.sighs.apricitytext.internal.UnicodeData.Lb;

/** CSS tailoring at already validated grapheme boundaries. */
final class WrapRules {
    enum Break { NONE, REGULAR, EMERGENCY, ANYWHERE, NUMERIC_HYPHEN }

    private final Projection projection;
    private final boolean hyphenBreak;

    WrapRules(Projection projection, boolean hyphenBreak) {
        this.projection = projection;
        this.hyphenBreak = hyphenBreak;
    }

    Break between(int previous, int offset) {
        String text = projection.text;
        int a = text.codePointAt(previous);
        int b = text.codePointAt(offset);
        if (space(a)) {
            if (!projection.wrapsAfterSpace(offset)) return Break.NONE;
            if (projection.at(previous).whiteSpace() == WhiteSpace.BREAK_SPACES) return Break.REGULAR;
            if (space(b)) return Break.NONE;
            return Break.REGULAR;
        }
        WrapStyle style = projection.between(offset);
        if (!style.whiteSpace().wraps() || b == 0x200B || b == 0x2060 || b == 0xFEFF) return Break.NONE;
        if (space(b)) {
            return projection.at(offset).whiteSpace() == WhiteSpace.BREAK_SPACES ? emergency(style) : Break.NONE;
        }
        boolean regular = projection.display.lineBreaks().contains(offset);
        if ((a == '-' || a == 0x2010) && (word(b) || b == '-')) {
            // Turning off AUI's preferred hyphen break leaves other independent rules in force.
            if (style.wordBreak() == WordBreak.BREAK_ALL || cjk(b)) return Break.REGULAR;
            if (!hyphenBreak) return emergency(style);
            if (a == '-' && b >= '0' && b <= '9') {
                // A minus at the beginning of a line binds to its number. A date separator may break.
                if (previous == 0 || !word(text.codePointBefore(previous))) return emergency(style);
                if (style.overflowWrap() != OverflowWrap.NORMAL) return Break.NUMERIC_HYPHEN;
            }
            return Break.REGULAR;
        } else if ((a == '/' || a == '!') && word(b) && !cjk(b) && style.wordBreak() != WordBreak.BREAK_ALL) {
            regular = false;
        }
        if (style.wordBreak() == WordBreak.KEEP_ALL && word(a) && word(b) && (cjk(a) || cjk(b))) {
            regular = false;
        } else if (style.wordBreak() == WordBreak.BREAK_ALL) {
            var left = UnicodeData.INSTANCE.get(a).resolvedLine();
            var right = UnicodeData.INSTANCE.get(b).resolvedLine();
            if (word(a) && (word(b) || b == '-' && !cjk(a) || right == Lb.OP || right == Lb.PR)
                    || word(b) && (left == Lb.IS || left == Lb.SY || left == Lb.CP || left == Lb.PO || a == '+')) {
                regular = true;
            }
        }
        return regular ? Break.REGULAR : emergency(style);
    }

    private static Break emergency(WrapStyle style) {
        if (style.overflowWrap() == OverflowWrap.ANYWHERE) return Break.ANYWHERE;
        return style.overflowWrap() == OverflowWrap.BREAK_WORD ? Break.EMERGENCY : Break.NONE;
    }

    static boolean space(int cp) { return cp == ' ' || cp == '\t'; }

    private static boolean word(int cp) {
        Lb lb = UnicodeData.INSTANCE.get(cp).resolvedLine();
        return switch (lb) {
            case AL, HL, NU, ID, JL, JV, JT, H2, H3, AK, AS -> true;
            default -> false;
        };
    }

    private static boolean cjk(int cp) {
        var props = UnicodeData.INSTANCE.get(cp);
        return switch (props.resolvedLine()) {
            case JL, JV, JT, H2, H3 -> true;
            case ID, NS, AL, NU -> props.eastAsian() && !props.pictographic();
            default -> false;
        };
    }
}
