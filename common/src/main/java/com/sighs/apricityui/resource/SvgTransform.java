package com.sighs.apricityui.resource;

import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses the SVG 2 transform-list functions used by inline and image SVG content. */
public final class SvgTransform {
    private static final Pattern FUNCTION = Pattern.compile("([A-Za-z]+)\\s*\\(([^)]*)\\)");

    private SvgTransform() {
    }

    public static void apply(Graphics2D graphics, String source) {
        if (source == null || source.isBlank() || "none".equalsIgnoreCase(source.trim())) return;
        AffineTransform transform = parse(source);
        if (transform != null) graphics.transform(transform);
    }

    private static AffineTransform parse(String source) {
        Matcher matcher = FUNCTION.matcher(source);
        AffineTransform result = new AffineTransform();
        int cursor = 0;
        while (matcher.find()) {
            if (!source.substring(cursor, matcher.start()).matches("[,\\s]*")) return null;
            String body = matcher.group(2).trim();
            String[] tokens = body.isEmpty() ? new String[0]
                    : body.replaceAll("(?<=[0-9.])(?=[+-])", " ").split("[,\\s]+");
            String name = matcher.group(1).toLowerCase(Locale.ROOT);
            double[] values = new double[tokens.length];
            try {
                for (int i = 0; i < tokens.length; i++) {
                    String value = tokens[i].toLowerCase(Locale.ROOT);
                    // Inline CSS can supply the same 2D functions with CSS length/angle units.
                    if (value.endsWith("px") && (name.startsWith("translate") || ("rotate".equals(name) && i > 0))) {
                        value = value.substring(0, value.length() - 2);
                    } else if (i == 0 && value.endsWith("deg") && ("rotate".equals(name) || name.startsWith("skew"))) {
                        value = value.substring(0, value.length() - 3);
                    }
                    values[i] = Double.parseDouble(value);
                    if (!Double.isFinite(values[i])) return null;
                }
            } catch (NumberFormatException ignored) {
                return null;
            }

            AffineTransform operation;
            switch (name) {
                case "matrix" -> {
                    if (values.length != 6) return null;
                    operation = new AffineTransform(values);
                }
                case "translate" -> {
                    if (values.length < 1 || values.length > 2) return null;
                    operation = AffineTransform.getTranslateInstance(values[0], values.length == 2 ? values[1] : 0);
                }
                case "translatex", "translatey" -> {
                    if (values.length != 1) return null;
                    operation = "translatex".equals(name) ? AffineTransform.getTranslateInstance(values[0], 0)
                            : AffineTransform.getTranslateInstance(0, values[0]);
                }
                case "scale" -> {
                    if (values.length < 1 || values.length > 2) return null;
                    operation = AffineTransform.getScaleInstance(values[0], values.length == 2 ? values[1] : values[0]);
                }
                case "rotate" -> {
                    if (values.length != 1 && values.length != 3) return null;
                    double radians = Math.toRadians(values[0]);
                    operation = values.length == 3
                            ? AffineTransform.getRotateInstance(radians, values[1], values[2])
                            : AffineTransform.getRotateInstance(radians);
                }
                case "skewx" -> {
                    if (values.length != 1) return null;
                    operation = AffineTransform.getShearInstance(Math.tan(Math.toRadians(values[0])), 0);
                }
                case "skewy" -> {
                    if (values.length != 1) return null;
                    operation = AffineTransform.getShearInstance(0, Math.tan(Math.toRadians(values[0])));
                }
                default -> { return null; }
            }
            result.concatenate(operation);
            cursor = matcher.end();
        }
        if (cursor == 0 || !source.substring(cursor).matches("[,\\s]*")) return null;
        return result;
    }
}
