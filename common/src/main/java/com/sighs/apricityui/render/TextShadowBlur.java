package com.sighs.apricityui.render;

import java.util.ArrayList;
import java.util.List;

/** Small normalized Gaussian tap kernel used for text-shadow's soft edge. */
final class TextShadowBlur {
    private static final double SAMPLE_SPACING = 0.75d;
    private static final List<Tap> TAPS = createTaps();

    private TextShadowBlur() {
    }

    static List<Tap> taps() {
        return TAPS;
    }

    /**
     * Each offset is composited separately using source-over. Convert the Gaussian weight to an alpha
     * that composes back to the requested shadow alpha when all samples overlap. Opaque CSS colors use
     * 254 instead of 255 so the outer taps still retain a visible, soft falloff.
     */
    static int colorForTap(int argb, double weight) {
        int alpha = (argb >>> 24) & 0xFF;
        if (alpha == 0) return argb & 0x00FFFFFF;
        if (alpha == 0xFF) alpha--;
        double opacity = alpha / 255d;
        int tapAlpha = (int) Math.round(255d * (1d - Math.pow(1d - opacity, weight)));
        return (argb & 0x00FFFFFF) | (tapAlpha << 24);
    }

    private static List<Tap> createTaps() {
        List<Tap> taps = new ArrayList<>(13);
        double totalWeight = 0;
        for (int x = -2; x <= 2; x++) {
            for (int y = -2; y <= 2; y++) {
                int distanceSquared = x * x + y * y;
                // A 13-tap disk ending at 1.5 blur radii (3 Gaussian sigmas for sigma=blur/2).
                if (distanceSquared > 4) continue;
                double weight = Math.exp(-1.125d * distanceSquared);
                taps.add(new Tap(x * SAMPLE_SPACING, y * SAMPLE_SPACING, weight));
                totalWeight += weight;
            }
        }
        for (int index = 0; index < taps.size(); index++) {
            Tap tap = taps.get(index);
            taps.set(index, new Tap(tap.xScale(), tap.yScale(), tap.weight() / totalWeight));
        }
        return List.copyOf(taps);
    }

    record Tap(double xScale, double yScale, double weight) {
    }
}
