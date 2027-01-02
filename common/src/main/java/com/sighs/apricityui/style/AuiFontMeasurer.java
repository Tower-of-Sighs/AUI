package com.sighs.apricityui.style;

import com.sighs.apricitytext.api.FontKey;
import com.sighs.apricitytext.api.FontMetrics;
import com.sighs.apricitytext.api.MeasuredRun;
import com.sighs.apricitytext.spi.FontMeasurer;
import com.sighs.apricitytext.spi.MeasureRequest;
import com.sighs.apricityui.resource.Font;

import java.util.Arrays;
import java.util.List;

/** The only bridge from AT to the client and resource-pack font metrics. */
final class AuiFontMeasurer implements FontMeasurer {
    // Reuse only individual BMP advances. A full-run measurement below still checks shaping.
    private final char[] characters = new char[256];
    private final double[] widths = new double[256];
    private FontKey lastFont;
    private long lastRevision;

    @Override
    public long revision() { return Font.getMetricsRevision(); }

    @Override
    public boolean hasGlyph(FontKey key, int codePoint) {
        if ("unset".equals(key.family())) return false;
        var font = Font.resolveBaseFont(key.family());
        return font != null && font.canDisplay(codePoint);
    }

    static FontMetrics metrics(Text face) {
        double ascent = Text.renderedAscent(face);
        return new FontMetrics(ascent, Math.max(0, face.fontSize - ascent), face.lineHeight);
    }

    @Override
    public MeasuredRun measure(MeasureRequest request) {
        FontKey key = request.font();
        Text face = new Text();
        face.fontFamily = key.family();
        face.fontSize = key.size();
        face.fontWeight = key.weight();
        face.oblique = key.oblique();
        face.lineHeight = Text.calculateLineHeight(face, "normal");
        var metrics = metrics(face);
        var stops = request.stops();
        double[] x = new double[stops.size()];
        String content = request.content();
        int last = x.length - 1;
        long current = revision();
        if (lastRevision != current || !key.equals(lastFont)) {
            Arrays.fill(characters, (char) 0);
            lastFont = key;
            lastRevision = current;
        }
        int from = 0;
        for (int i = 1; i <= last; i++) {
            int to = stops.next(from);
            char ch = content.charAt(from);
            int slot = ch & 255;
            boolean single = to == from + 1 && ch != 0;
            if (single && characters[slot] == ch) {
                x[i] = x[i - 1] + widths[slot];
            } else {
                double advance = Text.fontWidth(face, content.substring(from, to));
                x[i] = x[i - 1] + advance;
                if (single) {
                    characters[slot] = ch;
                    widths[slot] = advance;
                }
            }
            from = to;
        }
        double width = last > 1 ? Text.fontWidth(face, content) : x[last];
        boolean additive = Math.abs(width - x[last]) < 1e-6;
        if (!additive) {
            // A ligature, fallback or contextual form changed advances. Preserve real prefix positions.
            int end = 0;
            for (int i = 1; i < last; i++) {
                end = stops.next(end);
                x[i] = Text.fontWidth(face, content.substring(0, end));
            }
        }
        if (last > 0) {
            for (int i = 1; i < last; i++) x[i] += key.strokeWidth();
            x[last] = width + 2 * key.strokeWidth();
        }
        return new MeasuredRun(metrics, x, additive && key.strokeWidth() == 0, List.of());
    }
}
