package com.sighs.apricityui.layout;

import com.sighs.apricityui.element.RichText;
import com.sighs.apricitytext.api.TextLine;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.DisplayOptions;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.InlineBox;
import com.sighs.apricitytext.api.InlineEdges;
import com.sighs.apricitytext.api.Fragment;
import com.sighs.apricitytext.api.LineArea;
import com.sighs.apricitytext.api.Truncation;
import com.sighs.apricityui.dom.TextTransform;
import com.sighs.apricityui.style.*;

import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.init.Node;
import com.sighs.apricityui.style.Style;
import com.sighs.apricityui.util.TextMetrics;
import com.sighs.apricityui.dom.TextNode;
import com.sighs.apricityui.element.Translation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

import com.sighs.apricityui.style.Text;

public final class NormalFlow {
    // FlowState 池：computeFlow 可经子元素位置查询重入，所以用栈式池而非单例。
    // 动画驱动的逐帧布局失效让每个 flow 容器每帧重建 3 个 IdentityHashMap
    // （内部 Object[] 数组重新扩容，JFR 归因约 102MB）；池化后 clear 保容复用。
    private static final ThreadLocal<ArrayDeque<FlowState>> FLOW_STATE_POOL =
            ThreadLocal.withInitial(ArrayDeque::new);

    private static final ThreadLocal<IdentityHashMap<Element, FloatInput>> FLOAT_INPUTS =
            ThreadLocal.withInitial(IdentityHashMap::new);
    private static final int FLOAT_PROBE = 10;
    private static final FloatInput NO_FLOATS = new FloatInput(List.of(), null);

    public static Position computeChildPosition(Element element, Element parent, List<Element> siblings) {
        Box parentBox = Box.of(parent);
        double lineLimit = parentBox.innerSize().width();
        FlowResult result = getOrComputeFlowLayout(parent, lineLimit);
        Position childPosition = result.childPositions().get(element);
        if (childPosition != null) {
            return new Position(parentBox.offset("left") + childPosition.x, parentBox.offset("top") + childPosition.y);
        }
        result = computeFlow(parent, parent.getRenderChildNodes(), lineLimit, element);
        FlowMetrics metrics = result.metrics();
        return new Position(
                parentBox.offset("left") + metrics.targetX,
                parentBox.offset("top") + metrics.targetY
        );
    }

    public static Size computeContentSize(Element element) {
        double lineLimit = resolveLineLimit(element);
        // FlowResult owns both line placement and content extents. Keeping a
        // second size-only cache made those two views invalidate separately.
        return getOrComputeFlowLayout(element, lineLimit).metrics().contentSize();
    }

    static Size contentAtWidth(Element element, double width) {
        return getOrComputeFlowLayout(element, Math.max(0.000001, width)).metrics().contentSize();
    }

    static Double floatAvoidanceWidth(Element element) {
        return floatInput(element).avoidanceWidth();
    }

    public static boolean hasFloatExclusions(Element element) {
        return !floatInput(element).exclusions().isEmpty();
    }

    static boolean usesFloatLines(Element element) {
        return hasFloatExclusions(element) || containsFloats(element);
    }

    private static boolean containsFloats(Element owner) {
        Object memo = LayoutMeasureCache.getObject(FLOAT_PROBE, owner, 0, 0, false);
        if (memo != null) return (boolean) memo;
        boolean result = false;
        for (Element child : owner.getRenderChildren()) {
            if (!child.getComputedStyle().isInFlow()) continue;
            if (FloatFlow.floats(child) || !FloatFlow.isolates(child) && containsFloats(child)) {
                result = true;
                break;
            }
        }
        LayoutMeasureCache.putObject(FLOAT_PROBE, owner, 0, 0, false, result);
        return result;
    }

    private static FloatInput floatInput(Element element) {
        var active = FLOAT_INPUTS.get();
        FloatInput input = active.get(element);
        if (input != null) return input;
        if (Size.isNaturalMeasurementContext()) return NO_FLOATS;
        Element parent = element.parentElement;
        if (parent == null || active.containsKey(parent)) return NO_FLOATS;
        if (!containsFloats(parent) && !hasFloatExclusions(parent)) return NO_FLOATS;
        return getOrComputeFlowLayout(parent, resolveLineLimit(parent)).floatInputs().getOrDefault(element, NO_FLOATS);
    }

    public static Position computeStaticBlockPosition(Element element) {
        Element parent = element.parentElement;
        if (parent == null) return Position.ZERO;
        Box box = Box.of(parent);
        FlowState state = obtainState(box.innerSize().width(), null);
        state.floats.addAll(floatInput(parent).exclusions());
        state.floatAware = !state.floats.isEmpty() || containsFloats(parent);
        try {
            List<Node> nodes = parent.getRenderChildNodes();
            int end = nodes.indexOf(element);
            layoutChildren(parent, end < 0 ? nodes : nodes.subList(0, end), state);
            if (state.cursorX > 0 || state.lineHeight > 0) commitLineBreak(state);
            return new Position(box.offset("left"), box.offset("top") + state.cursorY);
        } finally {
            releaseState(state);
        }
    }

    @Deprecated
    public static List<TextRunLayout> computeTextRuns(Element element) {
        return getOrComputeFlowLayout(element, resolveLineLimit(element)).textRuns();
    }

    private static FlowResult getOrComputeFlowLayout(Element element, double lineLimit) {
        boolean natural = Size.isNaturalMeasurementContext();
        FloatInput input = floatInput(element);
        boolean cacheable = input.exclusions().isEmpty();
        FlowResult cached = cacheable ? (FlowResult) LayoutMeasureCache.getObject(
                LayoutMeasureCache.LAYOUT_NORMAL_FLOW, element, lineLimit, Double.NaN, natural) : null;
        if (cached != null) return cached;
        LayoutMeasureCache.recordMeasurement();
        FlowResult result = computeFlow(element, element.getRenderChildNodes(), lineLimit, null);
        if (cacheable) LayoutMeasureCache.putObject(LayoutMeasureCache.LAYOUT_NORMAL_FLOW,
                element, lineLimit, Double.NaN, natural, result);
        return result;
    }

    public static boolean isInlineTextPaintedByAncestor(Element element) {
        if (element == null) return false;
        Element current = element;
        while (current != null) {
            Element parent = current.parentElement;
            if (parent == null) return false;

            Style currentStyle = current.getComputedStyle();
            if (!"inline".equals(normalizeDisplay(currentStyle.display))) return false;
            if (isReplacedLikeElement(current)) return false;
            if (requiresIndependentInlinePaint(current)) return false;

            Style parentStyle = parent.getComputedStyle();
            if (Layout.isFlexDisplay(parentStyle.display) || Layout.isGridDisplay(parentStyle.display)) {
                return false;
            }

            // The ancestor's inline formatting context recursively flattens
            // style-only wrappers. This includes wrappers whose text lives in
            // a nested inline child, for example <u><strong>text</strong></u>.
            // Letting such a wrapper paint itself would draw the same run once
            // here and once from the ancestor, at different local origins.
            if (shouldFragmentInlineElement(current)) return true;
            if (shouldFragmentInlineElement(parent)) return true;
            current = parent;
        }
        return false;
    }

    private static double resolveLineLimit(Element element) {
        if (Size.isMinContentMeasurementContext()) return 0.000001;
        Style style = element.getComputedStyle();
        Box box = Box.of(element);
        double horizontalBox = box.getBorderHorizontal() + box.getPaddingHorizontal();
        boolean natural = Size.isNaturalMeasurementContext();
        Size used = natural || "inline".equals(style.display) ? null : element.getLayout().size.get();
        if (used != null) return Math.max(0, used.width() - horizontalBox);
        double parentWidth = Size.getScaleWidth(element);
        Double avoidanceWidth = floatAvoidanceWidth(element);
        if (!natural && explicitAutoWidth(style, parentWidth) && avoidanceWidth != null) {
            parentWidth = Math.max(0, avoidanceWidth - box.getMarginHorizontal());
        }
        Double explicitWidth = style.widthLength().resolve(parentWidth);
        Double maxWidth = style.maxWidthLength().resolve(parentWidth);
        if (natural && explicitWidth == null && maxWidth == null && !Size.hasNaturalWidthConstraint(element)) {
            return 0;
        }
        double resolved = explicitWidth == null ? parentWidth : explicitWidth;
        if (explicitWidth != null && style.isBorderBox()) resolved -= horizontalBox;
        if (maxWidth != null) {
            double maxContent = Math.max(0, maxWidth - (style.isBorderBox() ? horizontalBox : 0));
            resolved = Math.min(resolved, maxContent);
        }
        Double minWidth = style.minWidthLength().resolve(parentWidth);
        if (minWidth != null) {
            resolved = Math.max(resolved, minWidth - (style.isBorderBox() ? horizontalBox : 0));
        }
        return Math.max(0, resolved);
    }

    private static boolean explicitAutoWidth(Style style, double width) {
        return style.widthLength().resolve(width) == null;
    }

    private static FlowState obtainState(double lineLimit, Element target) {
        FlowState state = FLOW_STATE_POOL.get().poll();
        if (state == null) return new FlowState(lineLimit, target);
        state.reset(lineLimit, target);
        return state;
    }

    private static void releaseState(FlowState state) {
        state.childPositions.clear();
        state.textRuns.clear();
        state.decorations.clear();
        state.paragraphs.clear();
        state.hiddenObjects.clear();
        state.floats.clear();
        state.floatInputs.clear();
        ArrayDeque<FlowState> pool = FLOW_STATE_POOL.get();
        if (pool.size() < 16) pool.push(state);
    }

    private static FlowResult computeFlow(Element owner, List<Node> children, double lineLimit, Element target) {
        FlowState state = obtainState(lineLimit, target);
        var active = FLOAT_INPUTS.get();
        FloatInput input = floatInput(owner);
        FloatInput previous = active.put(owner, input);
        state.floats.addAll(input.exclusions());
        state.floatAware = !state.floats.isEmpty() || containsFloats(owner);
        try {
            if (children.isEmpty() && owner.innerText != null && !owner.innerText.isEmpty() && state.floatAware) {
                var paragraph = new InlineParagraph(owner);
                paragraph.text(owner, null, owner.innerText);
                paragraph.place(state);
            } else {
                layoutChildren(owner, children, state);
            }

            if (!state.foundTarget) {
                state.targetX = 0;
                state.targetY = state.cursorY;
            }

            double contentWidth = Math.max(state.maxLineWidth, state.cursorX);
            double contentHeight = state.cursorY + state.lineHeight;
            List<FloatFlow.Exclusion> local = List.copyOf(state.floats.subList(input.exclusions().size(), state.floats.size()));
            if (!local.isEmpty() && FloatFlow.isolates(owner)) {
                for (var box : local) contentHeight = Math.max(contentHeight, box.bottom());
            }
            return new FlowResult(
                    new FlowMetrics(state.targetX, state.targetY, new Size(contentWidth, contentHeight)),
                    new IdentityHashMap<>(state.childPositions),
                    List.copyOf(state.textRuns), List.copyOf(state.decorations), List.copyOf(state.hiddenObjects),
                    List.copyOf(state.paragraphs), new IdentityHashMap<>(state.floatInputs), local
            );
        } finally {
            if (previous == null) active.remove(owner);
            else active.put(owner, previous);
            releaseState(state);
        }
    }

    private static void layoutChildren(Element owner, List<Node> children, FlowState state) {
        InlineParagraph paragraph = null;
        for (Node child : children) {
            if (child instanceof Element element) {
                Style style = element.getComputedStyle();
                if (!Layout.isInFlow(style)) continue;
                boolean floating = FloatFlow.floats(element);
                if (floating) {
                    // A float may start in the middle of a line. Probe the prefix for its
                    // earliest position, then align the whole paragraph only once.
                    var prefix = paragraph == null ? null : paragraph.measure(state);
                    var lines = prefix == null ? List.<TextLine>of() : prefix.lines();
                    placeFloat(element, state, lines.isEmpty() ? null : lines.get(lines.size() - 1));
                    continue;
                }
                if (!isInlineLevel(style.display) && !"BR".equals(element.tagName)) {
                    if (paragraph != null) paragraph.place(state);
                    paragraph = null;
                    placeBlock(element, state);
                    if (state.foundTarget) return;
                    continue;
                }
            } else if (!(child instanceof TextNode)) continue;
            if (paragraph == null) paragraph = new InlineParagraph(owner);
            paragraph.append(owner, child);
        }
        if (paragraph != null) paragraph.place(state);
    }

    static FlowResult textFlow(Element owner) {
        return getOrComputeFlowLayout(owner, resolveLineLimit(owner));
    }

    public record Decoration(Element owner, double x, double y, double width, double height, boolean first, boolean last) {}

    // Slot numbers, never DOM nodes, enter AT's document-local geometry cache.
    private record Binding(Element owner, TextNode node, Text text) {}

    private static final class InlineParagraph {
        private final Element root;
        private final Text base;
        private final Paragraph.Builder builder;
        private final List<Binding> bindings = new ArrayList<>();

        InlineParagraph(Element root) {
            this.root = root;
            base = Text.of(root);
            builder = Paragraph.builder(AuiTextLayout.style(base,
                    RichText.rootOf(root) != null));
        }

        private int bind(Element owner, TextNode node, Text text) {
            bindings.add(new Binding(owner, node, text));
            return bindings.size() - 1;
        }

        void text(Element owner, TextNode node, String raw) {
            if (raw == null || raw.isEmpty()) return;
            Text source = owner == root ? base : Text.of(owner);
            String content = TextTransform.apply(raw, owner);
            builder.text(bind(owner, node, source), 0, content, AuiTextLayout.run(source));
        }

        void append(Element parent, Node child) {
            if (child instanceof TextNode node) {
                text(parent, node, node.getTextContent());
                return;
            }
            if (!(child instanceof Element element) || !Layout.isInFlow(element.getComputedStyle())) return;
            int slot = bind(element, null, null);
            if ("BR".equals(element.tagName)) {
                builder.hardBreak(slot);
                return;
            }
            Box box = Box.of(element);
            if (shouldFragmentInlineElement(element) && !requiresIndependentInlinePaint(element)) {
                InlineEdges edges = new InlineEdges(Math.max(0, box.offset("left") + box.getMarginLeft()),
                        Math.max(0, box.offset("right") + box.getMarginRight()), box.offset("top"), box.offset("bottom"));
                builder.openSpan(slot, AuiTextLayout.wrap(Text.of(element)), edges);
                if (element instanceof Translation translation) text(element, null, translation.getTranslatedText());
                else if (element.getRenderChildNodes().isEmpty()) text(element, null, element.innerText);
                else for (Node nested : element.getRenderChildNodes()) append(element, nested);
                builder.closeSpan();
                return;
            }
            Size size = Size.isNaturalMeasurementContext()
                    ? Size.natural(element).add(new Size(box.getMarginHorizontal(), box.getMarginVertical())) : box.size();
            builder.object(slot, new InlineBox(Math.max(0, size.width()), Math.max(0, size.height()),
                    atomicInlineBaseline(element, box, size), AuiTextLayout.run(Text.of(element)).align()));
        }

        LayoutResult measure(FlowState state) {
            double top = state.cursorY;
            Constraints limit = AuiTextLayout.constraint(state.lineLimit);
            if (!Size.isNaturalMeasurementContext() && state.lineLimit == 0) limit = Constraints.width(0);
            if (!state.floats.isEmpty() && limit instanceof Constraints.Width) {
                limit = Constraints.areas((index, y, height) -> {
                    var area = FloatFlow.span(state.floats, top + y, Math.max(0.000001, height), state.lineLimit);
                    double left = area.left();
                    return new LineArea(left, Math.max(left, area.right()), area.nextY() - top);
                });
            }
            var options = Size.isNaturalMeasurementContext() ? DisplayOptions.ALL : AuiTextLayout.display(root);
            return AuiTextLayout.of(base).layout(builder.build(), limit, options);
        }

        void place(FlowState state) {
            if (bindings.isEmpty()) return;
            double top = state.cursorY;
            LayoutResult result = measure(state);
            if (result.visibleLines().isEmpty()) return;
            state.paragraphs.add(new TextFlowGeometry.Placement(result, top));
            // A clipped element still has a logical layout origin. Only visible boxes are painted or hit.
            if (!result.truncations().isEmpty()) {
                for (var line : result.lines()) {
                    for (var span : line.boxes()) position(state, bindings.get((int) span.sourceId()).owner(),
                            span.bounds().x(), top + line.top());
                    for (var part : line.fragments()) {
                        if (part.object() == null) continue;
                        var object = bindings.get((int) part.sourceId()).owner();
                        position(state, object, part.bounds().x(), top + part.bounds().y());
                        if (result.objectsFor(part.sourceId()).isEmpty()) state.hiddenObjects.add(object);
                    }
                }
            }
            int marker = 0;
            for (int i = 0; i < result.visibleLines().size(); i++) {
                var line = result.visibleLines().get(i);
                state.cursorY = top + line.top();
                state.lineStart = line.area().left();
                state.cursorX = line.x() + line.width();
                state.lineHeight = Math.max(i == 0 ? state.lineHeight : 0, line.height());
                state.maxLineWidth = Math.max(state.maxLineWidth, line.width() + line.area().left());
                for (var span : line.boxes()) {
                    Element owner = bindings.get((int) span.sourceId()).owner();
                    var rect = span.bounds();
                    position(state, owner, rect.x(), state.cursorY);
                    state.decorations.add(new Decoration(owner, rect.x(), top + rect.y(), rect.width(),
                            rect.height(), span.first(), span.last()));
                }
                for (var fragment : line.fragments()) {
                    Binding binding = bindings.get((int) fragment.sourceId());
                    if (fragment.object() != null) {
                        position(state, binding.owner(), fragment.bounds().x(), top + fragment.bounds().y());
                        continue;
                    }
                    if (binding.text() == null) continue;
                    String content = result.text(fragment);
                    var source = fragment.sources().get(0);
                    int sourceStart = result.prepared().displayOffset(source.range().start() - source.localStart(), true);
                    // SelectionUnits removes a collapsed leading space at the unit boundary.
                    if (sourceStart == 0 && result.prepared().displayText().startsWith(" ")
                            && result.prepared().paragraph().style().wrap().whiteSpace().collapses()) sourceStart = 1;
                    int offset = Math.max(0, fragment.displayRange().start() - sourceStart);
                    double width = fragment.bounds().width();
                    double y = top + fragment.baseline() - Text.renderedBaselineOffset(binding.text());
                    Text paint = TextMetrics.cloneTextForSegment(binding.text(), content, binding.text().strokeColor);
                    state.textRuns.add(new TextRunLayout(binding.node(), binding.owner(), paint,
                            fragment.originX(), y, List.of(content), width, width, i > 0, offset,
                            result, fragment, null));
                }
                while (marker < result.truncations().size() && result.truncations().get(marker).lineIndex() == i) {
                    var ellipsis = result.truncations().get(marker++).marker();
                    if (ellipsis != null) {
                        var box = ellipsis.bounds();
                        Text text = base;
                        Element markerOwner = root;
                        if (!line.fragments().isEmpty()) {
                            var last = line.fragments().get(line.fragments().size() - 1);
                            var face = bindings.get((int) last.sourceId()).text();
                            if (face != null) {
                                text = face;
                                markerOwner = bindings.get((int) last.sourceId()).owner();
                            }
                        }
                        state.textRuns.add(new TextRunLayout(null, markerOwner, text, box.x(),
                                top + ellipsis.baseline() - Text.renderedBaselineOffset(text), List.of(ellipsis.text()),
                                box.width(), box.width(), false, 0, result, null, ellipsis));
                    }
                }
            }
            state.previousFlowWasBlock = false;
        }

        private void position(FlowState state, Element element, double x, double y) {
            if (state.childPositions.containsKey(element)) return;
            state.childPositions.put(element, new Position(x, y));
            if (state.target == element) {
                state.targetX = x;
                state.targetY = y;
                state.foundTarget = true;
            }
        }
    }

    private static double atomicInlineBaseline(Element element, Box box, Size outerSize) {
        boolean textControl = isTextBaselineControl(element);
        if (isReplacedLikeElement(element) && !textControl) {
            return Math.max(0, outerSize.height());
        }
        Text text = Text.of(element);
        if (textControl || text.content != null && !text.content.isBlank()) {
            double contentHeight = Math.max(0,
                    outerSize.height() - box.getMarginVertical() - box.getBorderVertical() - box.getPaddingVertical());
            double crossOffset = 0;
            // A button centers its text within a taller minimum-height box;
            // anchoring its baseline at the top adds spurious descent to the parent line.
            if ((textControl && "BUTTON".equalsIgnoreCase(element.tagName))
                    || (Layout.isFlexDisplay(element.getComputedStyle().display)
                    && Flex.of(element).flexDirection.contains("row")
                    && Flex.of(element).alignItems.is("center"))) {
                crossOffset = Math.max(0, (contentHeight - text.lineHeight) / 2.0d);
            }
            double baseline = box.getMarginTop() + box.getBorderTop() + box.getPaddingTop()
                    + crossOffset + Text.renderedBaselineOffset(text);
            return Math.max(0, Math.min(outerSize.height(), baseline));
        }
        return Math.max(0, outerSize.height());
    }

    private static boolean isTextBaselineControl(Element element) {
        if (element == null || element.tagName == null) return false;
        return switch (element.tagName.trim().toUpperCase()) {
            case "BUTTON", "INPUT", "SELECT", "TEXTAREA" -> true;
            default -> false;
        };
    }

    private static void placeFloat(Element element, FlowState state, TextLine prefix) {
        Box box = Box.of(element);
        Size size = Size.isNaturalMeasurementContext()
                ? Size.natural(element).add(new Size(box.getMarginHorizontal(), box.getMarginVertical())) : box.size();
        boolean left = "left".equals(element.getComputedStyle().cssFloat);
        double top = state.cursorY + (prefix == null ? 0 : prefix.top());
        double y = clearY(state.floats, element.getComputedStyle().clear,
                Math.max(state.previousBlockTop, top - (prefix == null && state.previousFlowWasBlock ? state.previousBlockMarginBottom : 0)));
        for (var earlier : state.floats) y = Math.max(y, earlier.top());
        double width = state.lineLimit > 0 ? state.lineLimit : size.width();
        double x;
        for (;;) {
            var span = FloatFlow.span(state.floats, y, Math.max(0.000001, size.height()), width);
            double used = prefix != null && y == top ? prefix.width() : 0;
            if (size.width() + used <= span.right() - span.left() + 0.000001
                    || !Double.isFinite(span.nextY()) && used == 0) {
                x = left ? span.left() : span.right() - size.width();
                break;
            }
            double nextLine = used > 0 ? y + Math.max(0.000001, prefix.height()) : Double.POSITIVE_INFINITY;
            y = Math.min(nextLine, span.nextY());
        }
        state.floats.add(new FloatFlow.Exclusion(left, x, x + size.width(), y, y + size.height()));
        state.childPositions.put(element, new Position(x, y));
        state.maxLineWidth = Math.max(state.maxLineWidth, x + size.width());
    }

    private static double clearY(List<FloatFlow.Exclusion> floats, String clear, double top) {
        if ("none".equals(clear)) return top;
        for (var box : floats) {
            if ("both".equals(clear) || (box.leftSide() ? "left".equals(clear) : "right".equals(clear))) {
                top = Math.max(top, box.bottom());
            }
        }
        return top;
    }

    private static void placeBlock(Element childElement, FlowState state) {
        if (state.cursorX > state.lineStart || state.lineHeight > 0) {
            commitLineBreak(state);
            state.previousFlowWasBlock = false;
        }

        Box childBox = Box.of(childElement);
        double blockY = state.cursorY;
        if (state.previousFlowWasBlock) {
            double collapsed = collapseAdjacentMargins(state.previousBlockMarginBottom, childBox.getMarginTop());
            blockY += collapsed - state.previousBlockMarginBottom - childBox.getMarginTop();
        }
        double borderTop = blockY + childBox.getMarginTop();
        blockY += clearY(state.floats, childElement.getComputedStyle().clear, borderTop) - borderTop;

        boolean isolated = FloatFlow.isolates(childElement);
        double baseX = 0;
        double available = state.lineLimit;
        FloatInput input = NO_FLOATS;
        if (state.floatAware && !state.floats.isEmpty() && state.lineLimit > 0) {
            if (isolated) {
                Size minimum = Size.unconstrainedNatural(childElement, true);
                double needed = minimum.width() + childBox.getMarginHorizontal();
                for (;;) {
                    var span = FloatFlow.span(state.floats, blockY + childBox.getMarginTop(),
                            Math.max(0.000001, minimum.height()), state.lineLimit);
                    if (needed <= span.right() - span.left() || !Double.isFinite(span.nextY())) {
                        baseX = span.left();
                        available = Math.max(0, span.right() - baseX);
                        if (Double.isFinite(span.nextY())) input = new FloatInput(List.of(), available);
                        break;
                    }
                    blockY = span.nextY() - childBox.getMarginTop();
                }
            } else {
                double dx = childBox.getMarginLeft() + childBox.offset("left");
                double dy = blockY + childBox.getMarginTop() + childBox.offset("top");
                input = new FloatInput(translateFloats(state.floats, -dx, -dy), null);
            }
        }
        var active = FLOAT_INPUTS.get();
        FloatInput previous = active.put(childElement, input);
        if (input != NO_FLOATS) state.floatInputs.put(childElement, input);
        Size blockSize;
        try {
            if (Size.isNaturalMeasurementContext()) {
                Size naturalSize = measureNaturalBlockSize(childElement, childBox, state.lineLimit);
                blockSize = new Size(
                        naturalSize.width() + childBox.getMarginHorizontal(),
                        naturalSize.height() + childBox.getMarginVertical()
                );
            } else {
                blockSize = childBox.size();
            }
            if (!isolated && state.floatAware && containsFloats(childElement)) {
                double width = Math.max(0.000001, blockSize.width() - childBox.getMarginHorizontal()
                        - childBox.getBorderHorizontal() - childBox.getPaddingHorizontal());
                var result = getOrComputeFlowLayout(childElement, width);
                double dx = childBox.getMarginLeft() + childBox.offset("left");
                double dy = blockY + childBox.getMarginTop() + childBox.offset("top");
                state.floats.addAll(translateFloats(result.localFloats(), dx, dy));
            }
        } finally {
            if (previous == null) active.remove(childElement);
            else active.put(childElement, previous);
        }
        boolean hasHorizontalAutoMargin = childBox.isMarginAuto("left") || childBox.isMarginAuto("right");
        HorizontalBlockMargins horizontalMargins = hasHorizontalAutoMargin
                ? resolveHorizontalBlockMargins(childBox, available)
                : new HorizontalBlockMargins(childBox.getMarginLeft(), childBox.getMarginRight());
        double blockOuterWidth = hasHorizontalAutoMargin
                ? horizontalMargins.left() + childBox.elementSize().width() + horizontalMargins.right()
                : blockSize.width();
        state.childPositions.put(childElement, new Position(baseX + horizontalMargins.left() - childBox.getMarginLeft(), blockY));
        if (state.target != null && childElement == state.target) {
            state.targetX = baseX + horizontalMargins.left() - childBox.getMarginLeft();
            state.targetY = blockY;
            state.foundTarget = true;
            return;
        }

        state.cursorY = blockY + blockSize.height();
        state.maxLineWidth = Math.max(state.maxLineWidth, baseX + blockOuterWidth);
        state.previousBlockTop = blockY;
        state.previousBlockMarginBottom = childBox.getMarginBottom();
        state.previousFlowWasBlock = true;
    }

    private static List<FloatFlow.Exclusion> translateFloats(List<FloatFlow.Exclusion> boxes, double x, double y) {
        return boxes.stream().map(box -> box.translate(x, y)).toList();
    }

    private static Size measureNaturalBlockSize(Element childElement, Box childBox, double containingBlockWidth) {
        if (containingBlockWidth <= 0 || !Size.hasNaturalWidthConstraint(childElement)) {
            return Size.natural(childElement);
        }

        double availableOuterWidth = Math.max(0, containingBlockWidth - childBox.getMarginHorizontal());
        double availableContentWidth = Math.max(0, availableOuterWidth
                - childBox.getBorderHorizontal()
                - childBox.getPaddingHorizontal());
        return Size.naturalAtContentWidth(childElement, availableContentWidth);
    }

    private static HorizontalBlockMargins resolveHorizontalBlockMargins(Box childBox, double containingBlockWidth) {
        if (childBox == null) return new HorizontalBlockMargins(0, 0);

        double left = childBox.getMarginLeft();
        double right = childBox.getMarginRight();
        boolean leftAuto = childBox.isMarginAuto("left");
        boolean rightAuto = childBox.isMarginAuto("right");
        if (!leftAuto && !rightAuto) return new HorizontalBlockMargins(left, right);
        if (containingBlockWidth <= 0) return new HorizontalBlockMargins(left, right);

        double remaining = containingBlockWidth
                - childBox.elementSize().width()
                - (leftAuto ? 0 : left)
                - (rightAuto ? 0 : right);
        remaining = Math.max(0, remaining);

        if (leftAuto && rightAuto) {
            double split = remaining / 2.0;
            return new HorizontalBlockMargins(split, split);
        }
        if (leftAuto) {
            return new HorizontalBlockMargins(remaining, right);
        }
        return new HorizontalBlockMargins(left, remaining);
    }

    private static void commitLineBreak(FlowState state) {
        state.maxLineWidth = Math.max(state.maxLineWidth, state.cursorX);
        state.cursorY += state.lineHeight;
        state.cursorX = 0;
        state.lineStart = 0;
        state.lineHeight = 0;
    }

    private static double collapseAdjacentMargins(double previousBottom, double currentTop) {
        if (previousBottom >= 0 && currentTop >= 0) {
            return Math.max(previousBottom, currentTop);
        }
        if (previousBottom <= 0 && currentTop <= 0) {
            return Math.min(previousBottom, currentTop);
        }
        return Math.max(previousBottom, currentTop) + Math.min(previousBottom, currentTop);
    }

    private static boolean isInlineLevel(String display) {
        String value = normalizeDisplay(display);
        return "inline".equals(value) || "inline-block".equals(value) || "inline-flex".equals(value) || "inline-grid".equals(value);
    }

    private static String normalizeDisplay(String display) {
        return display == null ? "" : display.trim().toLowerCase();
    }

    private static boolean shouldFragmentInlineElement(Element element) {
        if (element == null) return false;
        Style style = element.getComputedStyle();
        String display = normalizeDisplay(style.display);
        if (!"inline".equals(display)) return false;
        if (isReplacedLikeElement(element)) return false;
        return containsFragmentableInlineContent(element);
    }

    private static boolean containsFragmentableInlineContent(Element element) {
        boolean content = element instanceof Translation || element.innerText != null && !element.innerText.isEmpty();
        for (Node child : element.getRenderChildNodes()) {
            if (child instanceof TextNode text) content |= !text.getTextContent().isEmpty();
            if (child instanceof Element nested && Layout.isInFlow(nested.getComputedStyle())) {
                if (!isInlineLevel(nested.getComputedStyle().display) && !"BR".equals(nested.tagName)) return false;
                content = true;
            }
        }
        return content;
    }

    private static boolean isReplacedLikeElement(Element element) {
        return Layout.isReplacedElement(element);
    }

    private static boolean requiresIndependentInlinePaint(Element element) {
        if (element == null) return false;
        Style style = element.getComputedStyle();
        String position = style.position == null ? "static" : style.position.trim().toLowerCase();
        String zIndex = style.zIndex == null ? "auto" : style.zIndex.trim().toLowerCase();
        if (!"static".equals(position) || !"auto".equals(zIndex)) return true;

        return Box.of(element).borderImage != null || hasPaintValue(style.backgroundImage, "none")
                || hasPaintValue(style.boxShadow, "none")
                || hasPaintValue(style.transform, "none")
                || hasPaintValue(style.rotate, "none")
                || hasPaintValue(style.filter, "none")
                || hasPaintValue(style.clipPath, "none");
    }

    private static boolean hasPaintValue(String raw, String emptyValue) {
        if (raw == null || raw.isBlank()) return false;
        String value = raw.trim().toLowerCase();
        return !"unset".equals(value) && !"initial".equals(value) && !emptyValue.equals(value);
    }

    /** @deprecated Use TextFlowGeometry for positioned AT fragments. */
    @Deprecated
    public record TextRunLayout(TextNode node, Element owner, Text text, double x, double y, List<String> lines,
                                double maxWidth, double lastLineWidth, boolean startedOnNewLine, int sourceStart,
                                LayoutResult result, Fragment fragment, Truncation.Marker marker) {
        public TextRunLayout(TextNode node, Element owner, Text text, double x, double y, List<String> lines,
                             double maxWidth, double lastLineWidth, boolean startedOnNewLine, int sourceStart) {
            this(node, owner, text, x, y, lines, maxWidth, lastLineWidth, startedOnNewLine, sourceStart, null, null, null);
        }

        public TextRunLayout(TextNode node, Element owner, Text text, double x, double y, List<String> lines,
                             double maxWidth, double lastLineWidth, boolean startedOnNewLine) {
            this(node, owner, text, x, y, lines, maxWidth, lastLineWidth, startedOnNewLine, 0);
        }

        public int lineCount() {
            return lines == null ? 0 : lines.size();
        }

        public TextRunLayout withY(double newY) {
            return new TextRunLayout(node, owner, text, x, newY, lines, maxWidth, lastLineWidth, startedOnNewLine, sourceStart, result, fragment, marker);
        }
    }

    private static final class FlowState {
        private final ArrayList<Element> hiddenObjects = new ArrayList<>();
        private final ArrayList<TextFlowGeometry.Placement> paragraphs = new ArrayList<>();
        private final ArrayList<Decoration> decorations = new ArrayList<>();
        private final ArrayList<TextRunLayout> textRuns = new ArrayList<>();
        private final IdentityHashMap<Element, Position> childPositions = new IdentityHashMap<>();
        private final ArrayList<FloatFlow.Exclusion> floats = new ArrayList<>();
        private final IdentityHashMap<Element, FloatInput> floatInputs = new IdentityHashMap<>();
        private boolean floatAware;
        private double lineStart;
        private double previousBlockTop;
        private double lineLimit;
        private Element target;
        private double cursorX = 0;
        private double cursorY = 0;
        private double lineHeight = 0;
        private double maxLineWidth = 0;
        private double targetX = 0;
        private double targetY = 0;
        private boolean foundTarget = false;
        private double previousBlockMarginBottom = 0;
        private boolean previousFlowWasBlock = false;

        private FlowState(double lineLimit, Element target) {
            reset(lineLimit, target);
        }

        private void reset(double lineLimit, Element target) {
            this.lineLimit = Math.max(0, lineLimit);
            this.target = target;
            this.cursorX = 0;
            this.lineStart = 0;
            this.floatAware = false;
            this.previousBlockTop = 0;
            this.cursorY = 0;
            this.lineHeight = 0;
            this.maxLineWidth = 0;
            this.targetX = 0;
            this.targetY = 0;
            this.foundTarget = false;
            this.previousBlockMarginBottom = 0;
            this.previousFlowWasBlock = false;
        }
    }

    private record FlowMetrics(double targetX, double targetY, Size contentSize) {
    }

    record FlowResult(FlowMetrics metrics, IdentityHashMap<Element, Position> childPositions,
                              List<TextRunLayout> textRuns, List<Decoration> decorations, List<Element> hiddenObjects,
                              List<TextFlowGeometry.Placement> paragraphs, IdentityHashMap<Element, FloatInput> floatInputs,
                              List<FloatFlow.Exclusion> localFloats) {
    }

    private record FloatInput(List<FloatFlow.Exclusion> exclusions, Double avoidanceWidth) {
    }

    private record HorizontalBlockMargins(double left, double right) {
    }
}
