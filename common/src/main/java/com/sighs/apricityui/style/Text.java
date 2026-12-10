package com.sighs.apricityui.style;

import com.sighs.apricityui.element.AbstractText;
import com.sighs.apricityui.element.Model;
import com.sighs.apricityui.element.Translation;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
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
import com.sighs.apricityui.init.Node;
import com.sighs.apricityui.dom.RenderElement;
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

    // 单码点行（wrapHardLine 逐字测量）按码点复用同一个 String 实例：
    // 免去每字一次的 String/[C]/[B] 分配（JFR 里该处约 409MB），并让 String.hashCode 只算一次。
    private static final int SINGLE_CODE_POINT_CACHE_SIZE = 0x10000;
    private static final String[] SINGLE_CODE_POINT_CACHE = new String[SINGLE_CODE_POINT_CACHE_SIZE];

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
        boolean textIndent;
        boolean letterSpacing;
    }

    public static Text of(Element element) {
        boolean naturalMeasurement = Size.isNaturalMeasurementContext();
        var storage = naturalMeasurement ? element.getRenderer().naturalText : element.getRenderer().text;
        Text cache = storage.get();
        if (cache != null) {
            if (naturalMeasurement) {
                cache.textIndent = getTextIndent(element);
                measureSize(element, cache);
            }
            return cache;
        }
        Text text = new Text();
        text.content = resolveElementTextContent(element);
        if (element.tagName.equals("INPUT")) text.content = element.value;
        if (element.tagName.equals("TEXTAREA")) text.content = element.value;
        text.content = TextTransform.apply(text.content, element);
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
        WrappedText wrapped = wrap(element, text);
        int lineClamp = resolveLineClamp(element);
        int measuredLines = lineClamp > 0 ? Math.min(lineClamp, wrapped.lines().size()) : wrapped.lines().size();
        Size measured = new Size(wrapped.width(), Math.max(text.lineHeight, measuredLines * text.lineHeight));
        text.size = measured;
        return measured;
    }

    private static String resolveElementTextContent(Element element) {
        if (element == null) return "";
        if (element instanceof Model) return "";
        if (element instanceof Translation translation) return translation.getTranslatedText();
        if (element.childNodes.isEmpty()) return element.innerText == null ? "" : element.innerText;
        StringBuilder builder = new StringBuilder();
        for (com.sighs.apricityui.init.Node child : element.childNodes) {
            if (child instanceof com.sighs.apricityui.dom.TextNode textNode) {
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
     * Half-leading is computed from the CSS font size (browser convention);
     * the ascent is the rendered ascent so scaled font modes stay consistent.
     */
    public static double renderedBaselineOffset(Text text) {
        if (text == null) return 0;
        double halfLeading = Math.max(0, (text.lineHeight - text.fontSize) / 2.0d);
        return halfLeading + renderedAscent(text);
    }


    public static double measureText(Element element, String content) {
        Text text = Text.of(element);
        text.content = content;
        return measureText(text);
    }

    public static double measureText(Text text) {
        if (text.content == null || text.content.isEmpty()) return 0;
        List<String> lines = splitLines(text.content);
        double maxLine = 0;
        for (String line : lines) {
            maxLine = Math.max(maxLine, measureLine(text, line));
        }
        return maxLine;
    }

    public static double measureLine(Text text, String line) {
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
                && java.util.Objects.equals(entry.fontFamily(), text.fontFamily)
                && entry.line().equals(line);
    }

    private static double measureLineUncached(Text text, String line) {
        if (text == null) return 0;
        if (line == null || line.isEmpty()) return 0;
        int glyphCount = line.codePointCount(0, line.length());
        double letterSpacingWidth = glyphCount > 0 ? text.letterSpacing * glyphCount : 0;

        if (text.fontFamily.equals("unset")) {
            return AuiServices.client().getDefaultFontWidth(line, text.isBold(), text.isOblique(), 0) * text.defaultFontScale() + text.strokeWidth * 2.0 + letterSpacingWidth;
        }

        int fontStyle = java.awt.Font.PLAIN;
        if (text.isBold()) fontStyle |= java.awt.Font.BOLD;
        if (text.isOblique()) fontStyle |= java.awt.Font.ITALIC;
        java.util.List<Font.FontRun> runs = Font.planFontRuns(text.fontFamily, fontStyle, Font.getBaseFontSize(), line);
        if (runs.isEmpty()) return 0;

        float currentSize = (float) text.renderedFontSize();
        float scale = currentSize / Font.getBaseFontSize();
        if (scale <= 0.0f || !Float.isFinite(scale)) {
            return letterSpacingWidth + text.strokeWidth * 2.0;
        }

        // Font runs are measured at the base size, so CSS letter spacing must be
        // supplied in the same coordinate space before the result is scaled.
        double baseLetterSpacing = text.letterSpacing / scale;
        double baseWidth = Font.measureFontRuns(runs, BROWSER_FONT_RENDER_CONTEXT, baseLetterSpacing, true);
        return baseWidth * scale + text.strokeWidth * 2.0;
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
        for (String token : com.sighs.apricityui.layout.Layout.splitTopLevelWhitespace(textDecoration.trim().toLowerCase(Locale.ROOT))) {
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

    public static WrappedText wrap(Element element) {
        return wrap(element, Text.of(element));
    }

    public static WrappedText wrap(Element element, Text text) {
        if (element == null || text == null) return wrap(text, 0);
        return wrapCachedInternal(element, text, resolveWrapWidth(element, text));
    }

    public record WrappedTextCache(int metricsHash, int contentHash, int contentLen, long wrapWidthBits, WrappedText wrapped) {
    }

    /**
     * 带 Element 级缓存的换行结果。
     * <p>
     * wrap 属于 CPU 重活（尤其是大段文本），且通常在多帧内稳定不变；因此缓存到 RenderElement 中，
     * 仅在文本内容/字体相关样式/可用宽度变化时失效。
     */
    public static WrappedText wrapCached(Element element, Text text) {
        if (element == null || text == null) return wrap(text, 0);
        double wrapWidth = resolveWrapWidth(element, text);
        return wrapCachedInternal(element, text, wrapWidth);
    }

    private static WrappedText wrapCachedInternal(Element element, Text text, double wrapWidth) {
        if (Size.isNaturalMeasurementContext()) {
            return wrap(text, wrapWidth);
        }
        long wrapWidthBits = Double.doubleToLongBits(wrapWidth);
        int metricsHash = wrapMetricsHash(text);
        String content = text.content == null ? "" : text.content;
        int contentHash = content.hashCode();
        int contentLen = content.length();

        WrappedTextCache cache = element.getRenderer().wrappedText.get();
        if (cache != null
                && cache.wrapWidthBits == wrapWidthBits
                && cache.metricsHash == metricsHash
                && cache.contentHash == contentHash
                && cache.contentLen == contentLen) {
            return cache.wrapped;
        }

        WrappedText wrapped = wrap(text, wrapWidth);
        element.getRenderer().wrappedText.set(new WrappedTextCache(metricsHash, contentHash, contentLen, wrapWidthBits, wrapped));
        return wrapped;
    }

    private static int wrapMetricsHash(Text text) {
        if (text == null) return 0;
        int h = 1;
        long fontRevision = Font.getMetricsRevision();
        h = 31 * h + (int) (fontRevision ^ (fontRevision >>> 32));
        h = 31 * h + (int) Math.round(text.fontSize * 1000);
        h = 31 * h + text.fontWeight;
        h = 31 * h + (text.oblique ? 1 : 0);
        h = 31 * h + (int) Math.round(text.strokeWidth * 1000);
        h = 31 * h + (text.fontFamily == null ? 0 : text.fontFamily.hashCode());
        h = 31 * h + (text.whiteSpace == null ? 0 : text.whiteSpace.hashCode());
        h = 31 * h + (text.wordBreak == null ? 0 : text.wordBreak.hashCode());
        h = 31 * h + (text.hyphenBreak ? 1 : 0);
        h = 31 * h + (text.direction == null ? 0 : text.direction.hashCode());
        h = 31 * h + (int) Math.round(text.textIndent * 1000);
        h = 31 * h + (int) Math.round(text.letterSpacing * 1000);
        h = 31 * h + (int) Math.round(text.lineHeight * 1000);
        return h;
    }

    public static double minContentWidth(Text text) {
        return minContentWrap(text).width();
    }

    private static WrappedText minContentWrap(Text text) {
        String content = text == null || text.content == null ? "" : text.content;
        List<String> lines = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        double width = 0;
        int base = 0;
        for (String line : splitLines(content)) {
            int start = 0;
            for (int i = 0; i < line.length();) {
                int cp = line.codePointAt(i), end = i + Character.charCount(cp);
                if (allowsSoftWrap(text.whiteSpace) && (isPreferredBreakChar(text, line.charAt(i)) || isBreakAllOpportunity(text, cp))) {
                    int finish = consumesBreakChar(text.whiteSpace, line.charAt(i)) ? i : end;
                    String segment = line.substring(start, finish);
                    if (!segment.isEmpty()) {
                        lines.add(segment);
                        starts.add(base + start);
                        width = Math.max(width, measureLine(text, segment));
                    }
                    start = end;
                }
                i = end;
            }
            if (start < line.length() || line.isEmpty()) {
                String segment = line.substring(start);
                lines.add(segment);
                starts.add(base + start);
                width = Math.max(width, measureLine(text, segment));
            }
            base += line.length() + 1;
        }
        if (lines.isEmpty()) {
            lines.add("");
            starts.add(0);
        }
        return new WrappedText(List.copyOf(lines), starts.stream().mapToInt(Integer::intValue).toArray(), width);
    }

    // Keep intrinsic and constrained measurement separate: flex layout alternates between them.
    private WrapMemo naturalWrapMemo;
    private WrapMemo constrainedWrapMemo;
    private WrapMemo minContentWrapMemo;

    private record WrapMemo(long fontRevision, double wrapWidth, String content, double fontSize,
                            int fontWeight, boolean oblique, double strokeWidth, String fontFamily,
                            String whiteSpace, String wordBreak, boolean hyphenBreak, String direction,
                            double textIndent, double letterSpacing, double lineHeight, WrappedText result) {
        WrapMemo(Text text, double width, WrappedText result, long revision) {
            this(revision, width, text.content, text.fontSize, text.fontWeight, text.oblique,
                    text.strokeWidth, text.fontFamily, text.whiteSpace, text.wordBreak, text.hyphenBreak,
                    text.direction, text.textIndent, text.letterSpacing, text.lineHeight, result);
        }

        boolean matches(Text text, double width) {
            return fontRevision == Font.getMetricsRevision() && wrapWidth == width
                    && fontSize == text.fontSize && fontWeight == text.fontWeight && oblique == text.oblique
                    && strokeWidth == text.strokeWidth && hyphenBreak == text.hyphenBreak
                    && textIndent == text.textIndent && letterSpacing == text.letterSpacing && lineHeight == text.lineHeight
                    && java.util.Objects.equals(content, text.content)
                    && java.util.Objects.equals(fontFamily, text.fontFamily)
                    && java.util.Objects.equals(whiteSpace, text.whiteSpace)
                    && java.util.Objects.equals(wordBreak, text.wordBreak)
                    && java.util.Objects.equals(direction, text.direction);
        }
    }

    public static WrappedText wrap(Text text, double wrapWidth) {
        if (text == null || (text.content != null && text.content.length() > 8192)) return wrapUncached(text, wrapWidth);
        boolean minContent = Size.isMinContentMeasurementContext();
        boolean natural = Size.isNaturalMeasurementContext();
        WrapMemo memo = minContent ? text.minContentWrapMemo : natural ? text.naturalWrapMemo : text.constrainedWrapMemo;
        if (memo != null && memo.matches(text, wrapWidth)) return memo.result;
        long revision = Font.getMetricsRevision();
        WrappedText result = wrapUncached(text, wrapWidth);
        memo = new WrapMemo(text, wrapWidth, result, revision);
        if (minContent) text.minContentWrapMemo = memo;
        else if (natural) text.naturalWrapMemo = memo;
        else text.constrainedWrapMemo = memo;
        return result;
    }

    private static WrappedText wrapUncached(Text text, double wrapWidth) {
        if (Size.isMinContentMeasurementContext()) return minContentWrap(text);
        String content = text == null || text.content == null ? "" : text.content;
        List<String> hardLines = splitLines(content);
        List<String> lines = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        double maxWidth = 0;
        boolean allowsSoftWrap = allowsSoftWrap(text == null ? null : text.whiteSpace) && wrapWidth > 0;
        int cursor = 0;

        for (String hardLine : hardLines) {
            if (!allowsSoftWrap) {
                lines.add(hardLine);
                starts.add(cursor);
                maxWidth = Math.max(maxWidth, measureLine(text, hardLine));
            } else {
                wrapHardLine(text, hardLine, cursor, wrapWidth, lines, starts);
            }
            cursor += hardLine.length() + 1;
        }

        if (lines.isEmpty()) {
            lines.add("");
            starts.add(0);
        }
        for (int i = 0; i < lines.size(); i++) {
            maxWidth = Math.max(maxWidth, measureLine(text, lines.get(i)));
        }
        if (wrapWidth > 0 && allowsSoftWrap(text == null ? null : text.whiteSpace)) {
            maxWidth = Math.min(maxWidth, wrapWidth);
        }

        int[] startArray = new int[starts.size()];
        for (int i = 0; i < starts.size(); i++) startArray[i] = starts.get(i);
        return new WrappedText(lines, startArray, maxWidth);
    }

    private static void wrapHardLine(Text text, String hardLine, int baseIndex, double wrapWidth,
                                     List<String> lines, List<Integer> starts) {
        if (hardLine.isEmpty()) {
            lines.add("");
            starts.add(baseIndex);
            return;
        }

        int lineStart = 0;
        while (lineStart < hardLine.length()) {
            double width = 0;
            int lineEnd = lineStart;
            int lastBreak = -1;
            boolean firstGlyph = true;

            while (lineEnd < hardLine.length()) {
                int codePoint = hardLine.codePointAt(lineEnd);
                int charCount = Character.charCount(codePoint);
                char c = hardLine.charAt(lineEnd);
                // 逐字测量走组相联行宽缓存：命中零分配，重复字形直接返回同一宽度。
                double charWidth = measureLine(text, singleCodePointString(codePoint));
                if (!firstGlyph && width + charWidth > wrapWidth) break;
                width += charWidth;
                if (isPreferredBreakChar(text, c) || isBreakAllOpportunity(text, codePoint)) {
                    lastBreak = lineEnd;
                }
                lineEnd += charCount;
                firstGlyph = false;
            }

            if (lineEnd >= hardLine.length()) {
                lines.add(hardLine.substring(lineStart));
                starts.add(baseIndex + lineStart);
                return;
            }

            if (lineEnd == lineStart) {
                lineEnd += Character.charCount(hardLine.codePointAt(lineStart));
            }

            if (lastBreak >= lineStart && consumesBreakChar(text == null ? null : text.whiteSpace, hardLine.charAt(lastBreak))) {
                lines.add(hardLine.substring(lineStart, lastBreak));
                starts.add(baseIndex + lineStart);
                lineStart = lastBreak + 1;
                continue;
            }

            // word-break: keep-all 按标准禁止 CJK 字符间换行；无其他换行机会时允许溢出，
            // 而不是 emergency break（这与缺少 overflow-wrap 的默认行为一致）。
            if (text != null && "keep-all".equals(text.wordBreak) && lastBreak < lineStart) {
                lines.add(hardLine.substring(lineStart));
                starts.add(baseIndex + lineStart);
                return;
            }

            int resolvedEnd = lastBreak >= lineStart ? lastBreak + 1 : lineEnd;
            lines.add(hardLine.substring(lineStart, resolvedEnd));
            starts.add(baseIndex + lineStart);
            lineStart = resolvedEnd;
        }

    }

    public record LineBreak(int end, int next) {}

    /** Measures one fragment when successive lines have different available widths. */
    public static LineBreak firstLine(Text text, String content, int start, double available) {
        int position = start;
        int lastBreak = -1;
        double width = 0;
        boolean softWrap = allowsSoftWrap(text.whiteSpace) && Double.isFinite(available);
        while (position < content.length()) {
            int codePoint = content.codePointAt(position);
            if (codePoint == '\n') return new LineBreak(position, position + 1);
            int next = position + Character.charCount(codePoint);
            if (softWrap) {
                width += measureLine(text, singleCodePointString(codePoint));
                boolean consumes = consumesBreakChar(text.whiteSpace, (char) codePoint);
                if (width > available && consumes && position > start) return new LineBreak(position, next);
                if (width > available && lastBreak > start) {
                    int end = lastBreak;
                    if (consumesBreakChar(text.whiteSpace, content.charAt(end - 1))) end--;
                    return new LineBreak(end, lastBreak);
                }
                if (isPreferredBreakChar(text, (char) codePoint) || isBreakAllOpportunity(text, codePoint)) {
                    lastBreak = next;
                    if (width > available) return new LineBreak(consumes ? position : next, next);
                }
            }
            position = next;
        }
        return new LineBreak(position, position);
    }

    public static double minimumFirstLineWidth(Text text, String content, int start) {
        int end = start;
        boolean wrap = allowsSoftWrap(text.whiteSpace);
        while (end < content.length()) {
            int codePoint = content.codePointAt(end);
            if (codePoint == '\n' || wrap && consumesBreakChar(text.whiteSpace, (char) codePoint) && end > start) break;
            end += Character.charCount(codePoint);
            if (wrap && (isPreferredBreakChar(text, (char) codePoint) || isBreakAllOpportunity(text, codePoint)) && end > start + 1) break;
            if (wrap && isBreakAllOpportunity(text, codePoint)) break;
        }
        return measureLine(text, content.substring(start, end));
    }

    private static boolean isPreferredBreakChar(Text text, char c) {
        String whiteSpace = text == null ? "normal" : text.whiteSpace;
        String wordBreak = text == null ? "normal" : text.wordBreak;
        boolean collapsesSpaces = "normal".equals(whiteSpace) || "pre-line".equals(whiteSpace);
        boolean whitespaceBreak = collapsesSpaces ? c == ' ' : c == ' ' || c == '\t';
        // CSS normal line breaking permits a break after a visible hyphen.  Keep
        // the character on the preceding line; unlike a collapsed space it is
        // part of the rendered text.
        boolean allowsHyphenBreak = text == null || text.hyphenBreak;
        return whitespaceBreak || (allowsHyphenBreak && isHyphenBreakOpportunity(c))
                || isCjkBreakOpportunity(wordBreak, c);
    }

    private static boolean isCjkBreakOpportunity(String wordBreak, char c) {
        if (!isCjkCodePoint(c)) return false;
        // normal / break-all \u5141\u8bb8 CJK \u5b57\u7b26\u95f4\u6362\u884c\uff1bkeep-all \u7981\u6b62\u3002
        return !"keep-all".equals(wordBreak);
    }

    private static boolean isBreakAllOpportunity(Text text, int codePoint) {
        if (text == null || !"break-all".equals(text.wordBreak)) return false;
        // break-all \u8ba9\u975e CJK \u6587\u672c\u4e5f\u80fd\u5728\u4efb\u610f\u5b57\u7b26\u95f4\u6362\u884c\uff1bCJK \u5728 normal \u4e0b\u5df2\u6709\u8be5\u80fd\u529b\u3002
        return !isCjkCodePoint(codePoint);
    }

    private static boolean isCjkCodePoint(int codePoint) {
        Character.UnicodeBlock block = Character.UnicodeBlock.of(codePoint);
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B
                || block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
                || block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS_SUPPLEMENT
                || block == Character.UnicodeBlock.HIRAGANA
                || block == Character.UnicodeBlock.KATAKANA
                || block == Character.UnicodeBlock.KATAKANA_PHONETIC_EXTENSIONS
                || block == Character.UnicodeBlock.HANGUL_SYLLABLES
                || block == Character.UnicodeBlock.HANGUL_JAMO
                || block == Character.UnicodeBlock.HANGUL_JAMO_EXTENDED_A
                || block == Character.UnicodeBlock.HANGUL_JAMO_EXTENDED_B
                || block == Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO
                || block == Character.UnicodeBlock.BOPOMOFO
                || block == Character.UnicodeBlock.BOPOMOFO_EXTENDED;
    }

    private static boolean isHyphenBreakOpportunity(char c) {
        // U+2011 is a non-breaking hyphen and must deliberately stay excluded.
        return c == '-' || c == '\u2010';
    }

    private static boolean consumesBreakChar(String whiteSpace, char c) {
        String value = whiteSpace == null ? "normal" : whiteSpace;
        if ("normal".equals(value) || "pre-line".equals(value)) return c == ' ';
        return false;
    }

    public static boolean allowsSoftWrap(String whiteSpace) {
        String value = whiteSpace == null ? "normal" : whiteSpace;
        return switch (value) {
            case "normal", "pre-wrap", "pre-line", "break-spaces" -> true;
            default -> false;
        };
    }

    private static double resolveWrapWidth(Element element, Text text) {
        if (element == null || text == null || !allowsSoftWrap(text.whiteSpace)) return 0;
        if (element instanceof AbstractText input && !input.isMultiline()) return 0;
        Style style = element.getRawComputedStyle();
        Double assignedWidth = com.sighs.apricityui.layout.Layout.assignedTextContentWidth(element);
        if (assignedWidth != null) return Math.max(0, assignedWidth - Math.abs(text.textIndent));
        if (!Size.isNaturalMeasurementContext()
                && ("absolute".equals(style.position) || "fixed".equals(style.position))) {
            Size used = element.getLayout().size.get();
            if (used != null) {
                Box usedBox = Box.of(element);
                return Math.max(0, used.width() - usedBox.getBorderHorizontal() - usedBox.getPaddingHorizontal()
                        - Math.abs(text.textIndent));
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
        if (Math.abs(text.textIndent) > 1e-4) {
            resolved -= Math.abs(text.textIndent);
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

    public static String normalizeWhiteSpaceContent(String content, String whiteSpace) {
        if (content == null || content.isEmpty()) return "";
        String value = whiteSpace == null ? "normal" : whiteSpace;
        return switch (value) {
            case "pre", "pre-wrap", "break-spaces" -> content.replace("\r\n", "\n").replace('\r', '\n');
            case "pre-line" -> collapseSpacesPreserveNewlines(content);
            case "nowrap", "normal" -> collapseToSingleLine(content);
            default -> collapseToSingleLine(content);
        };
    }

    private static String collapseToSingleLine(String content) {
        // 快路径：无可折叠字符（换行/制表/连续空格/首尾空格）时原样返回，
        // 绝大多数文本节点落在这里，避免 StringBuilder + 底层数组分配
        // （JFR 里 collapseToSingleLine 归因约 78MB）。
        int len = content.length();
        boolean simple = len > 0 && content.charAt(0) != ' ' && content.charAt(len - 1) != ' ';
        for (int i = 0; simple && i < len; i++) {
            char c = content.charAt(i);
            if (c == '\r' || c == '\n' || isCollapsibleSpace(c)) {
                if (c != ' ') simple = false;
                else if (content.charAt(i + 1) == ' ') simple = false;
            }
        }
        if (simple) return content;
        StringBuilder sb = new StringBuilder(content.length());
        boolean pendingSpace = false;
        boolean emitted = false;
        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (c == '\r') {
                if (i + 1 < content.length() && content.charAt(i + 1) == '\n') i++;
                pendingSpace = true;
                continue;
            }
            if (c == '\n' || isCollapsibleSpace(c)) {
                pendingSpace = true;
                continue;
            }
            if (pendingSpace && emitted) {
                sb.append(' ');
            }
            sb.append(c);
            pendingSpace = false;
            emitted = true;
        }
        return sb.toString();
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

    private static String collapseSpacesPreserveNewlines(String content) {
        StringBuilder sb = new StringBuilder(content.length());
        StringBuilder line = new StringBuilder();
        for (int i = 0; i <= content.length(); i++) {
            boolean end = i >= content.length();
            char c = end ? '\n' : content.charAt(i);
            if (c == '\r') {
                if (i + 1 < content.length() && content.charAt(i + 1) == '\n') i++;
                appendCollapsedLine(sb, line);
                line.setLength(0);
                if (!end) sb.append('\n');
                continue;
            }
            if (c == '\n') {
                appendCollapsedLine(sb, line);
                line.setLength(0);
                if (!end) sb.append('\n');
                continue;
            }
            line.append(c);
        }
        return sb.toString();
    }

    private static void appendCollapsedLine(StringBuilder target, CharSequence line) {
        boolean pendingSpace = false;
        boolean emitted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (isCollapsibleSpace(c)) {
                pendingSpace = true;
                continue;
            }
            if (pendingSpace && emitted) {
                target.append(' ');
            }
            target.append(c);
            pendingSpace = false;
            emitted = true;
        }
    }

    private static boolean isCollapsibleSpace(char c) {
        return c == ' ' || c == '\t' || c == '\u000B' || c == '\f';
    }

    /**
     * 与 {@code new String(Character.toChars(codePoint))} 内容完全一致，
     * 但 BMP 内的码点复用同一个 String 实例（渲染/布局线程上重复测量同一批字形）。
     */
    private static String singleCodePointString(int codePoint) {
        if (codePoint >= 0 && codePoint < SINGLE_CODE_POINT_CACHE_SIZE) {
            String cached = SINGLE_CODE_POINT_CACHE[codePoint];
            if (cached == null) {
                cached = new String(Character.toChars(codePoint));
                SINGLE_CODE_POINT_CACHE[codePoint] = cached;
            }
            return cached;
        }
        return new String(Character.toChars(codePoint));
    }

    public record WrappedText(List<String> lines, int[] starts, double width) {
        public double height(double lineHeight) {
            return Math.max(lineHeight, lines.size() * lineHeight);
        }
    }
}
