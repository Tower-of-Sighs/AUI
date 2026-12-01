package com.sighs.apricityui.resource;

import com.sighs.apricityui.canvas.CanvasPath2D;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Locale;

/**
 * Rasterizes self-contained SVG paths and basic shapes used by CSS image and mask URLs.
 */
final class SvgImageDecoder {
    private static final int MAX_DIMENSION = 4096;
    /**
     * Box supersampling factor for coverage. Java2D resolves antialiasing in 1/8 steps, so a thin
     * stroke lands on a k/8 alpha grid (16 distinct alphas for t11's notebook-lines.svg) while
     * Chromium's Skia resolves 8 bits. Averaging a 4x4 block restores ~139 distinct alphas at the
     * same total ink (65258 vs Chromium's 65153, ratio 1.0016).
     */
    private static final int SUPERSAMPLE = 4;
    /**
     * Budget for the supersampled scratch buffer; larger sources fall back to a smaller factor.
     */
    private static final long MAX_SUPERSAMPLE_PIXELS = 16L * 1024 * 1024;

    private SvgImageDecoder() {
    }

    static BufferedImage rasterize(byte[] data) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        Element root = factory.newDocumentBuilder().parse(new InputSource(new ByteArrayInputStream(data))).getDocumentElement();
        if (!"svg".equals(root.getLocalName()) && !"svg".equals(root.getTagName())) {
            throw new IllegalArgumentException("Not an SVG image");
        }
        String viewBoxAttribute = root.getAttribute("viewBox");
        double[] intrinsicViewBox = SvgViewport.parseViewBox(viewBoxAttribute, 300, 150);
        double width = number(root.getAttribute("width"), viewBoxAttribute.isBlank() ? 300 : intrinsicViewBox[2]);
        double height = number(root.getAttribute("height"), viewBoxAttribute.isBlank() ? 150 : intrinsicViewBox[3]);
        if (!Double.isFinite(width) || !Double.isFinite(height)
                || width <= 0 || height <= 0
                || width > MAX_DIMENSION || height > MAX_DIMENSION) {
            throw new IllegalArgumentException("Invalid SVG dimensions");
        }
        int pixelWidth = Math.max(1, (int) Math.ceil(width));
        int pixelHeight = Math.max(1, (int) Math.ceil(height));
        int factor = supersampleFactor(pixelWidth, pixelHeight);
        BufferedImage sample = new BufferedImage(pixelWidth * factor, pixelHeight * factor, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = sample.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            double[] viewBox = SvgViewport.parseViewBox(viewBoxAttribute, pixelWidth, pixelHeight);
            SvgViewport.apply(graphics, pixelWidth * (double) factor, pixelHeight * (double) factor,
                    viewBox[0], viewBox[1], viewBox[2], viewBox[3], root.getAttribute("preserveAspectRatio"));
            paint(root, graphics, new Paint("black", "none", "black", 1, 1, 1, 1,
                    "nonzero", "butt", "miter", "none", 0, 4));
        } finally {
            graphics.dispose();
        }
        return factor == 1 ? sample : boxDownsample(sample, factor);
    }

    static int supersampleFactor(int width, int height) {
        int factor = SUPERSAMPLE;
        while (factor > 1 && (long) width * height * factor * factor > MAX_SUPERSAMPLE_PIXELS) factor /= 2;
        return factor;
    }

    /**
     * Averages each factor x factor block into one pixel. Colour is weighted by alpha so partially
     * covered edges keep the painted hue instead of darkening toward the transparent backdrop, and
     * alpha is rounded back into 0..255 so a fully covered area stays exactly opaque.
     */
    private static BufferedImage boxDownsample(BufferedImage sample, int factor) {
        int sampleWidth = sample.getWidth();
        int width = sampleWidth / factor;
        int height = sample.getHeight() / factor;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int area = factor * factor;
        int[] strip = new int[sampleWidth * factor];
        for (int y = 0; y < height; y++) {
            sample.getRGB(0, y * factor, sampleWidth, factor, strip, 0, sampleWidth);
            for (int x = 0; x < width; x++) {
                int alphaSum = 0;
                int redSum = 0;
                int greenSum = 0;
                int blueSum = 0;
                for (int dy = 0; dy < factor; dy++) {
                    int row = dy * sampleWidth + x * factor;
                    for (int dx = 0; dx < factor; dx++) {
                        int argb = strip[row + dx];
                        int alpha = argb >>> 24;
                        alphaSum += alpha;
                        redSum += (argb >> 16 & 0xff) * alpha;
                        greenSum += (argb >> 8 & 0xff) * alpha;
                        blueSum += (argb & 0xff) * alpha;
                    }
                }
                int alpha = (alphaSum + area / 2) / area;
                int red = alphaSum == 0 ? 0 : (redSum + alphaSum / 2) / alphaSum;
                int green = alphaSum == 0 ? 0 : (greenSum + alphaSum / 2) / alphaSum;
                int blue = alphaSum == 0 ? 0 : (blueSum + alphaSum / 2) / alphaSum;
                image.setRGB(x, y, alpha << 24 | red << 16 | green << 8 | blue);
            }
        }
        return image;
    }

    private static void paint(Element element, Graphics2D parentGraphics, Paint parent) {
        Graphics2D graphics = (Graphics2D) parentGraphics.create();
        try {
        SvgTransform.apply(graphics, attribute(element, "transform", "none"));
        String display = attribute(element, "display", "inline");
        String visibility = attribute(element, "visibility", "visible");
        if ("none".equalsIgnoreCase(display) || "hidden".equalsIgnoreCase(visibility)
                || "collapse".equalsIgnoreCase(visibility)
                || switch (element.getLocalName() == null ? element.getTagName() : element.getLocalName()) {
                    case "defs", "symbol", "clipPath", "mask", "marker", "linearGradient", "radialGradient", "pattern", "filter", "title", "desc", "metadata", "style", "script" -> true;
                    default -> false;
                }) return;
        Paint style = new Paint(
                attribute(element, "fill", parent.fill),
                attribute(element, "stroke", parent.stroke),
                attribute(element, "color", parent.color),
                number(attribute(element, "stroke-width", ""), parent.strokeWidth),
                parent.opacity * opacity(attribute(element, "opacity", ""), 1),
                opacity(attribute(element, "fill-opacity", ""), parent.fillOpacity),
                opacity(attribute(element, "stroke-opacity", ""), parent.strokeOpacity),
                attribute(element, "fill-rule", parent.fillRule),
                attribute(element, "stroke-linecap", parent.linecap),
                attribute(element, "stroke-linejoin", parent.linejoin),
                attribute(element, "stroke-dasharray", parent.dashArray),
                number(attribute(element, "stroke-dashoffset", ""), parent.dashOffset),
                number(attribute(element, "stroke-miterlimit", ""), parent.miterLimit));
        String name = element.getLocalName() == null ? element.getTagName() : element.getLocalName();
        Shape shape = switch (name) {
            case "path" -> {
                CanvasPath2D path = new CanvasPath2D(element.getAttribute("d"));
                if ("evenodd".equalsIgnoreCase(style.fillRule)) path.setWindingRule(Path2D.WIND_EVEN_ODD);
                yield path.asShape();
            }
            case "rect" -> rect(element);
            case "line" -> new java.awt.geom.Line2D.Double(number(element.getAttribute("x1"), 0),
                    number(element.getAttribute("y1"), 0), number(element.getAttribute("x2"), 0), number(element.getAttribute("y2"), 0));
            case "polyline", "polygon" -> points(element, "polygon".equals(name));
            case "circle" ->
                    circle(number(element.getAttribute("cx"), 0), number(element.getAttribute("cy"), 0), number(element.getAttribute("r"), 0));
            case "ellipse" -> ellipse(number(element.getAttribute("cx"), 0), number(element.getAttribute("cy"), 0),
                    number(element.getAttribute("rx"), 0), number(element.getAttribute("ry"), 0));
            default -> null;
        };
        if (shape != null) {
            Color fill = color(style.fill, style.color, style.opacity * style.fillOpacity);
            if (fill != null) {
                graphics.setColor(fill);
                graphics.fill(shape);
            }
            Color stroke = color(style.stroke, style.color, style.opacity * style.strokeOpacity);
            if (stroke != null && style.strokeWidth > 0) {
                graphics.setColor(stroke);
                float[] dash = dashArray(style.dashArray);
                graphics.setStroke(new BasicStroke((float) style.strokeWidth,
                        "round".equals(style.linecap) ? BasicStroke.CAP_ROUND : "square".equals(style.linecap) ? BasicStroke.CAP_SQUARE : BasicStroke.CAP_BUTT,
                        "round".equals(style.linejoin) ? BasicStroke.JOIN_ROUND : "bevel".equals(style.linejoin) ? BasicStroke.JOIN_BEVEL : BasicStroke.JOIN_MITER,
                        (float) Math.max(1, style.miterLimit), dash, dash == null ? 0 : dashPhase(style.dashOffset, dash)));
                graphics.draw(shape);
            }
        }
        NodeList children = element.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child instanceof Element childElement) paint(childElement, graphics, style);
        }
        } finally {
            graphics.dispose();
        }
    }

    private static String attribute(Element element, String key, String fallback) {
        String raw = element.getAttribute(key);
        if (raw.isEmpty()) {
            String style = element.getAttribute("style");
            for (String declaration : style.split(";")) {
                String[] pair = declaration.split(":", 2);
                if (pair.length == 2 && key.equals(pair[0].trim())) raw = pair[1].trim();
            }
        }
        return raw.isEmpty() ? fallback : raw;
    }

    private static float[] dashArray(String raw) {
        if (raw == null || raw.isBlank() || "none".equalsIgnoreCase(raw.trim())) return null;
        String[] tokens = raw.trim().split("[,\\s]+");
        if (tokens.length == 0 || tokens.length > 128) return null;
        float[] result = new float[tokens.length % 2 == 0 ? tokens.length : tokens.length * 2];
        double sum = 0;
        for (int i = 0; i < result.length; i++) {
            double value = number(tokens[i % tokens.length], Double.NaN);
            if (!Double.isFinite(value) || value < 0 || value > Float.MAX_VALUE) return null;
            result[i] = (float) value;
            sum += value;
        }
        return sum > 0 && Double.isFinite(sum) ? result : null;
    }

    private static float dashPhase(double offset, float[] dash) {
        double sum = 0;
        for (float value : dash) sum += value;
        return (float) (((offset % sum) + sum) % sum);
    }

    private static double opacity(String value, double fallback) {
        if (value == null || value.isBlank()) return fallback;
        String raw = value.trim();
        boolean percent = raw.endsWith("%");
        if (percent) raw = raw.substring(0, raw.length() - 1).trim();
        try {
            double parsed = Double.parseDouble(raw) / (percent ? 100 : 1);
            return Double.isFinite(parsed) ? Math.max(0, Math.min(1, parsed)) : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static double number(String value, double fallback) {
        if (value == null || value.isBlank()) return fallback;
        String raw = value.trim().toLowerCase(Locale.ROOT);
        double factor = 1;
        if (raw.endsWith("px")) raw = raw.substring(0, raw.length() - 2);
        else if (raw.endsWith("pt")) { factor = 96d / 72; raw = raw.substring(0, raw.length() - 2); }
        else if (raw.endsWith("pc")) { factor = 16; raw = raw.substring(0, raw.length() - 2); }
        else if (raw.endsWith("mm")) { factor = 96d / 25.4; raw = raw.substring(0, raw.length() - 2); }
        else if (raw.endsWith("cm")) { factor = 96d / 2.54; raw = raw.substring(0, raw.length() - 2); }
        else if (raw.endsWith("in")) { factor = 96; raw = raw.substring(0, raw.length() - 2); }
        try {
            double parsed = Double.parseDouble(raw) * factor;
            return Double.isFinite(parsed) ? parsed : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static Shape rect(Element element) {
        double x = number(element.getAttribute("x"), 0);
        double y = number(element.getAttribute("y"), 0);
        double width = number(element.getAttribute("width"), 0);
        double height = number(element.getAttribute("height"), 0);
        if (width <= 0 || height <= 0) return null;
        double rx = number(element.getAttribute("rx"), Double.NaN);
        double ry = number(element.getAttribute("ry"), Double.NaN);
        if (Double.isNaN(rx)) rx = Double.isNaN(ry) ? 0 : ry;
        if (Double.isNaN(ry)) ry = rx;
        rx = Math.min(Math.max(0, rx), width / 2);
        ry = Math.min(Math.max(0, ry), height / 2);
        if (rx == 0 || ry == 0) return new Rectangle2D.Double(x, y, width, height);
        return new java.awt.geom.RoundRectangle2D.Double(x, y, width, height, rx * 2, ry * 2);
    }

    private static Shape points(Element element, boolean close) {
        String raw = element.getAttribute("points");
        if (raw == null || raw.isBlank()) return null;
        raw = raw.trim().replaceAll("(?<=[0-9.])(?=[+-])", " ");
        String[] values = raw.split("[,\\s]+");
        if (values.length < 4 || values.length % 2 != 0) return null;
        java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
        for (int i = 0; i < values.length; i += 2) {
            double x = number(values[i], Double.NaN);
            double y = number(values[i + 1], Double.NaN);
            if (!Double.isFinite(x) || !Double.isFinite(y)) return null;
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        if (close) path.closePath();
        return path;
    }

    private static Shape circle(double cx, double cy, double r) {
        return ellipse(cx, cy, r, r);
    }

    private static Shape ellipse(double cx, double cy, double rx, double ry) {
        return new Ellipse2D.Double(cx - rx, cy - ry, rx * 2, ry * 2);
    }

    private static Color color(String value, String currentColor, double opacity) {
        if (value == null || "none".equalsIgnoreCase(value)) return null;
        int argb = com.sighs.apricityui.parser.Color.parse(value,
                com.sighs.apricityui.parser.Color.resolveCurrentColor(currentColor,
                        com.sighs.apricityui.parser.Color.DEFAULT_CURRENT_COLOR));
        int alpha = argb >>> 24;
        alpha = (int) Math.round(alpha * Math.max(0, Math.min(1, opacity)));
        return new Color(argb >> 16 & 0xff, argb >> 8 & 0xff, argb & 0xff, alpha);
    }

    private record Paint(String fill, String stroke, String color, double strokeWidth, double opacity,
                         double fillOpacity, double strokeOpacity, String fillRule, String linecap, String linejoin,
                         String dashArray, double dashOffset, double miterLimit) {
    }
}
