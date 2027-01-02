package com.sighs.apricitytext.internal;

import com.sighs.apricitytext.api.Offsets;
import com.sighs.apricitytext.internal.UnicodeData.Gcb;
import com.sighs.apricitytext.internal.UnicodeData.InCb;
import com.sighs.apricitytext.internal.UnicodeData.Props;

import java.util.BitSet;

import static com.sighs.apricitytext.internal.UnicodeData.Gcb.*;

/** UAX #29 rev. 47. Remember prefixes instead of scanning back over long combining sequences. */
final class GraphemeBreaks {
    private int regionalCount;
    private boolean consonant;
    private boolean linked;
    private boolean pictograph;
    private boolean joinedPictograph;

    static Offsets analyze(Props[] props, int[] offsets) {
        GraphemeBreaks state = new GraphemeBreaks();
        BitSet stops = new BitSet();
        stops.set(0);
        for (int i = 0; i < props.length; i++) {
            if (i > 0 && state.breakBefore(props[i - 1].grapheme(), props[i])) stops.set(offsets[i]);
            state.advance(props[i]);
        }
        stops.set(offsets[props.length]);
        return new Offsets(stops);
    }

    private void advance(Props p) {
        Gcb g = p.grapheme();
        regionalCount = g == Regional_Indicator ? regionalCount + 1 : 0;
        joinedPictograph = g == ZWJ && pictograph;
        if (g != Extend) pictograph = p.pictographic();
        switch (p.indic()) {
            case Consonant -> {
                consonant = true;
                linked = false;
            }
            case Linker -> linked = consonant;
            case Extend -> { }
            case None -> consonant = linked = false;
        }
    }

    private boolean breakBefore(Gcb left, Props next) {
        Gcb right = next.grapheme();
        if (left == CR && right == LF) return false;
        if (left == Control || left == CR || left == LF || right == Control || right == CR || right == LF) return true;
        if (left == L && (right == L || right == V || right == LV || right == LVT)) return false;
        if ((left == LV || left == V) && (right == V || right == T)) return false;
        if ((left == LVT || left == T) && right == T) return false;
        if (right == Extend || right == ZWJ || right == SpacingMark || left == Prepend) return false;
        if (linked && next.indic() == InCb.Consonant) return false; // GB9c
        if (joinedPictograph && next.pictographic()) return false; // GB11
        return right != Regional_Indicator || regionalCount % 2 == 0;
    }
}
