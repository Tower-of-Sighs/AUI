package com.sighs.apricityui.neoforge;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NativeFontAlphaTest {
    @Test
    void platformLimitMatchesTheFirstAlphaVanillaPreserves() throws ReflectiveOperationException {
        var adjustColor = Class.forName("net.minecraft.client.gui.Font").getDeclaredMethod("adjustColor", int.class);
        adjustColor.setAccessible(true);
        int minimumAlpha = ClientService.INSTANCE.minimumDefaultFontAlpha();
        for (int alpha = 0; alpha <= 255; alpha++) {
            int argb = (alpha << 24) | 0x00123456;
            int expected = alpha < minimumAlpha ? argb | 0xFF000000 : argb;
            assertEquals(expected, adjustColor.invoke(null, argb), "alpha " + alpha);
        }
    }
}
