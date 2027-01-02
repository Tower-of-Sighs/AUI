package com.sighs.apricitytext.spi;

import com.sighs.apricitytext.api.Boundaries;
import com.sighs.apricitytext.api.Direction;
import com.sighs.apricitytext.internal.Unicode17;

import java.util.Locale;

/** Analyzes continuous text independently of font or paint runs. */
public interface BoundaryAnalyzer {
    String unicodeVersion();

    Boundaries analyze(String text, Locale language, Direction direction);

    default Boundaries analyze(String text) {
        return analyze(text, Locale.ROOT, Direction.LTR);
    }

    static BoundaryAnalyzer unicode17() {
        return Unicode17.INSTANCE;
    }
}
