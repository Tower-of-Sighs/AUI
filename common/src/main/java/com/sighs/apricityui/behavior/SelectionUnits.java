package com.sighs.apricityui.behavior;

import com.sighs.apricityui.dom.TextNode;
import com.sighs.apricityui.dom.TextTransform;
import com.sighs.apricityui.element.AbstractText;
import com.sighs.apricityui.element.RichText;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.init.Node;
import com.sighs.apricityui.layout.Layout;
import com.sighs.apricityui.layout.NormalFlow;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricityui.style.Interaction;
import com.sighs.apricityui.style.Text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 文档级文字选择的“单元”模型。
 * <p>
 * 单元（unit）按文字排版范围划分。行内后代与父行共享选区，即使它有自己的绘制层。
 * 输入控件单独管理选区，flex/grid 容器只取直接文本。
 */
public final class SelectionUnits {
    /**
     * 行内文本标记标签：strong/em/u/s/b/i/span/a 等。它们不是独立选择单元，
     * 文本永远归最近的块单元。判定不依赖 computed style(布局未就绪时 display 判错,
     * 会把 u/strong 误当成单元,导致光标锚在行内元素上)。
     */
    private static final Set<String> INLINE_MARKUP_TAGS = Set.of(
            "U", "STRONG", "EM", "S", "B", "I", "SPAN", "A", "CODE", "MARK", "SMALL",
            "SUB", "SUP", "INS", "DEL", "Q", "ABBR", "CITE", "DFN", "KBD", "SAMP",
            "TIME", "VAR", "FONT");

    /**
     * 是否为富文本中的原子对象节点（替换/绘制元素，编辑模型中占一个原子单位）。
     */
    public static boolean isAtomicObject(Element element) {
        if (element == null) return false;
        boolean supportedTag = switch (element.tagName) {
            case "IMG", "HR", "SVG", "CANVAS", "TEXTURE", "SPRITE", "MODEL" -> true;
            default -> false;
        };
        if (!supportedTag) return false;
        for (Element current = element.parentElement; current != null; current = current.parentElement) {
            if (current instanceof RichText) return true;
        }
        return false;
    }

    /**
     * 判断元素是否为选择单元。
     * <p>
     * 富文本单元（含内联文本后代）也满足条件 —— 这是相对旧实现的预期行为变化。
     */
    public static boolean isSelectionUnit(Element element) {
        if (element == null || element instanceof AbstractText) return false;
        if (INLINE_MARKUP_TAGS.contains(element.tagName.toUpperCase(Locale.ROOT))) return false;
        if (NormalFlow.isFragmentedInline(element)) return false;
        if (!Interaction.isUserSelectable(element)) return false;
        return !flattenedSelectableText(element).isEmpty();
    }

    /**
     * 从命中元素向上解析最近的单元（含自身）。命中点位于输入控件内时返回 null：
     * 输入控件的文本不参与文档级选择。
     */
    public static Element resolveUnit(Element element) {
        // 起始元素自己不可选（自己或最近的显式声明是 user-select:none）时不进选择模型：
        // 浏览器里在 none 区域按下不会开始选择，也不该顺着祖先"借"到一个别的单元
        // （否则祖先 body 成了单元，在流程图画布上拖一下就选中整页文字）。
        if (element == null || !Interaction.isUserSelectable(element)) return null;
        for (Element current = element; current != null; current = current.parentElement) {
            if (current instanceof AbstractText) return null;
            if (isSelectionUnit(current)) return current;
        }
        return null;
    }

    /**
     * 元素在文档级选择中的视图上下文：所属单元、元素文本在单元扁平文本中的基偏移、
     * 元素自身的可选文本。元素不属于任何单元（或无文本）时返回 null。
     */
    public static UnitContext resolveUnitContext(Element element) {
        if (element == null) return null;
        Element unit = resolveUnit(element);
        if (unit == null) return null;
        if (element == unit) {
            String text = flattenedSelectableText(unit);
            return text.isEmpty() ? null : new UnitContext(unit, 0, text);
        }
        RawText raw = rawTextOf(unit);
        Source source = raw == null ? null : raw.sources.get(element);
        if (source == null) return null;
        // 内联元素自己的选区不包含合并进相邻文本的边缘空白。
        int start = raw.index(source.start);
        int end = raw.index(source.end);
        if (!preservesSpaces(Text.getWhiteSpace(element))) {
            if (start < end && raw.normalized.charAt(start) == ' ') start++;
            if (start < end && raw.normalized.charAt(end - 1) == ' ') end--;
        }
        if (start == end) return null;
        return new UnitContext(unit, start, raw.normalized.substring(start, end));
    }

    /** 选区和编辑命令共用归一化的原文。大小写变换仅影响绘制和命中。 */
    public static String flattenedSelectableText(Element element) {
        RawText raw = rawTextOf(element);
        return raw == null ? "" : raw.normalized;
    }

    public static int baseOffsetOfDescendant(Element unit, Node descendant) {
        if (unit == null || descendant == null || descendant == unit) return 0;
        RawText raw = rawTextOf(unit);
        Source source = raw == null ? null : raw.sources.get(descendant);
        return source == null ? 0 : raw.index(source.start);
    }

    /**
     * 文档内全部单元，按 DOM 前序排列。结果按文档缓存在 {@link Document#getCachedUnits()} 中。
     */
    public static List<Element> enumerateUnits(Document document) {
        if (document == null) return new ArrayList<>();
        return document.getCachedUnits();
    }

    /**
     * 单元枚举的实际计算（绕过文档缓存），供缓存 miss 时调用。
     */
    public static List<Element> computeUnits(Document document) {
        List<Element> result = new ArrayList<>();
        if (document == null) return result;
        for (Element element : document.getElements()) {
            if (isSelectionUnit(element)) {
                result.add(element);
            }
        }
        return result;
    }

    public static RawText rawTextOf(Element unit) {
        if (unit == null || unit instanceof AbstractText) return null;
        return unit.document == null ? computeRawTextOf(unit) : unit.document.getCachedRaw(unit);
    }

    public static RawText computeRawTextOf(Element unit) {
        if (unit == null || unit instanceof AbstractText || "MODEL".equals(unit.tagName)) return null;
        TextBuilder builder = new TextBuilder();
        String display = unit.getComputedStyle().display;
        if (Layout.isFlexDisplay(display) || Layout.isGridDisplay(display)) {
            builder.directText(unit);
        } else {
            builder.collect(unit, true);
        }
        return builder.build(unit);
    }

    public static String rawRangeForNormalizedRange(Element unit, int nStart, int nEnd) {
        RawText text = rawTextOf(unit);
        return text == null ? "" : text.rawRangeForNormalizedRange(nStart, nEnd);
    }

    public static boolean isLineBreak(Element element) {
        return element != null && "BR".equals(element.tagName);
    }

    private static boolean preservesSpaces(String whiteSpace) {
        return "pre".equals(whiteSpace) || "pre-wrap".equals(whiteSpace) || "break-spaces".equals(whiteSpace);
    }

    /** 同时构造复制用的原文、编辑用的归一化文本和每个源节点的区间。 */
    private static final class TextBuilder {
        private final StringBuilder raw = new StringBuilder();
        private final StringBuilder normalized = new StringBuilder();
        private final IdentityHashMap<Node, Source> sources = new IdentityHashMap<>();
        private int[] starts = new int[16];
        private int[] ends = new int[16];
        private int pendingSpace = -1;
        private boolean lineStart = true;

        void collect(Element element, boolean skipUnits) {
            if ("MODEL".equals(element.tagName)) return;
            int before = raw.length();
            String whiteSpace = Text.getWhiteSpace(element);
            for (Node child : element.getRenderChildNodes()) {
                int start = raw.length();
                if (child instanceof TextNode node) {
                    append(node.getTextContent(), whiteSpace);
                } else if (child instanceof Element nested && !(nested instanceof AbstractText)
                        && Interaction.isUserSelectable(nested)) {
                    if (isLineBreak(nested)) appendBreak();
                    else if (isAtomicObject(nested)) append("\uFFFC", "pre");
                    else if (!skipUnits || !isSelectionUnit(nested)) collect(nested, skipUnits);
                }
                if (raw.length() > start) sources.put(child, new Source(start, raw.length()));
            }
            if (raw.length() == before && element.innerText != null) append(element.innerText, whiteSpace);
        }

        // Flex/Grid 的直接文本按单个项目折叠空白，邻接项目之间不合并。
        void directText(Element unit) {
            String whiteSpace = Text.getWhiteSpace(unit);
            for (Node child : unit.getRenderChildNodes()) {
                if (!(child instanceof TextNode node)) continue;
                String value = node.getTextContent();
                int start = raw.length();
                if (value.isBlank()) {
                    raw.append(value);
                    continue;
                }
                pendingSpace = -1;
                lineStart = true;
                append(value, whiteSpace);
                sources.put(node, new Source(start, raw.length()));
            }
            if (normalized.isEmpty() && unit.innerText != null && !unit.innerText.isBlank()) {
                raw.setLength(0);
                append(unit.innerText, whiteSpace);
            } else if (normalized.isEmpty() && hasUserSelectNoneDescendant(unit)) {
                raw.setLength(0);
                collect(unit, false);
            }
        }

        private boolean hasUserSelectNoneDescendant(Element element) {
            for (Element child : element.getChildren()) {
                if ("none".equals(Interaction.getUserSelect(child))) return true;
                if (hasUserSelectNoneDescendant(child)) return true;
            }
            return false;
        }

        private void appendBreak() {
            int offset = raw.length();
            raw.append('\n');
            if (pendingSpace >= 0) {
                emit(' ', pendingSpace, offset);
                pendingSpace = -1;
            }
            emit('\n', offset, offset + 1);
            lineStart = false;
        }

        void append(String value, String whiteSpace) {
            boolean preserveSpaces = preservesSpaces(whiteSpace);
            boolean preserveBreaks = preserveSpaces || "pre-line".equals(whiteSpace);
            int base = raw.length();
            raw.append(value);
            for (int i = 0; i < value.length(); i++) {
                int start = base + i;
                char c = value.charAt(i);
                if (c == '\r') {
                    if (i + 1 < value.length() && value.charAt(i + 1) == '\n') i++;
                    c = '\n';
                }
                if (preserveBreaks && c == '\n') {
                    pendingSpace = -1;
                    emit('\n', start, base + i + 1);
                    lineStart = true;
                    continue;
                }
                if (!preserveSpaces && (c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\f')) {
                    if (!lineStart && pendingSpace < 0) pendingSpace = start;
                    continue;
                }
                if (pendingSpace >= 0) emit(' ', pendingSpace, start);
                pendingSpace = -1;
                emit(c, start, base + i + 1);
                lineStart = false;
            }
        }

        private void emit(char c, int start, int end) {
            int index = normalized.length();
            if (index == starts.length) {
                starts = Arrays.copyOf(starts, index * 2);
                ends = Arrays.copyOf(ends, index * 2);
            }
            starts[index] = start;
            ends[index] = end;
            normalized.append(c);
        }

        RawText build(Element unit) {
            if (raw.isEmpty()) return null;
            sources.put(unit, new Source(0, raw.length()));
            int length = normalized.length();
            return new RawText(raw.toString(), normalized.toString(), Arrays.copyOf(starts, length),
                    Arrays.copyOf(ends, length), sources);
        }
    }

    public record UnitOffset(Element unit, int offset) {
    }

    public record UnitContext(Element unit, int baseOffset, String text) {
    }

    public record RawText(String raw, String normalized, int[] rawStart, int[] rawEnd,
                          IdentityHashMap<Node, Source> sources) {
        private int index(int rawOffset) {
            int hit = Arrays.binarySearch(rawStart, rawOffset);
            return hit >= 0 ? hit : -hit - 1;
        }

        public String rawRangeForNormalizedRange(int nStart, int nEnd) {
            int start = Math.max(0, nStart);
            int end = Math.min(normalized.length(), nEnd);
            if (start >= end) return "";
            // 整体复制时保留折叠掉的首尾空白。
            return raw.substring(start == 0 ? 0 : rawStart[start],
                    end == normalized.length() ? raw.length() : rawEnd[end - 1]);
        }
    }

    private static final class Source {
        final int start;
        final int end;
        String painted;
        int base;
        int length;
        int[] stops;

        Source(int start, int end) {
            this.start = start;
            this.end = end;
        }

        // AL 给出的起止位置属于整个源节点变换后的文本，同节点的多行复用一份映射。
        void bind(RawText raw, TextFlowGeometry.Fragment fragment) {
            String display = fragment.text().content;
            if (display == painted) return;
            painted = display;
            base = raw.index(start);
            int limit = raw.index(end);
            // 片段开头的空白可能与前一节点合并，或在行首被裁掉。
            if (base > 0 && display.startsWith(" ") && raw.rawEnd[base - 1] > start) base--;
            if (base < limit && raw.normalized.charAt(base) == ' ' && !display.startsWith(" ")) base++;
            if (base < limit && raw.normalized.charAt(limit - 1) == ' ' && !display.endsWith(" ")) limit--;
            length = limit - base;
            stops = length == display.length() ? null
                    : transformedStops(raw.normalized.substring(base, limit), display, fragment.owner());
        }
    }

    /** 大小写变换改变长度时（例如 ß → SS），记录每个原文字符在显示文本中的边界。 */
    private static int[] transformedStops(String source, String display, Element owner) {
        int[] stops = new int[source.length() + 1];
        int offset = 0;
        boolean capitalize = "capitalize".equalsIgnoreCase(owner.getComputedStyle().textTransform);
        boolean wordStart = true;
        for (int i = 0; i < source.length();) {
            int cp = source.codePointAt(i);
            int next = i + Character.charCount(cp);
            if (cp != ' ' && cp != '\t') {
                while (offset < display.length() && display.charAt(offset) == ' ') offset++;
            }
            stops[i] = offset;
            if (next == i + 2) stops[i + 1] = offset + 1;
            int count = cp < 128 || capitalize && !wordStart ? next - i
                    : TextTransform.apply(source.substring(i, next), owner).length();
            offset = Math.min(display.length(), offset + count);
            if (Character.isLetterOrDigit(cp)) wordStart = false;
            else if (Character.isWhitespace(cp)) wordStart = true;
            i = next;
        }
        stops[source.length()] = offset;
        return stops;
    }

    public static FragmentOffsets fragmentOffsets(Element unit, TextFlowGeometry.Fragment fragment) {
        RawText raw = rawTextOf(unit);
        if (raw == null) return null;
        Source source = raw.sources.get(fragment.source());
        if (source == null) return null;
        if (fragment.atomic()) {
            if (!isAtomicObject(fragment.owner())) return null;
            return new FragmentOffsets(fragment, raw.index(source.start), 1, null);
        }
        if (fragment.text() == null) return null;
        source.bind(raw, fragment);
        return new FragmentOffsets(fragment, source.base, source.length, source.stops);
    }

    public static int[] fragmentRange(Element unit, TextFlowGeometry.Fragment fragment, int[] selection) {
        if (selection == null) return null;
        FragmentOffsets offsets = fragmentOffsets(unit, fragment);
        if (offsets == null) return null;
        int lo = offsets.local(selection[0]);
        int hi = offsets.local(selection[1]);
        return lo < hi ? new int[]{lo, hi} : null;
    }

    /** 单个片段的局部位置和整个选择单元之间的双向映射，原子对象占一个位置。 */
    public record FragmentOffsets(TextFlowGeometry.Fragment fragment, int base, int length, int[] stops) {
        public int start() {
            return fragment.atomic() ? base : normalized(fragment.start(), false);
        }

        public int end() {
            // 省略号和行数限制只裁剪高亮和鼠标命中，键盘仍可到达原行末尾。
            return fragment.atomic() ? base + 1 : normalized(fragment.paintedEnd(), true);
        }

        public int selectableEnd() {
            return fragment.atomic() ? base + 1 : normalized(fragment.start() + fragment.selectableLength(), false);
        }

        private int normalized(int painted, boolean roundUp) {
            if (stops == null) return base + Math.min(length, painted);
            int index = Arrays.binarySearch(stops, painted);
            if (index >= 0) return base + index;
            int next = -index - 1;
            return base + Math.max(0, Math.min(length, roundUp ? next : next - 1));
        }

        private int local(int offset) {
            int index = Math.max(0, Math.min(length, offset - base));
            if (fragment.atomic()) return index;
            int painted = stops == null ? index : stops[index];
            return Math.max(0, Math.min(fragment.paintedEnd(), painted) - fragment.start());
        }

        public double xAt(int offset) {
            if (fragment.atomic()) return offset <= base ? 0 : fragment.width();
            return fragment.advances().xAt(local(offset));
        }

        public int offsetAt(double x) {
            if (fragment.atomic()) return x <= fragment.width() / 2 ? base : base + 1;
            int painted = Math.min(fragment.paintedEnd(), fragment.start() + fragment.advances().offsetAt(x));
            int left = normalized(painted, false);
            if (stops == null) return left;
            int right = normalized(painted, true);
            return x - xAt(left) <= xAt(right) - x ? left : right;
        }
    }
}
