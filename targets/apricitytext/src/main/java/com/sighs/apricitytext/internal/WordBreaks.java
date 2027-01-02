package com.sighs.apricitytext.internal;

import com.sighs.apricitytext.api.Offsets;
import com.sighs.apricitytext.internal.UnicodeData.Props;
import com.sighs.apricitytext.internal.UnicodeData.Wb;

import java.util.BitSet;

import static com.sighs.apricitytext.internal.UnicodeData.Wb.*;

/** UAX #29 rev. 47, default word boundaries before any dictionary tailoring. */
final class WordBreaks {
    static Offsets analyze(Props[] props, int[] offsets) {
        BitSet stops = new BitSet();
        stops.set(0);
        Wb previous = Other;
        Wb left = Other;
        int regionalCount = 0;
        for (int i = 0; i < props.length; i++) {
            Wb rawLeft = i == 0 ? Other : props[i - 1].word();
            Wb right = props[i].word();
            // WB3 through WB3d use the original neighbors. WB4 then skips ignored
            // characters except at the start or directly after a newline.
            if (i == 0 || newline(rawLeft) || newline(right)) {
                if (rawLeft != CR || right != LF) stops.set(offsets[i]);
            } else if (ignored(right)) {
                continue;
            } else if (!(rawLeft == ZWJ && props[i].pictographic()) && !(rawLeft == WSegSpace && right == WSegSpace)) {
                int j = i + 1;
                while (j < props.length && ignored(props[j].word())) j++;
                Wb next = j < props.length ? props[j].word() : Other;
                if (breakBetween(previous, left, right, next, regionalCount)) stops.set(offsets[i]);
            }
            previous = left;
            left = right;
            regionalCount = right == Regional_Indicator ? regionalCount + 1 : 0;
        }
        stops.set(offsets[props.length]);
        return new Offsets(stops);
    }

    private static boolean breakBetween(Wb before, Wb a, Wb b, Wb after, int regionalCount) {
        if (letter(a) && letter(b)) return false;
        if (letter(a) && midLetter(b) && letter(after)) return false;
        if (letter(before) && midLetter(a) && letter(b)) return false;
        if (a == Hebrew_Letter && b == Single_Quote) return false;
        if (a == Hebrew_Letter && b == Double_Quote && after == Hebrew_Letter) return false;
        if (before == Hebrew_Letter && a == Double_Quote && b == Hebrew_Letter) return false;
        if (a == Numeric && (b == Numeric || letter(b)) || letter(a) && b == Numeric) return false;
        if (before == Numeric && midNumber(a) && b == Numeric) return false;
        if (a == Numeric && midNumber(b) && after == Numeric) return false;
        if (a == Katakana && b == Katakana) return false;
        if (b == ExtendNumLet && (extendable(a) || a == ExtendNumLet)) return false;
        if (a == ExtendNumLet && extendable(b)) return false;
        return b != Regional_Indicator || regionalCount % 2 == 0;
    }

    private static boolean newline(Wb c) { return c == Newline || c == CR || c == LF; }
    private static boolean ignored(Wb c) { return c == Extend || c == Format || c == ZWJ; }
    private static boolean letter(Wb c) { return c == ALetter || c == Hebrew_Letter; }
    private static boolean midLetter(Wb c) { return c == MidLetter || c == MidNumLet || c == Single_Quote; }
    private static boolean midNumber(Wb c) { return c == MidNum || c == MidNumLet || c == Single_Quote; }
    private static boolean extendable(Wb c) { return letter(c) || c == Numeric || c == Katakana; }
}
