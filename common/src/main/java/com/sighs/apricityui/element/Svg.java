package com.sighs.apricityui.element;

import com.mojang.blaze3d.vertex.PoseStack;
import com.sighs.apricityui.canvas.CanvasPath2D;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.init.Node;
import com.sighs.apricityui.registry.annotation.ElementRegister;
import com.sighs.apricityui.render.Base;
import com.sighs.apricityui.render.Drawer;
import com.sighs.apricityui.render.ImageDrawer;
import com.sighs.apricityui.render.Rect;
import com.sighs.apricityui.layout.Box;
import com.sighs.apricityui.resource.SvgTransform;
import com.sighs.apricityui.resource.SvgViewport;
import com.sighs.apricityui.parser.Color;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.style.Style;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@ElementRegister(Svg.TAG_NAME)
public class Svg extends Canvas {
    public static final String TAG_NAME = "SVG";
    private static final int RASTER_SCALE = 4;
    private static final Set<String> PAINT_PROPERTIES = Set.of(
            "color", "fill", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin",
            "fill-opacity", "stroke-opacity", "fill-rule", "stroke-dasharray",
            "stroke-dashoffset", "stroke-miterlimit"
    );
    private double rasterLayoutWidth = -1;
    private double rasterLayoutHeight = -1;
    private int intrinsicViewportWidth = 1;
    private int intrinsicViewportHeight = 1;
    private long rasterSubtreeMutationVersion = Long.MIN_VALUE;
    private int rasterSurfaceWidth = -1;
    private int rasterSurfaceHeight = -1;

    public Svg(Document document) {
        super(document);
        this.tagName = TAG_NAME;
    }

    /** Presentation attributes are author declarations below stylesheet and inline CSS. */
    public static void applyPresentationAttributes(Element element, Style style) {
        for (var entry : element.getAttributes().entrySet()) {
            String value = entry.getValue();
            if (value != null && !value.isBlank() && PAINT_PROPERTIES.contains(entry.getKey())) {
                if (rasterOwner(element) == null) return;
                style.update(entry.getKey(), value);
            }
        }
    }

    public static void presentationAttributeChanged(Element element, String name) {
        if (PAINT_PROPERTIES.contains(name)) invalidatePaint(element);
    }

    public static void invalidatePaintIfChanged(Element element, Style previous, Style current) {
        if (!Objects.equals(previous.color, current.color)
                || !Objects.equals(previous.fill, current.fill)
                || !Objects.equals(previous.stroke, current.stroke)
                || !Objects.equals(previous.strokeWidth, current.strokeWidth)
                || !Objects.equals(previous.strokeLinecap, current.strokeLinecap)
                || !Objects.equals(previous.strokeLinejoin, current.strokeLinejoin)
                || !Objects.equals(previous.fillOpacity, current.fillOpacity)
                || !Objects.equals(previous.strokeOpacity, current.strokeOpacity)
                || !Objects.equals(previous.fillRule, current.fillRule)
                || !Objects.equals(previous.strokeDasharray, current.strokeDasharray)
                || !Objects.equals(previous.strokeDashoffset, current.strokeDashoffset)
                || !Objects.equals(previous.strokeMiterlimit, current.strokeMiterlimit)
                || !Objects.equals(previous.transform, current.transform)) {
            invalidatePaint(element);
        }
    }

    private static void invalidatePaint(Element element) {
        Svg svg = rasterOwner(element);
        if (svg == null) return;
        svg.rasterSubtreeMutationVersion = Long.MIN_VALUE;
        if (svg.document != null) svg.document.markDirty(svg, Drawer.REPAINT);
    }

    private static Svg rasterOwner(Element element) {
        for (Element current = element; current != null; current = current.parentElement) {
            if (current instanceof Svg svg) return svg;
        }
        return null;
    }

    private static double parseSvgNumber(String raw, double fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String value = raw.trim().toLowerCase(Locale.ROOT);
        double factor = 1;
        if (value.endsWith("px")) value = value.substring(0, value.length() - 2);
        else if (value.endsWith("pt")) { factor = 96d / 72; value = value.substring(0, value.length() - 2); }
        else if (value.endsWith("pc")) { factor = 16; value = value.substring(0, value.length() - 2); }
        else if (value.endsWith("mm")) { factor = 96d / 25.4; value = value.substring(0, value.length() - 2); }
        else if (value.endsWith("cm")) { factor = 96d / 2.54; value = value.substring(0, value.length() - 2); }
        else if (value.endsWith("in")) { factor = 96; value = value.substring(0, value.length() - 2); }
        try {
            double parsed = Double.parseDouble(value) * factor;
            return Double.isFinite(parsed) ? parsed : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static String firstNonBlank(String... values) {
        if (values == null) return null;
        for (String value : values) {
            if (value != null && !value.isBlank() && !"unset".equalsIgnoreCase(value)) {
                return value;
            }
        }
        return null;
    }

    private static int parseDimension(String raw, int fallback) {
        if (raw == null || raw.isBlank()) return Math.max(1, fallback);
        Double parsed = Size.parseNumber(raw);
        return parsed == null ? Math.max(1, fallback) : Math.max(1, (int) Math.round(parsed));
    }

    private static double parseOpacity(String raw, double fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String value = raw.trim();
        boolean percent = value.endsWith("%");
        if (percent) value = value.substring(0, value.length() - 1).trim();
        try {
            double opacity = Double.parseDouble(value);
            return clampOpacity(percent ? opacity / 100 : opacity);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static double clampOpacity(double value) {
        if (!Double.isFinite(value)) return 1.0;
        return Math.max(0.0, Math.min(1.0, value));
    }

    @Override
    protected void onInitFromDom(Element origin) {
        super.onInitFromDom(origin);
        syncViewportAttributes();
    }

    @Override
    public void setAttribute(String name, String value) {
        super.setAttribute(name, value);
        if (name != null && ("viewbox".equalsIgnoreCase(name) || "width".equalsIgnoreCase(name) || "height".equalsIgnoreCase(name))) {
            syncViewportAttributes();
        }
    }

    @Override
    public void removeAttribute(String name) {
        super.removeAttribute(name);
        if (name != null && ("viewbox".equalsIgnoreCase(name) || "width".equalsIgnoreCase(name) || "height".equalsIgnoreCase(name))) {
            syncViewportAttributes();
        }
    }

    @Override
    public void drawPhase(PoseStack poseStack, Base.RenderPhase phase) {
        Rect rectRenderer = Rect.of(this);
        switch (phase) {
            case SHADOW -> rectRenderer.drawShadow(poseStack);
            case BODY -> {
                rectRenderer.drawBody(poseStack);
                renderVectorSurface();
                drawCanvas(poseStack, rectRenderer);
            }
            case BORDER -> rectRenderer.drawBorder(poseStack);
        }
    }

    private void syncViewportAttributes() {
        double[] viewBox = parseViewBox();
        int width = parseDimension(getAttribute("width"), (int) Math.round(Math.max(1d, viewBox[2])));
        int height = parseDimension(getAttribute("height"), (int) Math.round(Math.max(1d, viewBox[3])));
        intrinsicViewportWidth = width;
        intrinsicViewportHeight = height;
        resizeRasterSurface(width, height);
    }

    @Override
    public Size getIntrinsicSize() {
        return new Size(intrinsicViewportWidth, intrinsicViewportHeight);
    }

    void renderVectorSurface() {
        syncSurfaceToLayoutSize();
        long subtreeMutationVersion = getSubtreeMutationVersion();
        if (rasterSubtreeMutationVersion == subtreeMutationVersion
                && rasterSurfaceWidth == getBitmapWidth()
                && rasterSurfaceHeight == getBitmapHeight()) {
            return;
        }
        renderOperation(graphics -> {
            graphics.setComposite(java.awt.AlphaComposite.Clear);
            graphics.fill(new Rectangle2D.Double(0, 0, getBitmapWidth(), getBitmapHeight()));
            graphics.setComposite(java.awt.AlphaComposite.SrcOver);
            double surfaceWidth = getBitmapWidth();
            double surfaceHeight = getBitmapHeight();
            if (surfaceWidth <= 0 || surfaceHeight <= 0) {
                return;
            }
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            double[] viewBox = parseViewBox();
            AffineTransform original = graphics.getTransform();
            graphics.clip(new Rectangle2D.Double(0, 0, surfaceWidth, surfaceHeight));
            SvgViewport.apply(graphics, surfaceWidth, surfaceHeight,
                    viewBox[0], viewBox[1], viewBox[2], viewBox[3], getAttribute("preserveAspectRatio"));
            Graphics2D rootGraphics = (Graphics2D) graphics.create();
            try {
                applySvgTransform(rootGraphics, this);
                drawSvgChildren(rootGraphics, this, parseOpacity(getAttribute("opacity"), 1.0));
            } finally {
                rootGraphics.dispose();
            }
            graphics.setTransform(original);
        });
        rasterSubtreeMutationVersion = subtreeMutationVersion;
        rasterSurfaceWidth = getBitmapWidth();
        rasterSurfaceHeight = getBitmapHeight();
    }

    private void syncSurfaceToLayoutSize() {
        Size contentSize = Box.of(this).innerSize();
        if (contentSize.width() <= 0 || contentSize.height() <= 0) return;
        rasterLayoutWidth = contentSize.width();
        rasterLayoutHeight = contentSize.height();
        int surfaceWidth = Math.max(1, (int) Math.ceil(contentSize.width() * RASTER_SCALE));
        int surfaceHeight = Math.max(1, (int) Math.ceil(contentSize.height() * RASTER_SCALE));
        if (surfaceWidth == getBitmapWidth() && surfaceHeight == getBitmapHeight()) return;
        // SVG owns its supersampled raster: it is sized and addressed in raster pixels, so it
        // must not go through the CSS-pixel canvas resize path.
        resizeRasterSurface(surfaceWidth, surfaceHeight);
    }

    @Override
    protected void drawCanvas(PoseStack poseStack, Rect rectRenderer) {
        syncTexture();
        if (textureLocation == null) return;

        Position contentPos = rectRenderer.getContentPosition();
        Size contentSize = Box.of(this).innerSize();
        double drawWidth = rasterLayoutWidth > 0 ? rasterLayoutWidth : contentSize.width();
        double drawHeight = rasterLayoutHeight > 0 ? rasterLayoutHeight : contentSize.height();
        if (drawWidth <= 0 || drawHeight <= 0) return;

        ImageDrawer.draw(
                poseStack,
                textureLocation,
                (float) contentPos.x,
                (float) contentPos.y,
                (float) drawWidth,
                (float) drawHeight,
                ImageDrawer.usesLinearFiltering(getComputedStyle(),
                        drawWidth, drawHeight, getBitmapWidth(), getBitmapHeight())
        );
    }

    private void drawSvgChildren(Graphics2D graphics, Element parent, double inheritedOpacity) {
        for (Node child : parent.getChildNodes()) {
            if (!(child instanceof Element childElement)) continue;
            String tag = childElement.tagName == null ? "" : childElement.tagName.toUpperCase(Locale.ROOT);
            if (switch (tag) {
                case "DEFS", "SYMBOL", "CLIPPATH", "MASK", "MARKER", "LINEARGRADIENT", "RADIALGRADIENT", "PATTERN", "FILTER", "TITLE", "DESC", "METADATA", "STYLE", "SCRIPT" -> true;
                default -> false;
            }) continue;
            Style computedStyle = childElement.getComputedStyle();
            if ("none".equalsIgnoreCase(computedStyle.display)
                    || "hidden".equalsIgnoreCase(computedStyle.visibility)
                    || "collapse".equalsIgnoreCase(computedStyle.visibility)) continue;
            double opacity = inheritedOpacity * parseOpacity(childElement.getAttribute("opacity"), 1.0);
            Graphics2D elementGraphics = (Graphics2D) graphics.create();
            try {
                applySvgTransform(elementGraphics, childElement);
                if (Path.TAG_NAME.equals(tag)) {
                    drawPath(elementGraphics, childElement, SvgPaint.fromElement(childElement, opacity));
                    continue;
                }
                Shape shape = shapeForElement(childElement, tag);
                if (shape != null) {
                    drawShape(elementGraphics, shape, SvgPaint.fromElement(childElement, opacity));
                    continue;
                }
                drawSvgChildren(elementGraphics, childElement, opacity);
            } finally {
                elementGraphics.dispose();
            }
        }
    }

    private static void applySvgTransform(Graphics2D graphics, Element element) {
        String raw = firstNonBlank(element.getAttribute("transform"), element.getComputedStyle().transform);
        SvgTransform.apply(graphics, raw);
    }

    private void drawPath(Graphics2D graphics, Element pathElement, SvgPaint paint) {
        String d = pathElement.getAttribute("d");
        if (d == null || d.isBlank()) return;
        CanvasPath2D canvasPath = new CanvasPath2D(d);
        if ("evenodd".equalsIgnoreCase(paint.fillRule)) {
            canvasPath.setWindingRule(Path2D.WIND_EVEN_ODD);
        }
        Shape shape = canvasPath.asShape();
        if (shape == null) return;
        drawShape(graphics, shape, paint);
    }

    private Shape shapeForElement(Element element, String tag) {
        return switch (tag) {
            case "CIRCLE" -> circleShape(element);
            case "ELLIPSE" -> ellipseShape(element);
            case "RECT" -> rectShape(element);
            case "LINE" -> lineShape(element);
            case "POLYLINE" -> pointsShape(element, false);
            case "POLYGON" -> pointsShape(element, true);
            default -> null;
        };
    }

    private Shape circleShape(Element element) {
        double r = parseSvgNumber(element.getAttribute("r"), 0);
        if (r <= 0) return null;
        double cx = parseSvgNumber(element.getAttribute("cx"), 0);
        double cy = parseSvgNumber(element.getAttribute("cy"), 0);
        return new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2);
    }

    private Shape ellipseShape(Element element) {
        double rx = parseSvgNumber(element.getAttribute("rx"), 0);
        double ry = parseSvgNumber(element.getAttribute("ry"), 0);
        if (rx <= 0 || ry <= 0) return null;
        double cx = parseSvgNumber(element.getAttribute("cx"), 0);
        double cy = parseSvgNumber(element.getAttribute("cy"), 0);
        return new Ellipse2D.Double(cx - rx, cy - ry, rx * 2, ry * 2);
    }

    private Shape rectShape(Element element) {
        double width = parseSvgNumber(element.getAttribute("width"), 0);
        double height = parseSvgNumber(element.getAttribute("height"), 0);
        if (width <= 0 || height <= 0) return null;
        double x = parseSvgNumber(element.getAttribute("x"), 0);
        double y = parseSvgNumber(element.getAttribute("y"), 0);
        double rx = parseSvgNumber(element.getAttribute("rx"), Double.NaN);
        double ry = parseSvgNumber(element.getAttribute("ry"), Double.NaN);
        if (Double.isNaN(rx)) rx = Double.isNaN(ry) ? 0 : ry;
        if (Double.isNaN(ry)) ry = rx;
        rx = Math.min(Math.max(0, rx), width / 2);
        ry = Math.min(Math.max(0, ry), height / 2);
        if (rx == 0 || ry == 0) return new Rectangle2D.Double(x, y, width, height);
        return new java.awt.geom.RoundRectangle2D.Double(x, y, width, height, rx * 2, ry * 2);
    }

    private Shape lineShape(Element element) {
        double x1 = parseSvgNumber(element.getAttribute("x1"), 0);
        double y1 = parseSvgNumber(element.getAttribute("y1"), 0);
        double x2 = parseSvgNumber(element.getAttribute("x2"), 0);
        double y2 = parseSvgNumber(element.getAttribute("y2"), 0);
        return new Line2D.Double(x1, y1, x2, y2);
    }

    private Shape pointsShape(Element element, boolean close) {
        String raw = element.getAttribute("points");
        if (raw == null || raw.isBlank()) return null;
        String[] parts = raw.trim().split("[,\\s]+");
        if (parts.length < 4) return null;
        Path2D.Double path = new Path2D.Double();
        path.moveTo(parseSvgNumber(parts[0], 0), parseSvgNumber(parts[1], 0));
        for (int i = 2; i + 1 < parts.length; i += 2) {
            path.lineTo(parseSvgNumber(parts[i], 0), parseSvgNumber(parts[i + 1], 0));
        }
        if (close) path.closePath();
        return path;
    }

    private void drawShape(Graphics2D graphics, Shape shape, SvgPaint paint) {
        if (!"none".equalsIgnoreCase(paint.fill)) {
            graphics.setColor(toAwtColor(Color.parse(paint.fill, paint.currentColor), paint.opacity * paint.fillOpacity));
            graphics.fill(shape);
        }

        if (!"none".equalsIgnoreCase(paint.stroke) && paint.strokeWidth > 0 && paint.strokeOpacity > 0) {
            graphics.setColor(toAwtColor(Color.parse(paint.stroke, paint.currentColor), paint.opacity * paint.strokeOpacity));
            float[] dash = parseDashArray(paint.dashArray);
            float dashPhase = dash == null ? 0 : normalizeDashOffset(paint.dashOffset, dash);
            graphics.setStroke(new BasicStroke(
                    (float) paint.strokeWidth,
                    switch (paint.lineCap) {
                        case "round" -> BasicStroke.CAP_ROUND;
                        case "square" -> BasicStroke.CAP_SQUARE;
                        default -> BasicStroke.CAP_BUTT;
                    },
                    switch (paint.lineJoin) {
                        case "round" -> BasicStroke.JOIN_ROUND;
                        case "bevel" -> BasicStroke.JOIN_BEVEL;
                        default -> BasicStroke.JOIN_MITER;
                    },
                    (float) paint.miterLimit,
                    dash,
                    dashPhase
            ));
            graphics.draw(shape);
        }
    }

    private java.awt.Color toAwtColor(int argb, double opacityMultiplier) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        a = (int) Math.round(a * clampOpacity(opacityMultiplier));
        return new java.awt.Color(r, g, b, a);
    }

    private double[] parseViewBox() {
        String raw = firstNonBlank(getAttribute("viewBox"), getAttribute("viewbox"));
        return SvgViewport.parseViewBox(raw, Math.max(1, getBitmapWidth()), Math.max(1, getBitmapHeight()));
    }

    private record SvgPaint(int currentColor, String fill, String stroke, double strokeWidth, String lineCap,
                           String lineJoin, String fillRule, String dashArray, double dashOffset, double miterLimit,
                           double opacity, double fillOpacity, double strokeOpacity) {
        static SvgPaint fromElement(Element element, double opacity) {
            Style style = element.getComputedStyle();
            return new SvgPaint(Color.parse(style.color), style.fill.trim(), style.stroke.trim(),
                    parsePaintLength(style.strokeWidth, 1.0), style.strokeLinecap.trim().toLowerCase(Locale.ROOT),
                    style.strokeLinejoin.trim().toLowerCase(Locale.ROOT), style.fillRule.trim(), style.strokeDasharray.trim(),
                    parsePaintLength(style.strokeDashoffset, 0), Math.max(1, parsePaintLength(style.strokeMiterlimit, 4)),
                    opacity, parseOpacity(style.fillOpacity, 1.0), parseOpacity(style.strokeOpacity, 1.0));
        }
    }

    private static float[] parseDashArray(String raw) {
        if (raw == null || raw.isBlank() || "none".equalsIgnoreCase(raw.trim())) return null;
        String[] values = raw.trim().split("[,\\s]+");
        if (values.length == 0 || values.length > 128) return null;
        int length = values.length % 2 == 0 ? values.length : values.length * 2;
        float[] dash = new float[length];
        double sum = 0;
        for (int i = 0; i < length; i++) {
            Double value = Size.parseNumber(values[i % values.length]);
            if (value == null || !Double.isFinite(value) || value < 0 || value > Float.MAX_VALUE) return null;
            dash[i] = value.floatValue();
            sum += value;
        }
        if (sum == 0 || !Double.isFinite(sum)) return null;
        return dash;
    }

    private static float normalizeDashOffset(double offset, float[] dash) {
        double sum = 0;
        for (float value : dash) sum += value;
        double phase = ((offset % sum) + sum) % sum;
        return (float) phase;
    }

    private static double parsePaintLength(String raw, double fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        Double parsed = Size.parseNumber(raw);
        return parsed == null ? fallback : parsed;
    }
}
