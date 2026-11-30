package com.sighs.apricityui.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextShadowBlurTest {
    @Test
    void gaussianTapsAreNormalizedAndSymmetric() {
        var taps = TextShadowBlur.taps();
        assertEquals(13, taps.size());
        assertEquals(1d, taps.stream().mapToDouble(TextShadowBlur.Tap::weight).sum(), 0.000001d);
        assertTrue(taps.stream().anyMatch(tap -> tap.xScale() == 0d && tap.yScale() == 0d));
        for (TextShadowBlur.Tap tap : taps) {
            assertTrue(taps.stream().anyMatch(other -> other.xScale() == -tap.xScale()
                            && other.yScale() == -tap.yScale() && other.weight() == tap.weight()),
                    "each blur sample should have an equally weighted opposite sample");
        }
    }

    @Test
    void tapAlphasCompositeBackToTheRequestedShadowOpacity() {
        for (int color : new int[]{0x80FF0000, 0xFFFF0000}) {
            double remaining = 1d;
            for (TextShadowBlur.Tap tap : TextShadowBlur.taps()) {
                int tapColor = TextShadowBlur.colorForTap(color, tap.weight());
                remaining *= 1d - ((tapColor >>> 24) & 0xFF) / 255d;
            }
            int expectedAlpha = color >>> 24 == 0xFF ? 254 : color >>> 24;
            assertEquals(expectedAlpha, (int) Math.round((1d - remaining) * 255d), 1);
        }
    }
}
