package com.sighs.apricitytext.internal;

import com.sighs.apricitytext.api.Offsets;
import com.sighs.apricitytext.internal.UnicodeData.Category;
import com.sighs.apricitytext.internal.UnicodeData.Lb;
import com.sighs.apricitytext.internal.UnicodeData.Props;

import java.util.BitSet;

import static com.sighs.apricitytext.internal.UnicodeData.Lb.*;

/** UAX #14 rev. 55 in rule order. CSS wrapping policy is applied separately. */
final class LineBreaks {
    private final String text;
    private final Props[] props;
    private final int[] offsets;
    // Significant code points after LB9, retaining the original indices for UTF-16 output.
    private final int[] indices;
    private final Lb[] classes;
    private int count;
    private final BitSet breaks = new BitSet();
    private final BitSet forced = new BitSet();
    private int nonSpace = -1;
    private int regionalCount;
    private boolean numeric;
    private boolean afterNumber;

    LineBreaks(String text, Props[] props, int[] offsets) {
        this.text = text;
        this.props = props;
        this.offsets = offsets;
        indices = new int[props.length];
        classes = new Lb[props.length];
        for (int i = 0; i < props.length; i++) {
            Lb type = props[i].resolvedLine();
            if (type == CM || type == ZWJ) {
                Lb base = typeAt(count - 1);
                if (base != null && !hard(base) && base != SP && base != ZW) continue; // LB9
                type = AL; // LB10
            }
            indices[count] = i;
            classes[count++] = type;
        }

        for (int i = 1; i <= count; i++) {
            Lb a = classes[i - 1];
            Lb b = typeAt(i);
            if (a != SP) nonSpace = i - 1;
            regionalCount = a == RI ? regionalCount + 1 : 0;
            afterNumber = numeric && (a == CL || a == CP);
            numeric = a == NU || numeric && (a == SY || a == IS);
            int offset = i == count ? text.length() : offsets[indices[i]];
            if (a == CR && b == LF) continue;
            if (hard(a)) forced.set(offset);
            if (b == null || hard(a) || allowed(i, a, b)) breaks.set(offset);
        }
    }

    Offsets opportunities() { return new Offsets(breaks); }
    Offsets mandatory() { return new Offsets(forced); }

    private Lb typeAt(int i) { return i < 0 || i >= count ? null : classes[i]; }
    private Props at(int i) { return props[indices[i]]; }

    private boolean allowed(int i, Lb a, Lb b) {
        Lb before = typeAt(i - 2);
        Lb after = typeAt(i + 1);
        Lb base = typeAt(nonSpace);
        if (hard(b) || b == SP || b == ZW) return false; // LB6, LB7
        if (base == ZW) return true;
        if (props[indices[i] - 1].line() == ZWJ) return false; // LB8a, before LB9 removal
        if (a == WJ || b == WJ || a == GL) return false;
        if (b == GL && a != SP && a != BA && a != HY && a != HH) return false;
        if (b == CL || b == CP || b == EX || b == SY || base == OP) return false;

        // LB15a–LB17. The opening mark may be separated from this boundary by spaces.
        if (base == QU && at(nonSpace).category() == Category.Pi) {
            Lb prior = typeAt(nonSpace - 1);
            if (prior == null || hard(prior) || prior == OP || prior == QU || prior == GL
                    || prior == SP || prior == ZW) return false;
        }
        if (b == QU && at(i).category() == Category.Pf && (after == null || hard(after)
                || after == SP || after == GL || after == WJ || after == CL || after == QU
                || after == CP || after == EX || after == IS || after == SY || after == ZW)) return false;
        if (a == SP && b == IS && after == NU) return true;
        if (b == IS || (base == CL || base == CP) && b == NS || base == B2 && b == B2) return false;
        if (a == SP) return true; // LB18

        // LB19, LB19a. Quotes surrounded by East Asian characters have distinct rules.
        if (b == QU && (at(i).category() != Category.Pi || !eastAsian(i - 1) || !eastAsian(i + 1))) return false;
        if (a == QU && (at(i - 1).category() != Category.Pf || !eastAsian(i) || !eastAsian(i - 2))) return false;
        if (a == CB || b == CB) return true;
        if ((a == HY || a == HH) && letter(b) && (before == null || hard(before)
                || before == SP || before == ZW || before == CB || before == GL)) return false;
        if (b == BA || b == HH || b == HY || b == NS || a == BB) return false;
        if (before == HL && (a == HY || a == HH) && b != HL) return false;
        if (a == SY && b == HL || b == IN) return false;

        // LB23–LB25. Numeric prefixes, separators, closing punctuation and suffixes.
        if (letter(a) && b == NU || a == NU && letter(b)) return false;
        if (a == PR && ideographic(b) || ideographic(a) && b == PO) return false;
        if (affix(a) && letter(b) || letter(a) && affix(b)) return false;
        if ((numeric || afterNumber) && affix(b)) return false;
        if (affix(a) && b == OP && (after == NU || after == IS && typeAt(i + 2) == NU)) return false;
        if ((affix(a) || a == HY || a == IS || numeric) && b == NU) return false;

        // LB26–LB28a. Hangul, alphabetic words and Brahmic orthographic syllables.
        if (a == JL && (b == JL || b == JV || b == H2 || b == H3)) return false;
        if ((a == JV || a == H2) && (b == JV || b == JT)) return false;
        if ((a == JT || a == H3) && b == JT) return false;
        if (hangul(a) && b == PO || a == PR && hangul(b) || letter(a) && letter(b)) return false;
        if (a == AP && aksara(i)) return false;
        if (aksara(i - 1) && (b == VF || b == VI || aksara(i) && after == VF)) return false;
        if (a == VI && aksara(i - 2) && (b == AK || dottedCircle(i))) return false;

        if (a == IS && letter(b)) return false; // LB29
        if ((letter(a) || a == NU) && b == OP && !eastAsian(i)) return false;
        if (a == CP && !eastAsian(i - 1) && (letter(b) || b == NU)) return false;
        if (b == RI && regionalCount % 2 != 0) return false;
        if (b == EM && (a == EB || at(i - 1).pictographic() && at(i - 1).category() == Category.Cn)) return false;
        return true;
    }

    private boolean eastAsian(int i) {
        if (i < 0 || i >= count) return false;
        Lb original = at(i).resolvedLine();
        return original != CM && original != ZWJ && at(i).eastAsian();
    }

    private boolean dottedCircle(int i) {
        return i >= 0 && i < count && text.charAt(offsets[indices[i]]) == 0x25CC;
    }

    private boolean aksara(int i) {
        return typeAt(i) == AK || typeAt(i) == AS || dottedCircle(i);
    }

    private static boolean hard(Lb c) { return c == BK || c == CR || c == LF || c == NL; }
    private static boolean letter(Lb c) { return c == AL || c == HL; }
    private static boolean affix(Lb c) { return c == PR || c == PO; }
    private static boolean ideographic(Lb c) { return c == ID || c == EB || c == EM; }
    private static boolean hangul(Lb c) { return c == JL || c == JV || c == JT || c == H2 || c == H3; }
}
