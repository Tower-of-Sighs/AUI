package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.geometry.BoxMetrics;
import com.sighs.apricityui.style.*;

import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.style.Style;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;

import com.sighs.apricityui.parser.Color;
import com.sighs.apricityui.parser.Gradient;
import com.sighs.apricityui.style.Background;
import com.sighs.apricityui.style.Transition;
import com.sighs.apricityui.parser.CSS;

public class Box {
    public static final List<String> SIDE = List.of("top", "bottom", "left", "right");
    public static final String BOX_SIZING_CONTENT_BOX = "content-box";
    public static final String BOX_SIZING_BORDER_BOX = "border-box";
    /**
     * 1-4 值简写展开映射：索引 = 数量-1，值 = 输出位 [TL,TR,BR,BL] 各取源 token 的下标。
     * 1=全同，2=[TL,TR,TL,TR]，3=[TL,TR,BR,TR]，4=[TL,TR,BR,BL]。
     */
    private static final int[][] FOUR_SIDE_MAP = {
            {0, 0, 0, 0},
            {0, 1, 0, 1},
            {0, 1, 2, 1},
            {0, 1, 2, 3},
    };
    public final List<Shadow> shadows = new ArrayList<>();
    // 每角两个分量（水平/垂直）的原始 token，支持 px/%、calc/min/max/clamp。
    // 百分比与 calc 按 border-box 尺寸解析（CSS Backgrounds 3 §4.1）。
    private final String[] borderRadiusH = {"0", "0", "0", "0"};
    private final String[] borderRadiusV = {"0", "0", "0", "0"};
    public Shadow shadow = null;
    public BorderImage borderImage = null;
    /**
     * CSS outline 的解析结果；{@link Outline#NONE} 表示不画。
     */
    public Outline outline = Outline.NONE;
    public Element element;
    private SideBorder borderTop = SideBorder.getDefault();
    private SideBorder borderRight = SideBorder.getDefault();
    private SideBorder borderBottom = SideBorder.getDefault();
    private SideBorder borderLeft = SideBorder.getDefault();
    // Only cache AUI value objects. AL owns the geometry and its invalidation.
    private BoxMetrics viewsFor;
    private Size outerView, rawInnerView, innerView;

    public Box() {
    }

    /**
     * 样式上下文里的 currentColor 取值；unset 或无样式时回落到 UA 默认文字色黑。
     */
    private static int currentColorOf(Style style) {
        return Color.resolveCurrentColor(style == null ? null : style.color, Color.DEFAULT_CURRENT_COLOR);
    }

    private static boolean valid(String s) {
        return !s.equals("unset");
    }

    public static Box of(Element element) {
        Box cache = element.getLayout().box.get();
        if (cache != null) return cache;

        Box resultBox = new Box();
        resultBox.element = element;
        Style style = element.getComputedStyle();

        if (valid(style.border)) resultBox.applyBorderAll(style.border);
        if (valid(style.borderTop)) resultBox.applyBorder("top", style.borderTop);
        if (valid(style.borderBottom)) resultBox.applyBorder("bottom", style.borderBottom);
        if (valid(style.borderLeft)) resultBox.applyBorder("left", style.borderLeft);
        if (valid(style.borderRight)) resultBox.applyBorder("right", style.borderRight);

        String radiusStr = style.borderRadius;
        if (!radiusStr.equals("unset")) {
            parseBorderRadius(radiusStr, resultBox.borderRadiusH, resultBox.borderRadiusV);
        }

        resultBox.shadows.clear();
        resultBox.shadows.addAll(parseShadowList(style.boxShadow));
        resultBox.shadow = resultBox.shadows.isEmpty() ? Shadow.getDefault() : resultBox.shadows.get(0);
        resultBox.borderImage = parseBorderImage(style);
        if (resultBox.borderImage != null && isZero(resultBox.borderImage.width)) {
            resultBox.borderImage.width = new int[]{
                    (int) resultBox.getBorderTop(),
                    (int) resultBox.getBorderRight(),
                    (int) resultBox.getBorderBottom(),
                    (int) resultBox.getBorderLeft()
            };
        }

        resultBox.outline = parseOutline(style);

        element.getLayout().box.set(resultBox);
        return resultBox;
    }

    private static boolean isZero(int[] arr) {
        if (arr == null) return true;
        for (int i : arr) if (i > 0) return false;
        return true;
    }

    public static String normalizeBoxSizing(String raw) {
        if (raw == null) return BOX_SIZING_CONTENT_BOX;
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (BOX_SIZING_BORDER_BOX.equals(value)) return BOX_SIZING_BORDER_BOX;
        return BOX_SIZING_CONTENT_BOX;
    }

    /**
     * 1-4 值简写展开为 [TL,TR,BR,BL]；数量不在 [1,4] 时整体填 zero。
     */
    private static <T> T[] expandFourSideShorthand(List<T> values, IntFunction<T[]> allocator, T zero) {
        T[] out = allocator.apply(4);
        int count = values.size();
        if (count < 1 || count > 4) {
            Arrays.fill(out, zero);
            return out;
        }
        int[] map = FOUR_SIDE_MAP[count - 1];
        for (int i = 0; i < 4; i++) out[i] = values.get(map[i]);
        return out;
    }

    private static String normalizeSide(String side) {
        return side == null ? "" : side.trim().toLowerCase(Locale.ROOT);
    }

    public static SideBorder parseSideBorder(String string) {
        return parseSideBorder(string, Color.DEFAULT_CURRENT_COLOR);
    }

    /**
     * border 颜色支持 {@code currentColor}，按调用方提供的元素文字色解析
     * （CSS Color 4 §currentcolor）。
     */
    public static SideBorder parseSideBorder(String string, int currentColor) {
        String[] res = splitWhitespace(string, 3);
        if (res.length != 3) return SideBorder.getDefault();
        Double width = Size.parseNumber(res[0]);
        if (width == null) return SideBorder.getDefault();
        return new SideBorder(Math.max(0, width), res[1], new Color(Color.parse(res[2], currentColor)));
    }

    /**
     * CSS outline：画在边框盒外侧，可被 outline-offset 推开，不参与布局、不进盒模型。
     *
     * <p>线型与 border 同样不分：只有 {@code none}/{@code hidden}（以及识别不了的取值）不画，
     * 其余（solid/dashed/dotted/double/groove/ridge/inset/outset/auto）一律按实线画。宽度关键字
     * thin/medium/thick 按浏览器取 1/3/5px——border-width 不支持关键字，这里支持是因为
     * {@code outline-style} 的初始值是中宽，{@code outline: solid} 这种写法必须能画出东西。
     * 颜色缺省（{@code auto}/{@code currentColor}）取元素自身的 {@code color}：outline-color 的
     * 初始值就是 currentColor，焦点框跟着文字颜色；border 的 currentColor 仍解析为黑，两者不同。</p>
     */
    public static Outline parseOutline(Style style) {
        if (style == null || !isOutlineLineVisible(style.outlineStyle)) return Outline.NONE;
        double width = resolveOutlineWidth(style.outlineWidth);
        if (width <= 0) return Outline.NONE;
        return new Outline(width, resolveOutlineColor(style), Size.resolveLength(style.outlineOffset, 0, 0));
    }

    private static boolean isOutlineLineVisible(String raw) {
        if (raw == null) return false;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "solid", "dashed", "dotted", "double", "groove", "ridge", "inset", "outset", "auto" -> true;
            default -> false;
        };
    }

    private static double resolveOutlineWidth(String raw) {
        if (raw == null || raw.isBlank()) return 0;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "thin" -> 1;
            case "medium" -> 3;
            case "thick" -> 5;
            default -> Math.max(0, Size.resolveLength(raw, 0, 0));
        };
    }

    /**
     * outline-color 的 auto/currentColor 回落到元素自身的 color（缺失时按 UA 默认黑）。
     */
    private static int resolveOutlineColor(Style style) {
        String raw = style.outlineColor;
        if (raw != null && !raw.isBlank()) {
            String value = raw.trim();
            if (!"auto".equalsIgnoreCase(value) && !"currentcolor".equalsIgnoreCase(value)) {
                return Color.parse(value);
            }
        }
        String color = style.color;
        return color == null || color.isBlank() ? 0xFF000000 : Color.parse(color);
    }

    public static Shadow parseShadow(String string) {
        List<Shadow> parsed = parseShadowList(string);
        return parsed.isEmpty() ? Shadow.getDefault() : parsed.get(0);
    }

    public static List<Shadow> parseShadowList(String string) {
        List<Shadow> result = new ArrayList<>();
        if (string == null || string.isBlank() || "unset".equals(string) || "none".equals(string)) {
            return result;
        }

        for (String shadowToken : Background.splitTopLevelComma(string)) {
            String[] res = splitWhitespace(shadowToken, 8);
            if (res.length < 2) continue;

            boolean inset = false;
            int valueStart = 0;
            if ("inset".equalsIgnoreCase(res[0])) {
                inset = true;
                valueStart = 1;
            } else if (res.length > 2 && "inset".equalsIgnoreCase(res[res.length - 1])) {
                inset = true;
            }
            if (res.length <= valueStart + 1) continue;
            Double x = Size.parseNumber(res[valueStart]);
            Double y = Size.parseNumber(res[valueStart + 1]);
            if (x == null || y == null) continue;

            double blur = 0;
            double spread = 0;
            int colorIndex = valueStart + 2;
            if (res.length > colorIndex) {
                Double parsedBlur = Size.parseNumber(res[colorIndex]);
                if (parsedBlur != null) {
                    blur = Math.max(0, parsedBlur);
                    colorIndex++;
                }
            }
            if (res.length > colorIndex) {
                Double parsedSpread = Size.parseNumber(res[colorIndex]);
                if (parsedSpread != null) {
                    spread = parsedSpread;
                    colorIndex++;
                }
            }
            String color = res.length > colorIndex ? res[colorIndex] : "#000";
            result.add(new Shadow(x, y, blur, spread, new Color(color), inset));
        }
        return result;
    }

    private static String[] splitWhitespace(String value, int maxTokens) {
        if (maxTokens <= 0) return new String[0];
        List<String> tokens = Layout.splitTopLevelWhitespace(value);
        if (tokens.size() > maxTokens) tokens = tokens.subList(0, maxTokens);
        return tokens.toArray(String[]::new);
    }

    public static BorderImage parseBorderImage(Style style) {
        BorderImage bi = new BorderImage();

        if (valid(style.borderImageSource)) {
            bi.source = extractUrl(style.borderImageSource);
        } else if (style.borderImage.contains("url(")) {
            bi.source = extractUrl(style.borderImage);
        }

        String mainPart = removeUrlFunctions(style.borderImage).trim();
        String[] repeats = {"stretch", "repeat", "round", "space"};
        for (String r : repeats) {
            if (mainPart.contains(r)) {
                bi.repeat = r;
                mainPart = mainPart.replace(r, ""); // 移除关键字
                break;
            }
        }
        mainPart = mainPart.trim();

        String[] sections = mainPart.split("/");
        if (sections.length > 0 && !sections[0].isBlank()) {
            String sliceStr = sections[0].trim();
            if (sliceStr.contains("fill")) {
                bi.fill = true;
                sliceStr = sliceStr.replace("fill", "").trim();
            }
            if (!sliceStr.isEmpty()) bi.slice = parse4Values(sliceStr);
        }
        if (sections.length > 1 && !sections[1].isBlank()) {
            bi.width = parse4Values(sections[1].trim());
        }
        if (sections.length > 2 && !sections[2].isBlank()) {
            bi.outset = parse4Values(sections[2].trim());
        }

        if (valid(style.borderImageSlice)) bi.slice = parse4Values(style.borderImageSlice);
        if (valid(style.borderImageWidth)) bi.width = parse4Values(style.borderImageWidth);
        if (valid(style.borderImageOutset)) bi.outset = parse4Values(style.borderImageOutset);
        if (valid(style.borderImageRepeat)) bi.repeat = style.borderImageRepeat;

        if (style.borderImage.startsWith("linear-gradient")) {
            bi.gradient = Gradient.parse(style.borderImage, currentColorOf(style));
        }

        return bi.isEmpty() ? null : bi;
    }

    private static String extractUrl(String input) {
        if (input == null || !input.contains("url(")) return null;
        return input.substring(input.indexOf("url(") + 4, input.lastIndexOf(")")).replace("\"", "").replace("'", "");
    }

    /**
     * 与 replaceAll("url\\(.*?\\)", "") 等价，但不触发每次调用的正则编译。
     */
    private static String removeUrlFunctions(String input) {
        if (input == null) return "";
        StringBuilder sb = null;
        int i = 0;
        while (true) {
            int start = input.indexOf("url(", i);
            if (start < 0) break;
            int end = input.indexOf(')', start + 4);
            if (end < 0) break;
            if (sb == null) sb = new StringBuilder(input.length());
            sb.append(input, i, start);
            i = end + 1;
        }
        if (sb == null) return input;
        sb.append(input.substring(i));
        return sb.toString();
    }

    private static int[] parse4Values(String input) {
        try {
            List<Integer> vals = new ArrayList<>();
            for (String p : Layout.splitTopLevelWhitespace(input)) {
                if (p.equals("fill") || p.isEmpty()) continue;
                int v = Size.parse(p);
                vals.add(v == -1 ? 0 : v);
            }
            if (vals.size() > 4) vals = vals.subList(0, 4);
            Integer[] expanded = expandFourSideShorthand(vals, Integer[]::new, 0);
            return new int[]{expanded[0], expanded[1], expanded[2], expanded[3]};
        } catch (Exception e) {
            return new int[]{0, 0, 0, 0};
        }
    }

    /**
     * 解析 border-radius：<length-percentage>{1,4} [ / <length-percentage>{1,4} ]。
     * 无斜杠时垂直分量与水平分量相同；token 保留原始字符串，
     * 百分比与 calc 在 getCalculatedRadii 中按 border-box 尺寸解析。
     * 框架的 calc 不支持除法，因此值内的 '/' 只会是椭圆分量分隔符。
     */
    static void parseBorderRadius(String value, String[] hOut, String[] vOut) {
        String horizontal = value;
        String vertical = null;
        int slash = value.indexOf('/');
        if (slash >= 0) {
            horizontal = value.substring(0, slash);
            vertical = value.substring(slash + 1);
        }
        String[] h = expandRadiusTokens(tokenizeRadius(horizontal));
        String[] v = vertical == null ? h : expandRadiusTokens(tokenizeRadius(vertical));
        for (int i = 0; i < 4; i++) {
            hOut[i] = sanitizeRadiusToken(h[i]);
            vOut[i] = sanitizeRadiusToken(v[i]);
        }
    }

    /**
     * 按顶层空白切分 token，但不拆散 calc()/min() 等函数体内的空白。
     */
    private static List<String> tokenizeRadius(String s) {
        return Layout.splitTopLevelWhitespace(s);
    }

    /**
     * 1-4 值简写展开为 [TL, TR, BR, BL]；数量非法时整组回退为 0。
     */
    private static String[] expandRadiusTokens(List<String> tokens) {
        return expandFourSideShorthand(tokens, String[]::new, "0");
    }

    /**
     * 无法解析的 token 回退为 0（百分比用 100 为基准做合法性校验）。
     */
    private static String sanitizeRadiusToken(String token) {
        if (token == null || token.isBlank()) return "0";
        Double resolved = Size.tryResolveLength(token.trim(), 100);
        return resolved == null ? "0" : token.trim();
    }

    private static double resolveRadius(String token, double basis) {
        Double resolved = Size.tryResolveLength(token, basis);
        return resolved == null ? 0 : Math.max(0, resolved);
    }

    /**
     * 返回 8 分量半径 [tlH, tlV, trH, trV, brH, brV, blH, blV]（每角水平/垂直）。
     * 百分比水平分量相对 border-box 宽、垂直分量相对其高解析。
     * 按 CSS 规则：相邻两角半径之和超过对应边长时，全部半径等比缩小。
     * 内盒从这里得到的外缘半径内缩，不再进行相邻角缩放（CSS Backgrounds 3 §4.2、§4.5）。
     */
    static float[] calculateRadii(String[] hTokens, String[] vTokens, float w, float h) {
        float[] r = new float[8];
        for (int i = 0; i < 4; i++) {
            r[i * 2] = (float) resolveRadius(hTokens[i], w);
            r[i * 2 + 1] = (float) resolveRadius(vTokens[i], h);
        }
        float tlH = r[0], tlV = r[1], trH = r[2], trV = r[3];
        float brH = r[4], brV = r[5], blH = r[6], blV = r[7];

        float scale = 1.0f;
        if (tlH + trH > 0) scale = Math.min(scale, w / (tlH + trH));
        if (trV + brV > 0) scale = Math.min(scale, h / (trV + brV));
        if (brH + blH > 0) scale = Math.min(scale, w / (brH + blH));
        if (blV + tlV > 0) scale = Math.min(scale, h / (blV + tlV));

        // 防止除以0或负数
        if (scale < 0 || Float.isNaN(scale)) scale = 0;
        if (scale != 1.0f) {
            for (int i = 0; i < 8; i++) r[i] *= scale;
        }
        return r;
    }

    public static float[] insetRadii(float[] radii, float top, float right, float bottom, float left) {
        return new float[]{
                Math.max(0, radii[0] - left), Math.max(0, radii[1] - top),
                Math.max(0, radii[2] - right), Math.max(0, radii[3] - top),
                Math.max(0, radii[4] - right), Math.max(0, radii[5] - bottom),
                Math.max(0, radii[6] - left), Math.max(0, radii[7] - bottom)
        };
    }

    public static boolean matchStyleName(String name) {
        return Set.of("margin", "padding", "border-width").contains(name);
    }

    public static void createShadowTransition(Style startStyle, Style endStyle, List<Transition> result,
                                              double duration, double delay) {
        List<Shadow> start = parseShadowList(startStyle.boxShadow);
        List<Shadow> end = parseShadowList(endStyle.boxShadow);
        int count = Math.max(start.size(), end.size());
        for (int i = 0; i < count; i++) {
            Shadow startShadow = i < start.size() ? start.get(i) : transparentShadow(end.get(i));
            Shadow endShadow = i < end.size() ? end.get(i) : transparentShadow(start.get(i));
            addShadowTransition(result, i, "x", startShadow.x(), endShadow.x(), duration, delay);
            addShadowTransition(result, i, "y", startShadow.y(), endShadow.y(), duration, delay);
            addShadowTransition(result, i, "blur", startShadow.size(), endShadow.size(), duration, delay);
            addShadowTransition(result, i, "spread", startShadow.spread(), endShadow.spread(), duration, delay);
            addShadowTransition(result, i, "color", startShadow.color().getValue(), endShadow.color().getValue(), duration, delay);
        }
    }

    public static void interpolateShadow(List<Transition.Change> changes, String startValue, String endValue,
                                         double progress) {
        List<Shadow> start = parseShadowList(startValue);
        List<Shadow> end = parseShadowList(endValue);
        int count = Math.max(start.size(), end.size());
        for (int i = 0; i < count; i++) {
            Shadow startShadow = i < start.size() ? start.get(i) : transparentShadow(end.get(i));
            Shadow endShadow = i < end.size() ? end.get(i) : transparentShadow(start.get(i));
            Transition.addChange(changes, shadowTransitionName(i, "x"),
                    Transition.getOffset("x", startShadow.x(), endShadow.x(), progress));
            Transition.addChange(changes, shadowTransitionName(i, "y"),
                    Transition.getOffset("y", startShadow.y(), endShadow.y(), progress));
            Transition.addChange(changes, shadowTransitionName(i, "blur"),
                    Transition.getOffset("blur", startShadow.size(), endShadow.size(), progress));
            Transition.addChange(changes, shadowTransitionName(i, "spread"),
                    Transition.getOffset("spread", startShadow.spread(), endShadow.spread(), progress));
            Transition.addChange(changes, shadowTransitionName(i, "color"),
                    Transition.getOffset("color", startShadow.color().getValue(), endShadow.color().getValue(), progress));
        }
    }

    public static void readShadowTransition(List<Transition.Change> changes, Style style) {
        if (changes == null || changes.isEmpty() || style == null) return;
        Map<Integer, ShadowComponents> animated = new HashMap<>();
        for (Iterator<Transition.Change> iterator = changes.iterator(); iterator.hasNext(); ) {
            Transition.Change change = iterator.next();
            ShadowComponent component = parseShadowComponent(change.name());
            if (component == null) continue;
            animated.computeIfAbsent(component.index(), ignored -> new ShadowComponents())
                    .set(component.name(), change.value());
            iterator.remove();
        }
        if (animated.isEmpty()) return;

        List<Shadow> target = new ArrayList<>(parseShadowList(style.boxShadow));
        int count = Math.max(target.size(), animated.keySet().stream().mapToInt(Integer::intValue).max().orElse(-1) + 1);
        while (target.size() < count) target.add(new Shadow(0, 0, 0, 0, new Color(0), false));
        for (Map.Entry<Integer, ShadowComponents> entry : animated.entrySet()) {
            int index = entry.getKey();
            Shadow base = target.get(index);
            target.set(index, entry.getValue().apply(base));
        }
        style.boxShadow = serializeShadows(target);
    }

    private static void addShadowTransition(List<Transition> result, int index, String component,
                                            double start, double end, double duration, double delay) {
        if (Math.abs(start - end) <= 0.0001) return;
        result.add(new Transition(shadowTransitionName(index, component), start, end,
                duration, delay, System.currentTimeMillis()));
    }

    private static String shadowTransitionName(int index, String component) {
        return "box-shadow-" + index + "-" + component;
    }

    private static Shadow transparentShadow(Shadow reference) {
        int transparentColor = reference == null ? 0 : reference.color().getValue() & 0x00FFFFFF;
        return new Shadow(0, 0, 0, 0, new Color(transparentColor), reference != null && reference.inset());
    }

    private static ShadowComponent parseShadowComponent(String name) {
        String prefix = "box-shadow-";
        if (name == null || !name.startsWith(prefix)) return null;
        int separator = name.indexOf('-', prefix.length());
        if (separator < 0) return null;
        try {
            int index = Integer.parseInt(name.substring(prefix.length(), separator));
            String component = name.substring(separator + 1);
            if (!Set.of("x", "y", "blur", "spread", "color").contains(component)) return null;
            return new ShadowComponent(index, component);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String serializeShadows(List<Shadow> shadows) {
        if (shadows == null || shadows.isEmpty()) return "none";
        ArrayList<String> values = new ArrayList<>(shadows.size());
        for (Shadow shadow : shadows) {
            Color color = shadow.color();
            values.add(String.format(Locale.ROOT,
                    "%s%.3fpx %.3fpx %.3fpx %.3fpx rgba(%d,%d,%d,%.3f)",
                    shadow.inset() ? "inset " : "",
                    shadow.x(), shadow.y(), shadow.size(), shadow.spread(),
                    color.getR(), color.getG(), color.getB(), color.getA() / 255.0));
        }
        return String.join(", ", values);
    }

    public static void createTransition(Style sS, Style eS, List<Transition> res, String name, double dur, double del) {
        String[] sides = {"-top", "-right", "-bottom", "-left"};
        for (String side : sides) {
            String subProp = name + side;
            // 如果是 border-width，子属性是 border-top-width
            if (name.equals("border-width")) subProp = "border" + side + "-width";

            double s = Transition.parseStyle(subProp, sS.get(subProp));
            double e = Transition.parseStyle(subProp, eS.get(subProp));
            if (Math.abs(s - e) > 0.0001) {
                res.add(new Transition(subProp, s, e, dur, del, System.currentTimeMillis()));
            }
        }
    }

    public void applyBorder(String side, String value) {
        SideBorder sideBorder = parseSideBorder(value, currentColorArgb());
        setBorder(side, sideBorder);
    }

    /**
     * 解析本元素最终的 {@code color}。currentColor 取元素自身的计算值（含继承），
     * 没有元素上下文时按 UA 默认文字色黑。
     */
    private int currentColorArgb() {
        return currentColorOf(element == null ? null : element.getComputedStyle());
    }

    public void applyBorderAll(String value) {
        SIDE.forEach(side -> applyBorder(side, value));
    }

    public BoxMetrics.Sides sides() {
        if (element == null) return BoxMetrics.Sides.ZERO;
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.resolveBoxSides(input.id);
    }

    public BoxMetrics metrics() {
        if (element == null) return BoxMetrics.ZERO;
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.resolveBoxMetrics(input.id);
    }

    private void refreshViews() {
        BoxMetrics current = metrics();
        if (viewsFor == current) return;
        viewsFor = current;
        outerView = Size.view(current.outerSize());
        rawInnerView = Size.view(current.rawInnerSize());
        innerView = Size.view(current.innerSize());
    }

    public Size size() {
        refreshViews();
        return outerView;
    }

    public Size innerSize() {
        refreshViews();
        return innerView;
    }

    public Size rawInnerSize() {
        refreshViews();
        return rawInnerView;
    }

    public Size elementSize() {
        return Size.of(element);
    }

    public String getBoxSizing() {
        if (element == null) return BOX_SIZING_CONTENT_BOX;
        return element.getComputedStyle().isBorderBox() ? BOX_SIZING_BORDER_BOX : BOX_SIZING_CONTENT_BOX;
    }

    public boolean isBorderBox() {
        return element != null && element.getComputedStyle().isBorderBox();
    }

    public double offset(String side) {
        return metrics().offset(normalizeSide(side));
    }

    public double getMarginHorizontal() { return sides().margin().horizontal(); }
    public double getMarginVertical() { return sides().margin().vertical(); }
    public double getMarginLeft() { return sides().margin().left(); }
    public double getMarginTop() { return sides().margin().top(); }
    public double getMarginRight() { return sides().margin().right(); }
    public double getMarginBottom() { return sides().margin().bottom(); }
    public boolean isMarginAuto(String side) { return sides().isMarginAuto(normalizeSide(side)); }

    public double getBorderHorizontal() {
        return getBorderLeft() + getBorderRight();
    }

    public double getBorderVertical() {
        return getBorderTop() + getBorderBottom();
    }

    public double getBorderLeft() {
        return borderLeft.size;
    }

    public double getBorderRight() {
        return borderRight.size;
    }

    public double getBorderTop() {
        return borderTop.size;
    }

    public double getBorderBottom() {
        return borderBottom.size;
    }

    public double getPaddingHorizontal() { return sides().padding().horizontal(); }
    public double getPaddingVertical() { return sides().padding().vertical(); }
    public double getPaddingLeft() { return sides().padding().left(); }
    public double getPaddingTop() { return sides().padding().top(); }
    public double getPaddingRight() { return sides().padding().right(); }
    public double getPaddingBottom() { return sides().padding().bottom(); }

    public SideBorder getBorderSide(String side) {
        return getBorder(side);
    }

    public SideBorder getBorderTopSide() {
        return borderTop;
    }

    public SideBorder getBorderRightSide() {
        return borderRight;
    }

    public SideBorder getBorderBottomSide() {
        return borderBottom;
    }

    public SideBorder getBorderLeftSide() {
        return borderLeft;
    }

    private SideBorder getBorder(String side) {
        return switch (normalizeSide(side)) {
            case "top" -> borderTop;
            case "right" -> borderRight;
            case "bottom" -> borderBottom;
            case "left" -> borderLeft;
            default -> SideBorder.getDefault();
        };
    }

    private void setBorder(String side, SideBorder value) {
        SideBorder border = value == null ? SideBorder.getDefault() : value;
        switch (normalizeSide(side)) {
            case "top" -> borderTop = border;
            case "right" -> borderRight = border;
            case "bottom" -> borderBottom = border;
            case "left" -> borderLeft = border;
        }
    }

    public float[] getCalculatedRadii(float w, float h) {
        return calculateRadii(borderRadiusH, borderRadiusV, w, h);
    }

    public record SideBorder(double size, String type, Color color) {
        private static final SideBorder DEFAULT = new SideBorder(0, "solid", Color.BLACK);

        public static SideBorder getDefault() {
            return DEFAULT;
        }

        @Override
        public String toString() {
            return size + "px " + type + " " + color.toHexString();
        }
    }

    /**
     * 解析后的 CSS outline 绘制参数。
     *
     * <p>线型刻意不保留：非 none 的线型全部按实线绘制（与 border-style 一致），因此这里只需要
     * 带宽、颜色和偏移。{@code offset} 允许为负——此时 outline 落在边框盒内侧，浏览器亦然。</p>
     */
    public record Outline(double width, int color, double offset) {
        public static final Outline NONE = new Outline(0, 0, 0);

        public boolean isVisible() {
            return width > 0;
        }
    }

    public record Shadow(double x, double y, double size, double spread, Color color, boolean inset) {
        private static final Shadow DEFAULT = new Shadow(0, 0, 0, 0, Color.BLACK, false);

        public static Shadow getDefault() {
            return DEFAULT;
        }

        @Override
        public String toString() {
            return x + "px " + y + "px " + size + "px " + color.toHexString();
        }
    }

    private record ShadowComponent(int index, String name) {
    }

    private static final class ShadowComponents {
        private Double x;
        private Double y;
        private Double blur;
        private Double spread;
        private Double color;

        private void set(String name, double value) {
            switch (name) {
                case "x" -> x = value;
                case "y" -> y = value;
                case "blur" -> blur = value;
                case "spread" -> spread = value;
                case "color" -> color = value;
            }
        }

        private Shadow apply(Shadow base) {
            return new Shadow(
                    x == null ? base.x() : x,
                    y == null ? base.y() : y,
                    Math.max(0, blur == null ? base.size() : blur),
                    spread == null ? base.spread() : spread,
                    color == null ? base.color() : new Color(color.intValue()),
                    base.inset()
            );
        }
    }

    public static class BorderImage {
        public String source = null;
        public int[] slice = new int[]{0, 0, 0, 0};  // 上, 右, 下, 左
        public int[] width = new int[]{0, 0, 0, 0};
        public int[] outset = new int[]{0, 0, 0, 0};
        public String repeat = "stretch"; // stretch, repeat, round
        public boolean fill = false;      // 是否保留中间部分
        public Gradient gradient = null;

        public boolean isEmpty() {
            return source == null || source.equals("none");
        }
    }
}
