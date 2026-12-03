package com.sighs.apricityui.resource;

import java.awt.Graphics2D;
import java.util.Locale;

/** SVG 2 viewBox-to-viewport mapping shared by inline SVG and SVG image decoding. */
public final class SvgViewport {
    private SvgViewport() {
    }

    public record ViewBox(double x, double y, double width, double height) {
        public boolean disablesRendering() {
            return width == 0 || height == 0;
        }
    }

    /** Absent or invalid values have no viewBox. A valid zero extent disables rendering instead. */
    public static ViewBox parseViewBox(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String[] values = raw.trim().split("[,\\s]+");
        if (values.length != 4) return null;
        try {
            double x = Double.parseDouble(values[0]);
            double y = Double.parseDouble(values[1]);
            double width = Double.parseDouble(values[2]);
            double height = Double.parseDouble(values[3]);
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(width) || !Double.isFinite(height)
                    || width < 0 || height < 0) {
                return null;
            }
            return new ViewBox(x, y, width, height);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /** The root transform operates in viewport coordinates, outside the viewBox mapping. */
    public static boolean install(Graphics2D graphics, double rasterWidth, double rasterHeight,
                                  double viewportWidth, double viewportHeight, ViewBox viewBox,
                                  String preserveAspectRatio, String rootTransform) {
        if (viewBox != null && viewBox.disablesRendering()) return false;
        graphics.scale(rasterWidth / viewportWidth, rasterHeight / viewportHeight);
        SvgTransform.apply(graphics, rootTransform);
        if (viewBox != null) applyViewBox(graphics, viewportWidth, viewportHeight, viewBox, preserveAspectRatio);
        return true;
    }

    private static void applyViewBox(Graphics2D graphics, double viewportWidth, double viewportHeight,
                                     ViewBox viewBox, String preserveAspectRatio) {
        double viewWidth = viewBox.width();
        double viewHeight = viewBox.height();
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
            graphics.translate(-viewBox.x(), -viewBox.y());
            return;
        }

        double scale = "slice".equals(mode) ? Math.max(scaleX, scaleY) : Math.min(scaleX, scaleY);
        double extraX = viewportWidth - viewWidth * scale;
        double extraY = viewportHeight - viewHeight * scale;
        double alignX = align.contains("xMin") ? 0 : align.contains("xMax") ? 1 : 0.5;
        double alignY = align.contains("YMin") ? 0 : align.contains("YMax") ? 1 : 0.5;
        graphics.translate(extraX * alignX, extraY * alignY);
        graphics.scale(scale, scale);
        graphics.translate(-viewBox.x(), -viewBox.y());
    }
}
