package com.sighs.apricityui.layout;

import com.sighs.apricityui.dom.TextTransform;
import com.sighs.apricityui.parser.Color;
import com.sighs.apricityui.style.*;

import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.style.Style;
import com.sighs.apricityui.util.TextMetrics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class Layout {
    private static final int SPLIT_CACHE_LIMIT = 1024;
    private static final Map<String, List<String>> SPLIT_CACHE =
            Collections.synchronizedMap(new LinkedHashMap<>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<String>> eldest) {
                    return size() > SPLIT_CACHE_LIMIT;
                }
            });

    public static Double assignedTextContentWidth(Element element) {
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.assignedTextContentWidth(input.id);
    }

    public static double computeFlexTextAlignedX(Element element, Text text, double contentWidth, double lineWidth) {
        String align = text == null || text.textAlign == null ? "start" : TextMetrics.resolveLogicalTextAlign(text);
        if (element == null) {
            double space = contentWidth - lineWidth;
            return "center".equals(align) ? space / 2 : "right".equals(align) ? space : 0;
        }
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.textOffset(input.id, true, contentWidth - lineWidth, AuiLayoutBridge.alignment(align));
    }

    public static double computeFlexTextAlignedY(Element element, Text text, double contentHeight) {
        if (element == null || text == null) return 0;
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.textOffset(input.id, false, contentHeight - text.lineHeight, null);
    }

    public static List<DirectTextLayout> computeDirectTextLayouts(Element element) {
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.directTextLayouts(input.id).stream()
                .map(run -> new DirectTextLayout(AuiLayoutBridge.text(run.text()), Position.view(run.position()),
                        run.wrapped() == null ? null : new Text.WrappedText(run.wrapped().lines(), run.wrapped().starts(), run.wrapped().width())))
                .toList();
    }

    static Text directText(Element parent, String content) {
        String normalized = Text.normalizeWhiteSpaceContent(content, Text.getWhiteSpace(parent));
        if (normalized == null || normalized.isBlank()) return null;
        Text base = Text.of(parent);
        Text text = new Text();
        TextMetrics.copyTextForRun(base, text);
        text.color = base.color == null ? Color.BLACK : base.color;
        text.strokeColor = base.strokeColor == null ? Color.BLACK : base.strokeColor;
        text.content = TextTransform.apply(normalized, parent);
        text.flexDirect = true;
        return text;
    }

    /**
     * 按顶层空白切分 CSS 值，函数体（calc()/min() 等）内的空白不切分。
     * 包内各布局器的 paren-aware 分词统一走这里（Box/Grid 原各自实现了一份）。
     * 输入是样式表里的稳定字符串，布局阶段逐帧重复切分（JFR 归因约 42MB），缓存之。
     * 返回不可变列表，调用方不得修改。
     */
    public static List<String> splitTopLevelWhitespace(String value) {
        if (value == null || value.isBlank()) return List.of();
        List<String> cached = SPLIT_CACHE.get(value);
        if (cached != null) return cached;
        List<String> parts = splitTopLevelWhitespaceUncached(value);
        SPLIT_CACHE.put(value, parts);
        return parts;
    }

    private static List<String> splitTopLevelWhitespaceUncached(String value) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        int start = -1;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '(') depth++;
            else if (c == ')' && depth > 0) depth--;
            if (Character.isWhitespace(c) && depth == 0) {
                if (start >= 0) {
                    parts.add(value.substring(start, i));
                    start = -1;
                }
            } else if (start < 0) {
                start = i;
            }
        }
        if (start >= 0) parts.add(value.substring(start));
        return List.copyOf(parts);
    }

    public static Size computeContentSize(Element element) {
        var input = AuiLayoutBridge.input(element);
        return Size.view(input.bridge.tree.contentSize(input.id));
    }

    public static boolean isFlexDisplay(String display) {
        if (display == null) return false;
        String value = display.trim().toLowerCase();
        return "flex".equals(value) || "inline-flex".equals(value);
    }

    public static boolean isGridDisplay(String display) {
        if (display == null) return false;
        String value = display.trim().toLowerCase();
        return "grid".equals(value) || "inline-grid".equals(value);
    }

    /**
     * 按标签判定的替换元素：元素自带固有内容（图片/纹理/控件），CSS 2.1 §10.3.1
     * 的 "width/height 不适用于 non-replaced inline" 豁免对它不成立——默认
     * {@code display:inline} 时也必须按指定尺寸出盒。
     *
     * <p>尺寸解析（{@link Size#computeSize}）与普通流的原子行内/基线判定
     * （{@link NormalFlow}）共用这一份名单。两处各自维护时，{@code <texture>}
     * 与 {@code <sprite>} 就是这样同时漏掉的：默认 inline 被当成非替换行内元素，
     * width/height 被归零。</p>
     */
    public static boolean isReplacedElement(Element element) {
        if (element == null || element.tagName == null) return false;
        String tag = element.tagName.trim().toUpperCase(Locale.ROOT);
        return switch (tag) {
            case "IMG", "INPUT", "TEXTAREA", "SELECT", "CANVAS", "VIDEO", "AUDIO", "IFRAME", "BUTTON",
                 "TEXTURE", "SPRITE", "MODEL" -> true;
            default -> false;
        };
    }

    /**
     * 委托 {@link Style#isInFlow()}；保持 null 安全以兼容旧调用方。
     */
    public static boolean isInFlow(Style style) {
        if (style == null) return false;
        return style.isInFlow();
    }

    public record DirectTextLayout(Text text, Position position, Text.WrappedText wrapped) {
        public List<String> lines() {
            return wrapped == null ? List.of(text.content) : wrapped.lines();
        }

        public int[] lineStarts() {
            return wrapped == null ? new int[]{0} : wrapped.starts();
        }
    }
}
