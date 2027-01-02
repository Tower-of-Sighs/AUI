package com.sighs.apricitytext.internal;

import com.sighs.apricitytext.api.Boundaries;
import com.sighs.apricitytext.api.Offsets;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.SourceSlice;
import com.sighs.apricitytext.spi.BoundaryAnalyzer;

import java.util.BitSet;
import java.util.function.IntUnaryOperator;

final class ParagraphAnalysis {
    // Sanitize only after concatenation: a valid surrogate pair can straddle source slices.
    static String displayText(String text) {
        StringBuilder repaired = null;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (!Character.isSurrogate(ch)) continue;
            if (i + 1 < text.length() && Character.isSurrogatePair(ch, text.charAt(i + 1))) {
                i++;
            } else {
                if (repaired == null) repaired = new StringBuilder(text);
                repaired.setCharAt(i, '\uFFFD');
            }
        }
        return repaired == null ? text : repaired.toString();
    }

    static Boundaries analyze(Paragraph paragraph, String text, BoundaryAnalyzer analyzer, IntUnaryOperator toDisplay) {
        var style = paragraph.style();
        Boundaries raw = analyzer.analyze(text, style.language(), style.direction());
        BitSet graphemes = checked(raw.graphemes(), text, true);
        BitSet edits = checked(raw.edits(), text, true);
        BitSet words = checked(raw.words(), text, true);
        BitSet hard = checked(raw.mandatoryBreaks(), text, false);
        BitSet lines = checked(raw.lineBreaks(), text, false);
        for (SourceSlice s : paragraph.sources()) {
            if (s.kind() == SourceSlice.Kind.TEXT) continue;
            // Typed objects occupy exactly one unit even next to combining marks.
            int start = toDisplay.applyAsInt(s.range().start());
            int end = start + 1;
            graphemes.set(start, end + 1);
            edits.set(start, end + 1);
            words.set(start, end + 1);
            if (s.kind() == SourceSlice.Kind.HARD_BREAK) hard.set(end);
        }
        if (hard.get(0)) throw new IllegalArgumentException("A mandatory break must consume text");
        if (!subset(edits, graphemes) || !subset(hard, graphemes)) {
            throw new IllegalArgumentException("Editing or mandatory break splits a grapheme");
        }
        lines.or(hard);
        lines.and(graphemes);
        return new Boundaries(new Offsets(graphemes), new Offsets(words), new Offsets(lines),
                new Offsets(hard), new Offsets(edits));
    }

    private static boolean subset(BitSet set, BitSet allowed) {
        BitSet extra = (BitSet) set.clone();
        extra.andNot(allowed);
        return extra.isEmpty();
    }

    private static BitSet checked(Offsets offsets, String text, boolean endpoints) {
        BitSet bits = offsets.toBitSet();
        if (bits.length() > text.length() + 1 || endpoints && (!bits.get(0) || !bits.get(text.length()))) {
            throw new IllegalArgumentException("Invalid paragraph boundaries");
        }
        for (int i = bits.nextSetBit(1); i >= 0 && i < text.length(); i = bits.nextSetBit(i + 1)) {
            if (Character.isLowSurrogate(text.charAt(i))) throw new IllegalArgumentException("Split surrogate pair");
        }
        return bits;
    }
}
