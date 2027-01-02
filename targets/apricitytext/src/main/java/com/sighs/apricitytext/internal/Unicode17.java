package com.sighs.apricitytext.internal;

import com.sighs.apricitytext.api.Boundaries;
import com.sighs.apricitytext.api.Direction;
import com.sighs.apricitytext.api.Offsets;
import com.sighs.apricitytext.internal.UnicodeData.Props;
import com.sighs.apricitytext.spi.BoundaryAnalyzer;

import java.util.Locale;
import java.util.Objects;

/** Default, untailored Unicode 17.0.0 segmentation. All mutable state belongs to one analysis. */
public enum Unicode17 implements BoundaryAnalyzer {
    INSTANCE;

    @Override
    public String unicodeVersion() {
        return UnicodeData.VERSION;
    }

    @Override
    public Boundaries analyze(String text, Locale language, Direction direction) {
        Objects.requireNonNull(language);
        Objects.requireNonNull(direction);
        int length = text.codePointCount(0, text.length());
        Props[] properties = new Props[length];
        int[] offsets = new int[length + 1];
        for (int i = 0; i < length; i++) {
            int cp = text.codePointAt(offsets[i]);
            properties[i] = UnicodeData.INSTANCE.get(cp);
            offsets[i + 1] = offsets[i] + Character.charCount(cp);
        }
        Offsets graphemes = GraphemeBreaks.analyze(properties, offsets);
        Offsets words = WordBreaks.analyze(properties, offsets);
        LineBreaks lines = new LineBreaks(text, properties, offsets);
        return new Boundaries(graphemes, words, lines.opportunities(), lines.mandatory(), graphemes);
    }
}
