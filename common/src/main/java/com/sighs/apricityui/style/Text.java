package com.sighs.apricityui.style;

import dev.latvian.mods.rhino.util.HideFromJS;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.DisplayOptions;
import com.sighs.apricitytext.api.NormalizedText;
import com.sighs.apricityui.element.AbstractText;
import com.sighs.apricityui.element.Model;
import com.sighs.apricityui.element.Translation;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Layout;
import com.sighs.apricityui.parser.CssString;
import com.sighs.apricityui.style.Style;
import com.sighs.apricityui.spi.AuiServices;
import com.sighs.apricityui.layout.Box;
import com.sighs.apricityui.layout.CssLength;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.resource.Font;

import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import com.sighs.apricityui.init.Node;
import com.sighs.apricityui.dom.TextNode;
import com.sighs.apricityui.dom.TextTransform;
import com.sighs.apricityui.parser.Color;
import com.sighs.apricityui.parser.CSS;

public class Text {
    private static final Canvas METRICS_CANVAS = new Canvas();
    private static final FontRenderContext BROWSER_FONT_RENDER_CONTEXT =
            new FontRenderContext(new AffineTransform(), true, true);
    private static final double BROWSER_NORMAL_LINE_HEIGHT_LEADING = 1.125;
    private static final double BROWSER_NORMAL_LINE_HEIGHT_MAX = 1.45;
    // 行宽缓存改成组相联表（8192 组 × 2 路，共 16384 槽）：键由字段直接比对（见 LineWidthEntry），
    // 命中路径零分配。旧实现每次查找都要 new LineMeasureKey（JFR 16s 内 612MB）并对 Double 装箱
    //（613MB），且 Collections.synchronizedMap 在渲染线程单线程访问时全是无谓的锁；
    // 旧实现的 2048 条 LRU 在字形工作集稍大时会被循环访问彻底冲掉，这里不再有容量悬崖。
    private static final int LINE_WIDTH_CACHE_SET_BITS = 13;
    private static final int LINE_WIDTH_CACHE_SETS = 1 << LINE_WIDTH_CACHE_SET_BITS;
    private static final int LINE_WIDTH_CACHE_WAYS = 2;
    private static final LineWidthEntry[] LINE_WIDTH_CACHE =
            new LineWidthEntry[LINE_WIDTH_CACHE_SETS * LINE_WIDTH_CACHE_WAYS];
    // 每组内的替换游标（非原子自增：并发下最坏是两个线程写同一路，只是缓存未命中，结果不受影响）。
    private static int lineWidthCacheVictim;

    /**
     * 行宽缓存条目。字段全 final，写入时整槽替换，因此并发读到的一定是一组自洽的键值，
     * 无需加锁（渲染线程与调试/字体后台线程可能同时测量文本）。
     * 字段与旧 LineMeasureKey 一一对应：凡是影响 measureLineUncached 结果的输入都在键里。
     */
    private record LineWidthEntry(long fontRevision, double fontSize, int fontWeight, boolean oblique,
                                  double strokeWidth, double letterSpacing, String fontFamily,
                                  String line, double width) {
    }

    /** Initializes the platform font subsystem before the first document needs text layout. */
    public static void warmUpFontMetrics() {
        warmUpFontFamily("sans-serif");
    }

    /** Resolves and measures the concrete fonts referenced by a stylesheet. */
    public static void warmUpFontFamily(String fontFamily) {
        if (fontFamily == null || fontFamily.isBlank() || fontFamily.contains("var(")) return;
        String sample = "AUI \u4e2d\u6587";
        List<Font.FontRun> runs = Font.planFontRuns(
                fontFamily,
                java.awt.Font.PLAIN,
                Font.getBaseFontSize(),
                sample
        );
        for (Font.FontRun run : runs) {
            if (run == null || run.font() == null) continue;
            FontMetrics metrics = METRICS_CANVAS.getFontMetrics(run.font());
            metrics.stringWidth(run.text());
            run.font().getStringBounds(run.text(), BROWSER_FONT_RENDER_CONTEXT).getWidth();
        }
    }

    public double fontSize = -1;
    public int fontWeight = -1;
    public boolean oblique = false;
    public double strokeWidth = 0;
    public Color strokeColor = null;
    public Color color = null;
    public String textDecoration = "none";
    /** Parsed CSS text-shadow layers, kept in source order (frontmost layer first). */
    public List<Shadow> shadows = List.of();
    public String fontFamily = "unset";
    public String content = "";
    public double lineHeight = -1;
    public String direction = "ltr";
    public String textAlign = "start";
    public String verticalAlign = "baseline";
    public String whiteSpace = "normal";
    public String wordBreak = "normal";
    public String overflowWrap = "normal";
    @HideFromJS
    public transient AuiTextLayout layouts;
    @HideFromJS
    public transient TextFlowGeometry.Advances advances;
    private long measuredRevision;
    /**
     * 文档 meta {@code aui-hyphen-break}：false 时 '-' / '‐' 不再作为首选换行机会。
     * 只影响标准的连字符断行，不影响空白、CJK 与 {@code break-all} 的断行。
     */
    public boolean hyphenBreak = true;
    public double textIndent = 0;
    public double letterSpacing = 0;
    // 字体渲染固定为 web 模式：默认字号 16px，缩放基准 9px（即字号即实际渲染像素）。
    public static final double DEFAULT_FONT_SIZE = 16d;
    private static final double FONT_SCALE_BASE = 9d;
    public Size size = null;
    public String rasterBackgroundColor = "unset";
    // 标记该 Text 是否由 flex 容器直接文本节点生成。直接文本节点已由 Flex 布局居中，
    // 绘制时不应再在行框内部做二次居中，否则会把文本相对于图标基准线下移。
    public boolean flexDirect = false;

    public static double getFontSize(Element element) {
        double fontSize = DEFAULT_FONT_SIZE;
        for (Element e : element.getRouteArray()) {
            e.getComputedStyle();
            String f = getDeclaredFontSize(e);
            if (!f.equals("unset")) {
                Double parsed = Size.tryResolveLength(f, fontSize, Size.getRootFontSize(element == null ? null : element.document));
                if (parsed != null) fontSize = parsed;
                break;
            }
        }
        return fontSize;
    }

    public static String getFontFamily(Element element) {
        String fontFamily = "unset";
        for (Element e : element.getRouteArray()) {
            String f = e.getComputedStyle().fontFamily;
            if (!f.equals("unset")) {
                fontFamily = f;
                break;
            }
        }
        return fontFamily;
    }

    public static int getFontWeight(Element element) {
        int fontWeight = 400;
        for (Element e : element.getRouteArray()) {
            String f = e.getComputedStyle().fontWeight;
            if (!f.equals("unset")) {
                fontWeight = parseFontWeight(f);
                break;
            }
        }
        return fontWeight;
    }

    public static boolean isOblique(Element element) {
        for (Element e : element.getRouteArray()) {
            String f = e.getComputedStyle().fontStyle;
            if (!f.equals("unset")) {
                return isObliqueValue(f);
            }
        }
        return false;
    }

    public static int parseFontWeight(String raw) {
        if (raw == null || raw.isBlank()) return 400;
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (value.equals("unset") || value.equals("normal")) return 400;
        if (value.equals("bold") || value.equals("bolder")) return 700;
        if (value.equals("lighter")) return 300;
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 1) return 1;
            return Math.min(parsed, 1000);
        } catch (NumberFormatException ignored) {
        }
        return 400;
    }

    public static boolean isObliqueValue(String raw) {
        if (raw == null || raw.isBlank()) return false;
        String value = raw.trim().toLowerCase(Locale.ROOT);
        return value.equals("oblique");
    }

    public static Style.TextStroke parseTextStroke(String raw) {
        if (raw == null || raw.isBlank()) return Style.TextStroke.NONE;
        String value = raw.trim();
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.equals("unset") || lower.equals("none")) return Style.TextStroke.NONE;

        double width = 0;
        boolean widthFound = false;
        StringBuilder colorPart = new StringBuilder();
        for (String token : splitTopLevelWhitespace(value)) {
            Double parsed = parsePixelWidth(token);
            if (parsed != null && !widthFound) {
                width = Math.max(0, parsed);
                widthFound = true;
            } else {
                if (!colorPart.isEmpty()) colorPart.append(' ');
                colorPart.append(token);
            }
        }

        if (!widthFound) return Style.TextStroke.NONE;
        int color = Color.parse(colorPart.isEmpty() ? "#000" : colorPart.toString());
        if (width <= 0) return Style.TextStroke.NONE;
        return new Style.TextStroke(width, color);
    }

    private static Double parsePixelWidth(String token) {
        String value = token.trim();
        if (value.length() <= 2 || !value.regionMatches(true, value.length() - 2, "px", 0, 2)) return null;
        try {
            double parsed = Double.parseDouble(value.substring(0, value.length() - 2));
            return Double.isFinite(parsed) ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public static Style.TextStroke getTextStroke(Element element) {
        for (Element e : element.getRouteArray()) {
            String s = e.getComputedStyle().textStroke;
            if (!s.equals("unset")) {
                return parseTextStroke(s);
            }
        }
        return Style.TextStroke.NONE;
    }

    public static String getTextDirection(Element element) {
        for (Element e : element.getRouteArray()) {
            String value = e.getComputedStyle().direction;
            if (!value.equals("unset")) return value.trim().toLowerCase(Locale.ROOT);
        }
        return "ltr";
    }

    public static String getTextAlign(Element element) {
        for (Element e : element.getRouteArray()) {
            String value = e.getComputedStyle().textAlign;
            if (!value.equals("unset")) return value.trim().toLowerCase(Locale.ROOT);
        }
        return "start";
    }

    public static String getVerticalAlign(Element element) {
        for (Element e : element.getRouteArray()) {
            String value = e.getComputedStyle().verticalAlign;
            if (!value.equals("unset")) return value.trim().toLowerCase(Locale.ROOT);
        }
        return "top";
    }

    public static String getWhiteSpace(Element element) {
        for (Element e : element.getRouteArray()) {
            String value = e.getComputedStyle().whiteSpace;
            if (!value.equals("unset")) return value.trim().toLowerCase(Locale.ROOT);
        }
        return "normal";
    }

    public static double getTextIndent(Element element) {
        for (Element e : element.getRouteArray()) {
            String value = e.getComputedStyle().textIndent;
            if (!value.equals("unset")) {
                Double indent = Size.tryResolveLength(value, Size.getScaleWidth(element));
                return indent == null ? 0 : indent;
            }
        }
        return 0;
    }

    public static double getLetterSpacing(Element element) {
        for (Element e : element.getRouteArray()) {
            String value = e.getComputedStyle().letterSpacing;
            if (!value.equals("unset")) {
                String normalized = value.trim().toLowerCase(Locale.ROOT);
                if (normalized.equals("normal")) return 0;
                Double spacing = Size.tryResolveLength(value, getFontSize(element));
                return spacing == null ? 0 : spacing;
            }
        }
        return 0;
    }

    public static int getFontColor(Element element) {
        String styleColor = element.getComputedStyle().color;
        if (styleColor.equals("unset")) {
            Element parent = element.parentElement;
            while (parent != null) {
                String parentColor = parent.getComputedStyle().color;
                if (!parentColor.equals("unset")) {
                    styleColor = parentColor;
                    break;
                }
                parent = parent.parentElement;
            }
        }
        if (styleColor.equals("unset")) {
            styleColor = "#000";
        }
        return Color.parse(styleColor);
    }

    public static int getSelectionColor(Element element) {
        String selection = element.getComputedStyle().selectionColor;
        if (selection.equals("unset")) {
            Element parent = element.parentElement;
            while (parent != null) {
                String parentSelection = parent.getComputedStyle().selectionColor;
                if (!parentSelection.equals("unset")) {
                    selection = parentSelection;
                    break;
                }
                parent = parent.parentElement;
            }
        }
        if (selection.equals("unset")) {
            selection = "#0078D7";
        }
        return Color.parse(selection);
    }

    /** 单次 route 遍历的解析状态：各字符串/布尔属性是否已从某祖先样式解析到。 */
    private static final class ResolveState {
        boolean fontStyle;
        boolean lineHeight;
        String lineHeightRaw;
        boolean textStroke;
        boolean textDecoration;
        boolean direction;
        boolean textAlign;
        boolean verticalAlign;
        boolean whiteSpace;
        boolean wordBreak;
        boolean overflowWrap;
        boolean textIndent;
        boolean letterSpacing;
    }

    public static Text of(Element element) {
        boolean naturalMeasurement = Size.isNaturalMeasurementContext();
        var storage = naturalMeasurement ? element.getRenderer().naturalText : element.getRenderer().text;
        Text cache = storage.get();
        if (cache != null && cache.measuredRevision == Font.getMetricsRevision()) {
            if (naturalMeasurement) {
                cache.textIndent = getTextIndent(element);
                measureSize(element, cache);
            }
            return cache;
        }
        Text text = new Text();
        text.measuredRevision = Font.getMetricsRevision();
        if (element.document != null) text.layouts = element.document.textLayouts();
        if (element instanceof AbstractText control) {
            text.content = Objects.toString(control.value, "");
            if (!control.isMultiline() && "password".equalsIgnoreCase(control.getAttribute("type"))) {
                text.content = "*".repeat(text.content.length());
            }
        } else {
            text.content = TextTransform.apply(resolveElementTextContent(element), element);
        }
        ResolveState state = new ResolveState();
        for (Element e : element.getRouteArray()) {
            Style style = e.getComputedStyle();
            boolean unresolved = false;
            unresolved |= resolveFontFamily(text, style);
            unresolved |= resolveFontSize(text, style, e, element);
            unresolved |= resolveFontWeight(text, style);
            unresolved |= resolveFontStyle(text, style, state);
            unresolved |= resolveTextStroke(text, style, state);
            unresolved |= resolveColor(text, style);
            unresolved |= resolveLineHeight(state, style);
            unresolved |= resolveTextDecoration(text, style, state);
            unresolved |= resolveDirection(text, style, state);
            unresolved |= resolveTextAlign(text, style, state);
            unresolved |= resolveVerticalAlign(text, style, state);
            unresolved |= resolveWhiteSpace(text, style, state);
            unresolved |= resolveWordBreak(text, style, state);
            if (!state.overflowWrap && !"unset".equals(style.overflowWrap)) {
                text.overflowWrap = style.overflowWrap.toLowerCase(Locale.ROOT);
                state.overflowWrap = true;
            }
            unresolved |= !state.overflowWrap;
            unresolved |= resolveTextIndent(text, style, element, state);
            unresolved |= resolveLetterSpacing(text, style, state);
            if (!unresolved) break;
        }
        if (text.fontSize == -1) text.fontSize = DEFAULT_FONT_SIZE;
        if (text.fontWeight == -1) text.fontWeight = 400;
        if (text.color == null) text.color = Color.BLACK;
        if (text.strokeColor == null) text.strokeColor = Color.BLACK;
        text.shadows = parseTextShadows(element.getComputedStyle().textShadow, text.color.getValue(), element.document);
        if (!state.whiteSpace) {
            if (element.tagName.equals("PRE")) text.whiteSpace = "pre";
            else if (element.tagName.equals("TEXTAREA")) text.whiteSpace = "pre-wrap";
        }
        if (element instanceof AbstractText control) {
            if (!control.isMultiline()) text.whiteSpace = "pre";
            else if (!state.whiteSpace) text.whiteSpace = "pre-wrap";
            if (control.isMultiline() && !state.overflowWrap) text.overflowWrap = "break-word";
        }
        text.hyphenBreak = element.document == null || element.document.allowsHyphenBreak();
        if (!(element instanceof AbstractText)) {
            text.content = normalizeWhiteSpaceContent(text.content, text.whiteSpace);
        }
        text.rasterBackgroundColor = resolveRasterBackgroundColor(element);

        if (text.lineHeight == -1) text.lineHeight = calculateLineHeight(text, state.lineHeightRaw);
        text.size = measureSize(element, text);
        storage.set(text);
        return text;
    }

    private static boolean resolveFontFamily(Text text, Style style) {
        if (!text.fontFamily.equals("unset")) return false;
        if (!style.fontFamily.equals("unset")) text.fontFamily = style.fontFamily;
        return true;
    }

    private static boolean resolveFontSize(Text text, Style style, Element ancestor, Element root) {
        if (text.fontSize != -1) return false;
        String declaredFontSize = getDeclaredFontSize(ancestor);
        if (!declaredFontSize.equals("unset")) {
            Double parsed = Size.tryResolveLength(declaredFontSize, DEFAULT_FONT_SIZE, Size.getRootFontSize(root.document));
            if (parsed != null) text.fontSize = parsed;
        }
        return true;
    }

    private static boolean resolveFontWeight(Text text, Style style) {
        if (text.fontWeight != -1) return false;
        if (!style.fontWeight.equals("unset")) text.fontWeight = parseFontWeight(style.fontWeight);
        return true;
    }

    private static boolean resolveFontStyle(Text text, Style style, ResolveState state) {
        if (state.fontStyle) return false;
        if (!style.fontStyle.equals("unset")) {
            text.oblique = isObliqueValue(style.fontStyle);
            state.fontStyle = true;
        }
        return true;
    }

    private static boolean resolveTextStroke(Text text, Style style, ResolveState state) {
        if (state.textStroke) return false;
        if (!style.textStroke.equals("unset")) {
            Style.TextStroke stroke = parseTextStroke(style.textStroke);
            text.strokeWidth = stroke.width();
            text.strokeColor = new Color(stroke.color());
            state.textStroke = true;
        }
        return true;
    }

    private static boolean resolveColor(Text text, Style style) {
        if (text.color != null) return false;
        if (!style.color.equals("unset")) text.color = new Color(style.color);
        return true;
    }

    private static boolean resolveLineHeight(ResolveState state, Style style) {
        if (state.lineHeight) return false;
        if (!style.lineHeight.equals("unset")) {
            state.lineHeightRaw = style.lineHeight;
            state.lineHeight = true;
        }
        return true;
    }

    /** One CSS text-shadow layer. The renderer approximates blur with a small Gaussian tap kernel. */
    public record Shadow(double offsetX, double offsetY, double blurRadius, Color color) {
    }

    /** Freeze lengths that depend on the declaring element; leave currentColor for the painted element. */
    static String computeTextShadowLengths(Style style, Element element) {
        String raw = style.textShadow;
        if (!raw.toLowerCase(Locale.ROOT).contains("em")) return raw;

        List<String> layers = new ArrayList<>();
        Double fontSize = null;
        for (String layer : splitTopLevel(raw, ',')) {
            List<String> tokens = splitTopLevelWhitespace(layer);
            for (int index = 0; index < tokens.size(); index++) {
                String token = tokens.get(index).toLowerCase(Locale.ROOT);
                if (!token.endsWith("em") || token.endsWith("rem")) continue;
                Double length = parseTextShadowNumber(token.substring(0, token.length() - 2));
                if (length == null) continue;
                if (fontSize == null) {
                    Double resolved = Size.tryResolveLength(style.fontSize, DEFAULT_FONT_SIZE,
                            Size.getRootFontSize(element == null ? null : element.document));
                    fontSize = resolved == null ? DEFAULT_FONT_SIZE : resolved;
                }
                tokens.set(index, (length * fontSize) + "px");
            }
            layers.add(String.join(" ", tokens));
        }
        return fontSize == null ? raw : String.join(", ", layers);
    }

    /**
     * Parses the comma-separated text-shadow list. Lengths support px/em/rem/vw/vh and unitless zero;
     * omitted colors resolve to the element's current color. Invalid lists are discarded as a whole.
     */
    private static List<Shadow> parseTextShadows(String raw, int currentColor, Document document) {
        if (raw == null || raw.isBlank()) return List.of();
        String value = raw.trim();
        if ("none".equalsIgnoreCase(value) || "unset".equalsIgnoreCase(value)
                || "initial".equalsIgnoreCase(value)) return List.of();

        List<String> layers = splitTopLevel(value, ',');
        List<Shadow> shadows = new ArrayList<>(layers.size());
        for (String layer : layers) {
            List<String> tokens = splitTopLevelWhitespace(layer);
            if (tokens.isEmpty()) return List.of();

            double[] lengths = new double[3];
            int lengthCount = 0;
            Color color = null;
            for (String token : tokens) {
                Double length = parseTextShadowLength(token, document);
                if (length != null) {
                    if (lengthCount == lengths.length) return List.of();
                    lengths[lengthCount++] = length;
                    continue;
                }
                if (color != null) return List.of();
                color = tryParseShadowColor(token, currentColor);
                if (color == null) return List.of();
            }

            if (lengthCount < 2) return List.of();
            double blurRadius = lengthCount == 3 ? lengths[2] : 0;
            if (blurRadius < 0) return List.of();
            if (color == null) color = new Color(currentColor);
            shadows.add(new Shadow(lengths[0], lengths[1], blurRadius, color));
        }
        return List.copyOf(shadows);
    }

    private static Double parseTextShadowLength(String token, Document document) {
        String value = token.trim().toLowerCase(Locale.ROOT);
        String unit;
        if (value.endsWith("rem")) unit = "rem";
        else if (value.endsWith("px")) unit = "px";
        else if (value.endsWith("vw")) unit = "vw";
        else if (value.endsWith("vh")) unit = "vh";
        else unit = "";

        String number = unit.isEmpty() ? value : value.substring(0, value.length() - unit.length());
        Double parsed = parseTextShadowNumber(number);
        if (parsed == null || (unit.isEmpty() && parsed != 0)) return null;
        double resolved = switch (unit) {
            case "rem" -> parsed * Size.getRootFontSize(document);
            case "vw" -> parsed * Size.getWindowWidth() / 100d;
            case "vh" -> parsed * Size.getWindowHeight() / 100d;
            default -> parsed;
        };
        return Double.isFinite(resolved) ? resolved : null;
    }

    private static Double parseTextShadowNumber(String number) {
        try {
            double parsed = Double.parseDouble(number);
            return Double.isFinite(parsed) ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Color tryParseShadowColor(String token, int currentColor) {
        String value = token.trim();
        String lower = value.toLowerCase(Locale.ROOT);
        boolean recognized = Color.isCurrentColor(value)
                || Color.isColorKeyword(value)
                || lower.startsWith("#")
                || lower.startsWith("rgb")
                || lower.startsWith("hsl(")
                || lower.startsWith("color(");
        if (!recognized) return null;
        try {
            return new Color(Color.parse(value, currentColor));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static List<String> splitTopLevel(String value, char delimiter) {
        List<String> parts = new ArrayList<>();
        StringBuilder token = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') depth = Math.max(0, depth - 1);
            if (depth == 0 && c == delimiter) {
                parts.add(token.toString().trim());
                token.setLength(0);
            } else {
                token.append(c);
            }
        }
        parts.add(token.toString().trim());
        return parts;
    }

    private static List<String> splitTopLevelWhitespace(String value) {
        List<String> tokens = new ArrayList<>();
        StringBuilder token = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') depth = Math.max(0, depth - 1);
            if (Character.isWhitespace(c) && depth == 0) {
                if (!token.isEmpty()) {
                    tokens.add(token.toString());
                    token.setLength(0);
                }
            } else {
                token.append(c);
            }
        }
        if (!token.isEmpty()) tokens.add(token.toString());
        return tokens;
    }

    private static boolean resolveTextDecoration(Text text, Style style, ResolveState state) {
        if (state.textDecoration) return false;
        if (!style.textDecoration.equals("unset")) {
            text.textDecoration = CssString.normalizeTextDecoration(style.textDecoration);
            state.textDecoration = true;
        }
        return true;
    }

    private static boolean resolveDirection(Text text, Style style, ResolveState state) {
        if (state.direction) return false;
        if (!style.direction.equals("unset")) {
            text.direction = CssString.normalizeDirection(style.direction);
            state.direction = true;
        }
        return true;
    }

    private static boolean resolveTextAlign(Text text, Style style, ResolveState state) {
        if (state.textAlign) return false;
        if (!style.textAlign.equals("unset")) {
            text.textAlign = CssString.normalizeTextAlign(style.textAlign);
            state.textAlign = true;
        }
        return true;
    }

    private static boolean resolveVerticalAlign(Text text, Style style, ResolveState state) {
        if (state.verticalAlign) return false;
        if (!style.verticalAlign.equals("unset")) {
            text.verticalAlign = CssString.normalizeVerticalAlign(style.verticalAlign);
            state.verticalAlign = true;
        }
        return true;
    }

    private static boolean resolveWhiteSpace(Text text, Style style, ResolveState state) {
        if (state.whiteSpace) return false;
        if (!style.whiteSpace.equals("unset")) {
            text.whiteSpace = CssString.normalizeWhiteSpace(style.whiteSpace);
            state.whiteSpace = true;
        }
        return true;
    }

    private static boolean resolveWordBreak(Text text, Style style, ResolveState state) {
        if (state.wordBreak) return false;
        if (!style.wordBreak.equals("unset")) {
            text.wordBreak = CssString.normalizeWordBreak(style.wordBreak);
            state.wordBreak = true;
        }
        return true;
    }

    private static boolean resolveTextIndent(Text text, Style style, Element root, ResolveState state) {
        if (state.textIndent) return false;
        if (!style.textIndent.equals("unset")) {
            Double indent = Size.tryResolveLength(style.textIndent, Size.getScaleWidth(root));
            text.textIndent = indent == null ? 0 : indent;
            state.textIndent = true;
        }
        return true;
    }

    private static boolean resolveLetterSpacing(Text text, Style style, ResolveState state) {
        if (state.letterSpacing) return false;
        if (!style.letterSpacing.equals("unset")) {
            text.letterSpacing = parseLetterSpacing(style.letterSpacing);
            state.letterSpacing = true;
        }
        return true;
    }

    public static Size measureSize(Element element, Text text) {
        if (text == null) return Size.ZERO;
        var result = layout(element, text);
        var bounds = result.visibleMeasurement();
        Size measured = new Size(bounds.width(), Math.max(text.lineHeight, bounds.height()));
        text.size = measured;
        return measured;
    }

    private static String resolveElementTextContent(Element element) {
        if (element == null) return "";
        if (element instanceof Model) return "";
        if (element instanceof Translation translation) return translation.getTranslatedText();
        if (element.childNodes.isEmpty()) return element.innerText == null ? "" : element.innerText;
        StringBuilder builder = new StringBuilder();
        for (Node child : element.childNodes) {
            if (child instanceof TextNode textNode) {
                builder.append(textNode.getTextContent());
            }
        }
        if (builder.isEmpty()) {
            return element.innerText == null ? "" : element.innerText;
        }
        return builder.toString();
    }

    public static double calculateLineHeight(double fontSize, String lh) {
        if (lh == null || lh.isEmpty() || lh.equals("normal") || lh.equals("unset")) {
            return normalLineHeight(fontSize);
        }

        if (lh.endsWith("%")) {
            Double percent = Size.parseNumber(lh);
            if (percent == null) return normalLineHeight(fontSize);
            return fontSize * (percent / 100.0);
        } else {
            try {
                double multiplier = Double.parseDouble(lh);
                return fontSize * multiplier;
            } catch (NumberFormatException e) {
                Double val = Size.tryResolveLength(lh, fontSize);
                return val != null ? val : normalLineHeight(fontSize);
            }
        }
    }

    public static double calculateLineHeight(Text text, String lh) {
        if (text == null) return calculateLineHeight(16, lh);
        if (lh == null || lh.isEmpty() || lh.equals("normal") || lh.equals("unset")) {
            return normalLineHeight(text);
        }
        return calculateLineHeight(text.fontSize, lh);
    }

    private static double normalLineHeight(double fontSize) {
        return fontSize * 1.2;
    }

    private static double normalLineHeight(Text text) {
        if (text == null) return normalLineHeight(16);
        if (text.fontFamily == null || text.fontFamily.equals("unset")) {
            return normalLineHeight(text.fontSize);
        }

        int fontStyle = java.awt.Font.PLAIN;
        if (text.isBold()) fontStyle |= java.awt.Font.BOLD;
        if (text.isOblique()) fontStyle |= java.awt.Font.ITALIC;
        java.awt.Font base = Font.resolveBaseFont(text.fontFamily);
        if (base == null) return normalLineHeight(text.fontSize);

        java.awt.Font measured = derivedBaseFont(base, fontStyle);
        FontMetrics metrics = METRICS_CANVAS.getFontMetrics(measured);
        double scaled = metrics.getHeight() * BROWSER_NORMAL_LINE_HEIGHT_LEADING * (text.fontSize / Font.getBaseFontSize());
        double capped = Math.min(scaled, text.fontSize * BROWSER_NORMAL_LINE_HEIGHT_MAX);
        return Math.max(normalLineHeight(text.fontSize), capped);
    }

    /** (基准字体, 字形风格, 基准字号) → 派生字体；派生物只由这三者决定，故可单槽备忘。 */
    private record DerivedBaseFont(java.awt.Font base, int fontStyle, float baseSize, java.awt.Font derived) {
    }

    private static volatile DerivedBaseFont derivedBaseFontMemo;

    private static java.awt.Font derivedBaseFont(java.awt.Font base, int fontStyle) {
        float baseSize = Font.getBaseFontSize();
        DerivedBaseFont memo = derivedBaseFontMemo;
        if (memo != null && memo.base() == base && memo.fontStyle() == fontStyle && memo.baseSize() == baseSize) {
            return memo.derived();
        }
        java.awt.Font derived = base.deriveFont(fontStyle, baseSize);
        derivedBaseFontMemo = new DerivedBaseFont(base, fontStyle, baseSize, derived);
        return derived;
    }

    public static double baselineOffset(Text text) {
        if (text == null) return 0;
        double ascent = text.fontSize * 0.8d;
        double descent = text.fontSize * 0.2d;
        if (text.fontFamily != null && !text.fontFamily.equals("unset")) {
            int fontStyle = java.awt.Font.PLAIN;
            if (text.isBold()) fontStyle |= java.awt.Font.BOLD;
            if (text.isOblique()) fontStyle |= java.awt.Font.ITALIC;
            java.awt.Font base = Font.resolveBaseFont(text.fontFamily);
            if (base != null) {
                java.awt.Font measured = base.deriveFont(fontStyle, (float) text.fontSize);
                FontMetrics metrics = METRICS_CANVAS.getFontMetrics(measured);
                ascent = metrics.getAscent();
                descent = metrics.getDescent();
            }
        }
        // CSS 2.1 §10.8.1：半行距按字体的 ascent+descent 分，不是按 font-size 分。
        // 用 font-size 代替 (ascent+descent) 会把基线整体压低，`align-items: baseline`
        // 的两个不同字号项之间的相对偏移随之出错（.detail-head 的标题与时间戳差 6px）。
        double halfLeading = (text.lineHeight - (ascent + descent)) / 2.0d;
        return Math.floor(Math.max(0, halfLeading + ascent) + 1.0e-6d);
    }

    /**
     * Ascent of the actually rendered glyphs, in logical (layout) pixels.
     * Unlike {@link #baselineOffset(Text)}, which works in CSS font-size space
     * for strut/atomic-inline alignment, this reflects what the paint backends
     * draw: the MC font renders at {@link Text#renderedFontSize()}, and custom
     * fonts raster at {@link Font#getBaseFontSize()} then scale by the same
     * factor the raster pipeline uses.
     */
    public static double renderedAscent(Text text) {
        if (text == null) return 0;
        double rendered = text.renderedFontSize();
        if (text.fontFamily == null || text.fontFamily.equals("unset")) {
            return rendered * 0.8d;
        }
        int fontStyle = java.awt.Font.PLAIN;
        if (text.isBold()) fontStyle |= java.awt.Font.BOLD;
        if (text.isOblique()) fontStyle |= java.awt.Font.ITALIC;
        java.awt.Font base = Font.resolveBaseFont(text.fontFamily);
        if (base == null) return rendered * 0.8d;
        double baseSize = Font.getBaseFontSize();
        if (baseSize <= 0) return rendered * 0.8d;
        // 走 derivedBaseFont 的单槽备忘：派生字体只由 (base, style, baseSize) 决定，
        // 而这里是逐帧逐行调用的热路径，原本每次都白建一个 Font。
        java.awt.Font measured = derivedBaseFont(base, fontStyle);
        return METRICS_CANVAS.getFontMetrics(measured).getAscent() * (rendered / baseSize);
    }

    /**
     * Distance from the CSS line-box top to the painted baseline, in logical
     * pixels. Both font backends anchor their baseline at this offset when
     * painting text runs, so runs sharing a line stay baseline-aligned.
     * Use AT's signed leading even when a fallback font extends outside the line.
     */
    public static double renderedBaselineOffset(Text text) {
        return text == null ? 0 : AuiFontMeasurer.metrics(text).baseline(text.lineHeight);
    }

    @Deprecated
    public static double measureText(Element element, String content) {
        return AuiTextLayout.layout(of(element), content, Constraints.maxContent(), DisplayOptions.ALL).measurement().width();
    }

    @Deprecated
    public static double measureText(Text text) {
        return AuiTextLayout.layout(text, text.content, Constraints.maxContent(), DisplayOptions.ALL).measurement().width();
    }

    @Deprecated
    public static double measureLine(Text text, String line) {
        if (text == null || line == null || line.isEmpty()) return 0;
        return AuiTextLayout.singleLine(text, line).measurement().width();
    }

    static double fontWidth(Text text, String line) {
        if (text == null) return 0;
        if (line == null || line.isEmpty()) return 0;
        // 命中时零分配：槽内条目整对象替换，键逐字段精确比对，
        // 因此不会因哈希碰撞返回别的样式/文本的宽度（宽度算错会直接导致布局错乱）。
        long revision = Font.getMetricsRevision();
        int base = lineWidthCacheSet(text, line, revision) * LINE_WIDTH_CACHE_WAYS;
        for (int way = 0; way < LINE_WIDTH_CACHE_WAYS; way++) {
            LineWidthEntry entry = LINE_WIDTH_CACHE[base + way];
            if (lineWidthEntryMatches(entry, text, line, revision)) return entry.width();
        }
        double measured = measureLineUncached(text, line);
        int way = lineWidthCacheVictim++ & (LINE_WIDTH_CACHE_WAYS - 1);
        LINE_WIDTH_CACHE[base + way] = new LineWidthEntry(
                revision,
                text.fontSize,
                text.fontWeight,
                text.oblique,
                text.strokeWidth,
                text.letterSpacing,
                text.fontFamily,
                line,
                measured
        );
        return measured;
    }

    /** 由「字体度量版本 + 所有影响字宽的样式字段 + 行文本」散列到组号。 */
    private static int lineWidthCacheSet(Text text, String line, long revision) {
        int h = 1;
        h = 31 * h + line.hashCode();
        h = 31 * h + (int) (revision ^ (revision >>> 32));
        h = 31 * h + (int) Math.round(text.fontSize * 1000);
        h = 31 * h + text.fontWeight;
        h = 31 * h + (text.oblique ? 1 : 0);
        h = 31 * h + (int) Math.round(text.strokeWidth * 1000);
        h = 31 * h + (int) Math.round(text.letterSpacing * 1000);
        h = 31 * h + (text.fontFamily == null ? 0 : text.fontFamily.hashCode());
        h ^= h >>> 16;
        h *= 0x7feb352d;
        h ^= h >>> 15;
        return h & (LINE_WIDTH_CACHE_SETS - 1);
    }

    private static boolean lineWidthEntryMatches(LineWidthEntry entry, Text text, String line, long revision) {
        if (entry == null) return false;
        // 双精度按 Double.compare 比较，与旧 record 键的相等语义完全一致。
        return entry.fontRevision() == revision
                && entry.fontWeight() == text.fontWeight
                && entry.oblique() == text.oblique
                && Double.compare(entry.fontSize(), text.fontSize) == 0
                && Double.compare(entry.strokeWidth(), text.strokeWidth) == 0
                && Double.compare(entry.letterSpacing(), text.letterSpacing) == 0
                && Objects.equals(entry.fontFamily(), text.fontFamily)
                && entry.line().equals(line);
    }

    private static double measureLineUncached(Text text, String line) {
        if (text == null) return 0;
        if (line == null || line.isEmpty()) return 0;
        if (text.fontFamily.equals("unset")) {
            return AuiServices.client().getDefaultFontWidth(line, text.isBold(), text.isOblique(), 0) * text.defaultFontScale();
        }

        int fontStyle = java.awt.Font.PLAIN;
        if (text.isBold()) fontStyle |= java.awt.Font.BOLD;
        if (text.isOblique()) fontStyle |= java.awt.Font.ITALIC;
        List<Font.FontRun> runs = Font.planFontRuns(text.fontFamily, fontStyle, Font.getBaseFontSize(), line);
        if (runs.isEmpty()) return 0;

        float currentSize = (float) text.renderedFontSize();
        float scale = currentSize / Font.getBaseFontSize();
        if (scale <= 0.0f || !Float.isFinite(scale)) {
            return 0;
        }
        return Font.measureFontRuns(runs, BROWSER_FONT_RENDER_CONTEXT, 0, true) * scale;
    }

    public String toKey() {
        return toKey(true);
    }

    /**
     * @param includeRasterColor 该参数在逐字形缓存下已无意义（颜色一律在绘制期顶点染色），
     *                           保留是为了兼容既有调用点；两种取值返回相同结果。
     */
    public String toKey(boolean includeRasterColor) {
        int h = styleStamp(includeRasterColor);
        String c = content;
        StringBuilder sb = new StringBuilder(48);
        sb.append(h).append('/').append(c == null ? "" : c);
        return sb.toString();
    }

    /**
     * 15 个样式字段的指纹（不含 content）。调用方持有本实例的派生缓存时，
     * 可以用它廉价检测样式是否被改写，避免每帧重新拷贝或重建 key 字符串。
     */
    public int styleStamp() {
        return styleStamp(true);
    }

    public int styleStamp(boolean includeRasterColor) {
        int h = 1;
        // 变体位：有色/无色指纹错开，防止两个变体的派生缓存跨变体串用。
        h = 31 * h + (includeRasterColor ? 1 : 0);
        h = 31 * h + (int) Math.round(fontSize * 1000);
        h = 31 * h + fontWeight;
        h = 31 * h + (oblique ? 1 : 0);
        h = 31 * h + (int) Math.round(strokeWidth * 1000);
        h = 31 * h + (includeRasterColor && strokeColor != null ? strokeColor.getValue() : 0);
        h = 31 * h + (includeRasterColor && color != null ? color.getValue() : 0);
        h = 31 * h + (textDecoration == null ? 0 : textDecoration.hashCode());
        h = 31 * h + (fontFamily == null ? 0 : fontFamily.hashCode());
        h = 31 * h + (direction == null ? 0 : direction.hashCode());
        h = 31 * h + (textAlign == null ? 0 : textAlign.hashCode());
        h = 31 * h + (verticalAlign == null ? 0 : verticalAlign.hashCode());
        h = 31 * h + (whiteSpace == null ? 0 : whiteSpace.hashCode());
        h = 31 * h + (int) Math.round(textIndent * 1000);
        h = 31 * h + (int) Math.round(letterSpacing * 1000);
        h = 31 * h + (includeRasterColor && rasterBackgroundColor != null ? rasterBackgroundColor.hashCode() : 0);
        return h;
    }

    public boolean isUnderlined() {
        return hasDecorationLine("underline");
    }

    public boolean isStrikethrough() {
        return hasDecorationLine("line-through");
    }

    private boolean hasDecorationLine(String line) {
        if (textDecoration == null || textDecoration.isBlank()) return false;
        for (String token : Layout.splitTopLevelWhitespace(textDecoration.trim().toLowerCase(Locale.ROOT))) {
            if (token.equals("none")) return false;
            if (token.equals(line)) return true;
        }
        return false;
    }

    public boolean isBold() {
        return fontWeight >= 600;
    }

    public boolean isOblique() {
        return oblique;
    }

    public boolean hasStroke() {
        return strokeWidth > 0;
    }

    public boolean isRtl() {
        return "rtl".equals(direction);
    }

    public double defaultFontScale() {
        return fontSize / FONT_SCALE_BASE;
    }

    public double renderedFontSize() {
        return fontSize;
    }

    private static String resolveRasterBackgroundColor(Element element) {
        Element current = element;
        while (current != null) {
            Style style = current.getComputedStyle();
            String color = style == null ? null : style.backgroundColor;
            if (color != null && !color.isBlank() && !"unset".equalsIgnoreCase(color) && !"transparent".equalsIgnoreCase(color)) {
                return color;
            }
            current = current.parentElement;
        }
        return "unset";
    }

    private static String getDeclaredFontSize(Element element) {
        if (element == null) return "unset";
        String declared = element.getInlineStylePropertyValue("font-size");
        if (declared == null || declared.isBlank() || declared.equals("unset")) {
            CSS.Declaration declaredCss = element.cssCache.get("font-size");
            declared = declaredCss == null ? null : declaredCss.value();
            if (declared == null) {
                CSS.Declaration fontSizeCss = element.cssCache.get("fontSize");
                declared = fontSizeCss == null ? null : fontSizeCss.value();
            }
        }
        if (declared == null || declared.isBlank() || declared.equals("unset")) {
            return "unset";
        }
        if (declared.contains("var(")) {
            Style computed = element.getComputedStyle();
            if (computed != null && computed.fontSize != null && !computed.fontSize.equals("unset")) {
                return computed.fontSize;
            }
        }
        return declared;
    }

    public static List<String> splitLines(String content) {
        String value = content == null ? "" : content;
        // 单行文本（绝大多数文本节点）直接返回单元素列表：String.split 会为此
        // 额外分配 ArrayList 与 String[]（JFR 里 splitLines 归因约 150MB）。
        if (value.indexOf('\n') < 0) return List.of(value);
        return List.of(value.split("\n", -1));
    }

    /** Normalized direct DOM text, without text contributed by descendants. */
    public static String directNormalizedText(Element element) {
        if (element instanceof Translation translation) {
            return normalizeWhiteSpaceContent(translation.getTranslatedText(), getWhiteSpace(element));
        }
        if (element == null) return "";
        String raw;
        if (!element.childNodes.isEmpty()) {
            StringBuilder builder = new StringBuilder();
            for (Node child : element.childNodes) {
                if (child instanceof TextNode textNode) {
                    builder.append(textNode.getTextContent());
                }
            }
            raw = builder.toString();
            if (raw.isEmpty()) {
                raw = element.innerText == null ? "" : element.innerText;
            }
        } else {
            raw = element.innerText == null ? "" : element.innerText;
        }
        if (raw.isEmpty()) return "";
        String normalized = Text.normalizeWhiteSpaceContent(raw, Text.getWhiteSpace(element));
        return normalized == null ? "" : normalized;
    }

    public static LayoutResult layout(Element element, Text text) {
        double width = resolveWrapWidth(element, text);
        boolean zero = width == 0 && element != null && !Size.isNaturalMeasurementContext()
                && (Layout.assignedTextContentWidth(element) != null || element.getRawComputedStyle().widthLength().numberValue() != null);
        return AuiTextLayout.layout(text, text.content, zero ? Constraints.width(0) : AuiTextLayout.constraint(width),
                element == null || Size.isNaturalMeasurementContext() || element instanceof AbstractText
                        ? DisplayOptions.ALL : AuiTextLayout.display(element));
    }

    private LayoutResult wrappedResult;
    private WrappedText wrappedView;
    private WrappedText previousView;

    private static WrappedText legacy(Text text, LayoutResult result) {
        if (text.wrappedResult != result) {
            var next = text.previousView != null && text.previousView.result() == result
                    ? text.previousView : new WrappedText(result);
            text.previousView = text.wrappedView;
            text.wrappedView = next;
            text.wrappedResult = result;
        }
        return text.wrappedView;
    }

    @Deprecated
    public static WrappedText wrap(Element element) { return wrap(element, of(element)); }

    @Deprecated
    public static WrappedText wrap(Element element, Text text) {
        if (text == null) return wrap(null, 0);
        return legacy(text, layout(element, text));
    }

    @Deprecated
    public record WrappedTextCache(int metricsHash, int contentHash, int contentLen, long wrapWidthBits, WrappedText wrapped) {}

    @Deprecated
    public static WrappedText wrapCached(Element element, Text text) { return wrap(element, text); }

    @Deprecated
    public static double minContentWidth(Text text) {
        return AuiTextLayout.layout(text, text.content, Constraints.minContent(), DisplayOptions.ALL).measurement().width();
    }

    @Deprecated
    public static WrappedText wrap(Text text, double wrapWidth) {
        if (text == null) return new WrappedText(List.of(""), new int[]{0}, 0);
        return legacy(text, AuiTextLayout.layout(text, text.content, AuiTextLayout.constraint(wrapWidth), DisplayOptions.ALL));
    }

    @Deprecated
    public record LineBreak(int end, int next) {}

    @Deprecated
    public static LineBreak firstLine(Text text, String content, int start, double available) {
        var result = AuiTextLayout.layout(text, content.substring(start), Double.isFinite(available)
                ? Constraints.width(Math.max(0, available)) : Constraints.maxContent(), DisplayOptions.ALL);
        var line = result.lines().get(0);
        return new LineBreak(start + line.visibleEnd(), start + line.nextStart());
    }

    @Deprecated
    public static double minimumFirstLineWidth(Text text, String content, int start) {
        return AuiTextLayout.layout(text, content.substring(start), Constraints.minContent(),
                DisplayOptions.ALL).lines().get(0).fitWidth();
    }

    public static boolean allowsSoftWrap(String whiteSpace) {
        return AuiTextLayout.whitespace(whiteSpace).wraps();
    }

    private static double resolveWrapWidth(Element element, Text text) {
        if (element == null || text == null) return 0;
        if (element instanceof AbstractText input && !input.isMultiline()) return 0;
        Style style = element.getRawComputedStyle();
        Double assignedWidth = Layout.assignedTextContentWidth(element);
        if (assignedWidth != null) return Math.max(0, assignedWidth);
        if (!Size.isNaturalMeasurementContext()
                && ("absolute".equals(style.position) || "fixed".equals(style.position))) {
            Size used = element.getLayout().size.get();
            if (used != null) {
                Box usedBox = Box.of(element);
                return Math.max(0, used.width() - usedBox.getBorderHorizontal() - usedBox.getPaddingHorizontal());
            }
        }
        CssLength widthLength = style.widthLength();
        Double explicitWidth = widthLength.numberValue();
        if (explicitWidth == null && Size.isNaturalMeasurementContext()
                && !Size.hasNaturalWidthConstraint(element)) {
            String display = style.display == null ? "block" : style.display.trim().toLowerCase(Locale.ROOT);
            if (!"inline".equals(display) && !"inline-block".equals(display)) {
                return 0;
            }
        }
        Box box = Box.of(element);
        double resolved;
        Double naturalContentWidth = Size.getNaturalContentWidthConstraint(element);
        if (naturalContentWidth != null) {
            // naturalAtContentWidth already supplies a content-box constraint.
            resolved = naturalContentWidth;
        } else if (explicitWidth != null) {
            resolved = widthLength.resolveOr(explicitWidth, Size.getScaleWidth(element));
            if (style.isBorderBox()) {
                resolved -= box.getBorderHorizontal() + box.getPaddingHorizontal();
            }
        } else {
            String display = style.display == null ? "block" : style.display.trim().toLowerCase(Locale.ROOT);
            if ("inline".equals(display) || "inline-block".equals(display)) return 0;
            resolved = Size.getScaleWidth(element)
                    - box.getMarginHorizontal()
                    - box.getBorderHorizontal()
                    - box.getPaddingHorizontal();
        }
        return Math.max(0, resolved);
    }

    private static double parseLetterSpacing(String raw) {
        if (raw == null || raw.isBlank()) return 0;
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (value.equals("normal") || value.equals("unset")) return 0;
        Double parsed = Size.tryResolveLength(raw, 16, Size.getRootFontSize());
        return parsed == null ? 0 : parsed;
    }

    @Deprecated
    public static String normalizeWhiteSpaceContent(String content, String whiteSpace) {
        if (content == null || content.isEmpty()) return "";
        if (content.indexOf(' ') < 0 && content.indexOf('\n') < 0 && content.indexOf('\r') < 0 && content.indexOf('\t') < 0) {
            return content;
        }
        return NormalizedText.content(content, AuiTextLayout.whitespace(whiteSpace));
    }

    public static int resolveLineClamp(Element element) {
        if (element == null) return 0;
        String raw = element.getComputedStyle().lineClamp;
        if (raw == null) return 0;
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty() || "none".equals(value) || "unset".equals(value)) return 0;
        int separator = value.indexOf(' ');
        if (separator >= 0) value = value.substring(0, separator);
        try {
            return Math.max(0, Integer.parseInt(value));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    /** @deprecated Read lines, original offsets and measurements from LayoutResult. */
    @Deprecated
    public record WrappedText(List<String> lines, int[] starts, double width, LayoutResult result) {
        public WrappedText(List<String> lines, int[] starts, double width) { this(lines, starts, width, null); }

        public WrappedText(LayoutResult result) {
            this(result.lines().stream().map(result::text).toList(),
                    result.lines().stream().mapToInt(line -> line.visibleStart()).toArray(),
                    result.measurement().width(), result);
        }

        public double height(double lineHeight) {
            return result == null ? Math.max(lineHeight, lines.size() * lineHeight) : result.measurement().height();
        }
    }
}
