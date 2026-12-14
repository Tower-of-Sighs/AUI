package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.parser.CSS;
import com.sighs.apricityui.spi.AuiServices;
import java.util.Objects;
import com.sighs.apricityui.style.Text;
import com.sighs.apricityui.viewport.ApricityViewport;

public record Size(double width, double height) {
    public static final double DEFAULT_LINE_HEIGHT = 16;
    public static final Size ZERO = new Size(0, 0);
    // 长度解析/求值的唯一实现来源已搬到 CssLength：本类只做委托，
    // 保证新类型与旧 API 行为等价（同一份代码路径）。
    private static volatile Size viewportOverride;
    private static volatile Double rootFontOverride;

    public static Size getWindowSize() {
        Size override = viewportOverride;
        if (override != null) return override;
        Document context = Document.getContextDocument();
        if (context != null && context.isActive()) {
            ApricityViewport viewport = context.getViewport();
            return new Size(viewport.layoutWidth(), viewport.layoutHeight());
        }
        String widthOverride = System.getProperty("aui.test.viewport.width");
        String heightOverride = System.getProperty("aui.test.viewport.height");
        if (widthOverride != null || heightOverride != null) {
            Double parsedWidth = parseNumber(widthOverride);
            Double parsedHeight = parseNumber(heightOverride);
            double width = parsedWidth == null ? 1920 : parsedWidth;
            double height = parsedHeight == null ? 1080 : parsedHeight;
            return new Size(width, height);
        }
        try {
            return AuiServices.client().getWindowSize();
        } catch (NoClassDefFoundError | Exception ignored) {
            return new Size(1920, 1080);
        }
    }

    /**
     * Returns the deterministic viewport used when no Minecraft client window exists.
     * Unlike {@link #getWindowSize()}, this deliberately ignores the active document
     * context so one headless document cannot leak its viewport into another test.
     */
    public static Size getHeadlessWindowSize() {
        Size override = viewportOverride;
        if (override != null) return override;

        String widthOverride = System.getProperty("aui.test.viewport.width");
        String heightOverride = System.getProperty("aui.test.viewport.height");
        if (widthOverride != null || heightOverride != null) {
            Double parsedWidth = parseNumber(widthOverride);
            Double parsedHeight = parseNumber(heightOverride);
            return new Size(parsedWidth == null ? 1920 : parsedWidth,
                    parsedHeight == null ? 1080 : parsedHeight);
        }
        return new Size(1920, 1080);
    }

    public static double getWindowWidth() {
        Size override = viewportOverride;
        if (override != null) {
            return override.width;
        }
        Document context = Document.getContextDocument();
        if (context != null && context.isActive()) {
            return context.getViewport().layoutWidth();
        }
        String widthOverride = System.getProperty("aui.test.viewport.width");
        if (widthOverride != null) {
            Double parsedWidth = parseNumber(widthOverride);
            return parsedWidth == null ? 1920 : parsedWidth;
        }
        try {
            return AuiServices.client().getWindowSize().width();
        } catch (NoClassDefFoundError | Exception ignored) {
            return 1920;
        }
    }

    public static double getWindowHeight() {
        Size override = viewportOverride;
        if (override != null) {
            return override.height;
        }
        Document context = Document.getContextDocument();
        if (context != null && context.isActive()) {
            return context.getViewport().layoutHeight();
        }
        String heightOverride = System.getProperty("aui.test.viewport.height");
        if (heightOverride != null) {
            Double parsedHeight = parseNumber(heightOverride);
            return parsedHeight == null ? 1080 : parsedHeight;
        }
        try {
            return AuiServices.client().getWindowSize().height();
        } catch (NoClassDefFoundError | Exception ignored) {
            return 1080;
        }
    }

    public static void setViewportOverride(double width, double height) {
        viewportOverride = new Size(Math.max(0, width), Math.max(0, height));
    }

    public static void clearViewportOverride() {
        viewportOverride = null;
    }

    public static void setRootFontOverride(Double rootFontSize) {
        if (rootFontSize == null || rootFontSize <= 0) {
            rootFontOverride = null;
            return;
        }
        rootFontOverride = rootFontSize;
    }

    public static void clearRootFontOverride() {
        rootFontOverride = null;
    }

    public static int parse(String str) {
        if (str == null || str.isBlank()) return -1;
        Double number = parseNumber(str);
        if (number == null) return -1;
        return (int) Math.round(number);
    }

    public static Double parseNumber(String str) {
        return CssLength.parseNumber(str);
    }

    public static boolean isPercent(String value) {
        return CssLength.isPercent(value);
    }

    public static double resolveLength(String value, double percentBasis, double fallback) {
        return CssLength.parse(value).resolveOr(fallback, percentBasis);
    }

    public static Double tryResolveLength(String value, double percentBasis) {
        return CssLength.parse(value).resolve(percentBasis);
    }

    public static Double tryResolveLength(String value, double percentBasis, double emBasis) {
        return CssLength.parse(value).resolve(percentBasis, emBasis);
    }

    static Size view(com.sighs.apricitylayout.api.geometry.Size value) {
        if (value == null) return null;
        return value == com.sighs.apricitylayout.api.geometry.Size.ZERO ? ZERO : new Size(value.width(), value.height());
    }

    com.sighs.apricitylayout.api.geometry.Size core() {
        return new com.sighs.apricitylayout.api.geometry.Size(width, height);
    }

    public static Size of(Element element) {
        Size cached = element.getLayout().size.get();
        if (cached != null) return cached;
        var input = AuiLayoutBridge.input(element);
        var measured = input.bridge.tree.resolveSize(input.id);
        Size published = element.getLayout().size.get();
        return published == null ? view(measured) : published;
    }

    public static Size box(Element element) { return Box.of(element).size(); }
    public static boolean isNaturalMeasurementContext() { return MeasurementScope.isNatural(); }
    public static boolean isMinContentMeasurementContext() { return MeasurementScope.isMinContent(); }

    public static Size minContent(Element element) {
        var input = AuiLayoutBridge.input(element);
        return input.measurement(input.bridge.tree.minContent(input.id), true);
    }

    public static Size natural(Element element) {
        var input = AuiLayoutBridge.input(element);
        return input.measurement(input.bridge.tree.natural(input.id), false);
    }

    public static Size naturalAtContentWidth(Element element, double width) {
        var input = AuiLayoutBridge.input(element);
        return view(input.bridge.tree.naturalAtContentWidth(input.id, width));
    }

    public static Size unconstrainedNatural(Element element, boolean minimum) {
        var input = AuiLayoutBridge.input(element);
        return view(input.bridge.tree.unconstrainedNatural(input.id, minimum));
    }

    public static Double getNaturalContentWidthConstraint(Element element) {
        if (element == null) return null;
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.naturalContentWidthConstraint(input.id);
    }

    public static Double getNaturalMeasurementWidthContext(Element element) {
        if (element == null) return null;
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.naturalMeasurementWidthContext(input.id);
    }

    public static boolean hasNaturalWidthConstraint(Element element) {
        if (element == null) return false;
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.hasNaturalWidthConstraint(input.id);
    }

    public static double getScaleWidth(Element element) {
        if (element == null) return getWindowWidth();
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.scaleWidth(input.id);
    }

    public static double getScaleHeight(Element element) {
        if (element == null) return getWindowHeight();
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.scaleHeight(input.id);
    }

    public static Double getCachedContainingBlockPaddingBoxWidth(Element element) {
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.cachedContainingBlockPaddingBoxWidth(input.id);
    }

    public static Double getCachedContainingBlockPaddingBoxHeight(Element element) {
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.cachedContainingBlockPaddingBoxHeight(input.id);
    }

    public static double lerp(double current, double target) {
        return current + (target - current) * 0.2;
    }

    public static double getRootFontSize() {
        return getRootFontSize(Document.getContextDocument());
    }

    public static double getRootFontSize(Document preferredDocument) {
        if (preferredDocument != null) {
            Double parsed = resolveDocumentRootFontSize(preferredDocument);
            if (parsed != null && parsed > 0) {
                return parsed;
            }
            return Text.DEFAULT_FONT_SIZE;
        }
        Double override = rootFontOverride;
        if (override != null && override > 0) {
            return override;
        }
        for (Document document : Document.getAll()) {
            if (document == null || !document.isActive()) continue;
            Double parsed = resolveDocumentRootFontSize(document);
            if (parsed != null && parsed > 0) {
                return parsed;
            }
        }
        return 16d;
    }

    private static Double resolveDocumentRootFontSize(Document document) {
        if (document == null || document.documentElement == null) return null;
        double defaultFontSize = Text.DEFAULT_FONT_SIZE;
        document.documentElement.getComputedStyle();
        String fontSize = document.documentElement.getInlineStylePropertyValue("font-size");
        if (fontSize == null || fontSize.isBlank() || fontSize.equals("unset")) {
            CSS.Declaration declared = document.documentElement.cssCache.get("font-size");
            fontSize = declared == null ? null : declared.value();
        }
        if (fontSize == null || fontSize.equals("unset")) {
            CSS.Declaration declared = document.documentElement.cssCache.get("fontSize");
            fontSize = declared == null ? null : declared.value();
        }
        LayoutState state = document.documentElement.getLayout();
        double width = getWindowWidth(), height = getWindowHeight();
        if (state.rootFontMemoValid && Objects.equals(fontSize, state.rootFontMemoDeclaration)
                && state.rootFontMemoWidth == width && state.rootFontMemoHeight == height) {
            return state.rootFontMemoValue;
        }
        Double resolved = tryResolveLength(fontSize, defaultFontSize, defaultFontSize);
        state.rootFontMemoDeclaration = fontSize;
        state.rootFontMemoWidth = width;
        state.rootFontMemoHeight = height;
        state.rootFontMemoValue = resolved;
        state.rootFontMemoValid = true;
        return resolved;
    }

    static Double parseAspectRatio(String raw) {
        return CssLength.parseAspectRatio(raw);
    }

    public static double measureText(Element element, String text) {
        if (text == null || text.isEmpty()) return 0;
        Text base = Text.of(element);
        Text measuring = new Text();
        measuring.fontSize = base.fontSize;
        measuring.fontWeight = base.fontWeight;
        measuring.oblique = base.oblique;
        measuring.strokeWidth = base.strokeWidth;
        measuring.strokeColor = base.strokeColor;
        measuring.color = base.color;
        measuring.fontFamily = base.fontFamily;
        measuring.lineHeight = base.lineHeight;
        measuring.direction = base.direction;
        measuring.textAlign = base.textAlign;
        measuring.verticalAlign = base.verticalAlign;
        measuring.whiteSpace = base.whiteSpace;
        measuring.wordBreak = base.wordBreak;
        measuring.overflowWrap = base.overflowWrap;
        measuring.hyphenBreak = base.hyphenBreak;
        measuring.textIndent = 0;
        measuring.letterSpacing = base.letterSpacing;
        measuring.content = text;
        return Text.measureText(measuring);
    }

    public Size add(Size size) {
        return new Size(width + size.width, height + size.height);
    }
}

