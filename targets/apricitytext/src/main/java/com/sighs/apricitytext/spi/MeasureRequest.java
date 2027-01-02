package com.sighs.apricitytext.spi;

import com.sighs.apricitytext.api.Direction;
import com.sighs.apricitytext.api.FontKey;
import com.sighs.apricitytext.api.Offsets;
import com.sighs.apricitytext.api.Range;

import java.util.Locale;

/**
 * Range uses absolute UTF-16 offsets in the normalized display text. Stops are relative
 * to the range, including 0 and its length. Return one logical advance per stop
 * before letter spacing. Tabs use a separate single-space request to determine the tab interval.
 */
public record MeasureRequest(String text, Range range, FontKey font, Locale language,
                             Direction direction, Offsets stops) {
    public String content() {
        return text.substring(range.start(), range.end());
    }
}
