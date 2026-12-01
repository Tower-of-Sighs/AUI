package com.sighs.apricityui.resource;

import java.awt.Graphics2D;
import java.util.Locale;

/** SVG 2 viewBox-to-viewport mapping shared by inline SVG and SVG image decoding. */
public final class SvgViewport {
    private SvgViewport() {
    }

    /** Parses a viewBox, falling back to the viewport-sized user coordinate system when invalid or absent. */
    public static double[] parseViewBox(String raw, double fallbackWidth, double fallbackHeight) {
        if (raw == null || raw.isBlank()) return new double[]{0, 0, fallbackWidth, fallbackHeight};
        String[] values = raw.trim().split("[,\\s]+");
        if (values.length != 4) return new double[]{0, 0, fallbackWidth, fallbackHeight};
        try {
            double x = Double.parseDouble(values[0]);
            double y = Double.parseDouble(values[1]);
            double width = Double.parseDouble(values[2]);
            double height = Double.parseDouble(values[3]);
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(width) || !Double.isFinite(height)
                    || width <= 0 || height <= 0) {
                return new double[]{0, 0, fallbackWidth, fallbackHeight};
            }
            return new double[]{x, y, width, height};
        } catch (NumberFormatException ignored) {
            return new double[]{0, 0, fallbackWidth, fallbackHeight};
        }
    }

    /** Applies the SVG 2 equivalent viewBox transform, including the default xMidYMid meet behavior. */
    public static void apply(Graphics2D graphics, double viewportWidth, double viewportHeight,
                             double viewX, double viewY, double viewWidth, double viewHeight,
                             String preserveAspectRatio) {
        double scaleX = viewportWidth / viewWidth;
        double scaleY = viewportHeight / viewHeight;
        String align = "xMidYMid";
        String mode = "meet";
        if (preserveAspectRatio != null && !preserveAspectRatio.isBlank()) {
            String[] tokens = preserveAspectRatio.trim().split("\\s+");
            int index = tokens.length > 0 && "defer".equalsIgnoreCase(tokens[0]) ? 1 : 0;
            if (index < tokens.length) align = tokens[index];
            if (index + 1 < tokens.length) mode = tokens[index + 1].toLowerCase(Locale.ROOT);
        }

        if ("none".equalsIgnoreCase(align)) {
            graphics.scale(scaleX, scaleY);
            graphics.translate(-viewX, -viewY);
            return;
        }

        double scale = "slice".equals(mode) ? Math.max(scaleX, scaleY) : Math.min(scaleX, scaleY);
        double extraX = viewportWidth - viewWidth * scale;
        double extraY = viewportHeight - viewHeight * scale;
        double alignX = align.contains("xMin") ? 0 : align.contains("xMax") ? 1 : 0.5;
        double alignY = align.contains("YMin") ? 0 : align.contains("YMax") ? 1 : 0.5;
        graphics.translate(extraX * alignX, extraY * alignY);
        graphics.scale(scale, scale);
        graphics.translate(-viewX, -viewY);
    }
}
