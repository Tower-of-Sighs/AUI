package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;

import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.content.InlineLayoutResult;
import com.sighs.apricitylayout.api.geometry.Borders;
import com.sighs.apricitylayout.api.geometry.Edges;
import com.sighs.apricitylayout.api.geometry.Insets;
import com.sighs.apricitylayout.api.geometry.LayoutResult;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.host.LayoutSource;
import com.sighs.apricitylayout.api.measure.MeasureResult;
import com.sighs.apricitylayout.api.scroll.ScrollInfo;
import com.sighs.apricitylayout.api.style.Alignment;
import com.sighs.apricitylayout.api.style.BoxSizing;
import com.sighs.apricitylayout.api.style.ClearType;
import com.sighs.apricitylayout.api.style.Direction;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.FlexStyle;
import com.sighs.apricitylayout.api.style.FloatType;
import com.sighs.apricitylayout.api.style.GridStyle;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Length;
import com.sighs.apricitylayout.api.scroll.ScrollMetrics;
import com.sighs.apricitylayout.api.style.PositionType;
import com.sighs.apricitylayout.api.style.TableStyle;

import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.dom.TextNode;
import com.sighs.apricityui.dom.TextTransform;
import com.sighs.apricityui.element.*;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.init.Node;
import com.sighs.apricityui.style.Style;
import com.sighs.apricityui.style.ScrollbarStyle;
import com.sighs.apricityui.style.Text;
import com.sighs.apricityui.resource.Font;
import com.sighs.apricityui.util.TextMetrics;
import java.util.*;

/** Document-owned tree. The handle lives with its element so detached subtrees are collectible. */
public final class AuiLayoutBridge {
    final LayoutTree<Element> tree = new LayoutTree<>();

    public static NodeId node(Element element) {
        return element == null ? null : input(element).id;
    }

    public static LayoutTree<Element> tree(Element element) {
        return input(element).bridge.tree;
    }

    /** Query AL for a control's current display text without adding a DOM text node. */
    public static InlineLayoutResult controlTextLayout(AbstractText element, Text text, Size size) {
        Input input = input(element);
        InlineContent content = glyphs(element, text);
        return input.bridge.tree.getControlTextLayout(input.id, content,
                new com.sighs.apricitylayout.api.geometry.Size(size.width(), size.height()));
    }

    static Input input(Element element) {
        var state = element.getLayout();
        var bridge = element.document == null ? null : element.document.getLayout().bridge;
        if (state.input == null || bridge != null && bridge != state.input.bridge) {
            if (bridge == null) bridge = new AuiLayoutBridge();
            state.input = new Input(element, bridge);
        }
        return state.input;
    }
    public static LayoutResult resolve(Element element) {
        var input = input(element);
        return input.bridge.tree.resolve(input.id);
    }

    static boolean hasStickyAncestorOrSelf(Element element) {
        var input = input(element);
        return input.bridge.tree.hasStickyAncestorOrSelf(input.id);
    }

    static LayoutEnvironment<?> environment() {
        double font = Size.getRootFontSize();
        return new LayoutEnvironment<>(Size.getWindowWidth(), Size.getWindowHeight(), font, font, 0);
    }
    static final class Input implements LayoutSource {
        final Element element;
        final AuiLayoutBridge bridge;
        final NodeId id;
        Input(Element element, AuiLayoutBridge bridge) {
            this.element = element;
            this.bridge = bridge;
            var tree = bridge.tree;
            id = tree.createNode(element);
            tree.bind(id, this);
            tree.setInlineContentProvider(id, e -> glyphs(e, Text.of(e)));
            if (element instanceof Img) {
                tree.setMeasureCallback(id, (e, input) -> {
                    Size size = ((Img) e).getIntrinsicSize();
                    return MeasureResult.of(size.width(), size.height());
                });
            } else if (element instanceof Canvas || element instanceof EmbeddedFrame || element instanceof Select)
                tree.setMeasureCallback(id, (e, input) -> {
                    Size size = e instanceof Canvas c ? c.getIntrinsicSize()
                            : e instanceof EmbeddedFrame frame ? frame.getIntrinsicSize() : ((Select) e).getIntrinsicSize();
                    return MeasureResult.of(size.width(), size.height());
                });
            tree.setScrollProvider(id, e -> new ScrollInfo(e.getScrollLeft(), e.getScrollTop(), 0, 0, 0, 0));
        }
        public NodeId parent() { return node(element.parentElement); }
        public Object routeIdentity() { return element.getRouteArray(); }
        public NodeId[] route() {
            Element[] route = element.getRouteArray();
            NodeId[] ids = new NodeId[route.length];
            for (int i = 0; i < route.length; i++) ids[i] = node(route[i]);
            return ids;
        }
        public double viewportWidth() { return Size.getWindowWidth(); }
        public double viewportHeight() { return Size.getWindowHeight(); }
        public Object childrenIdentity() { return element.children; }
        public int childCount() { return element.children.size(); }
        public long nodeVersion() { return element.getLayout().nodeVersion(); }
        public List<NodeId> children() {
            List<Element> children = element.getRenderChildren();
            if (children.isEmpty()) return List.of();
            List<NodeId> ids = new ArrayList<>(children.size());
            for (Element child : children) ids.add(node(child));
            return ids;
        }
        public List<Object> inlineChildren() {
            List<Node> nodes = element.getRenderChildNodes();
            if (nodes.isEmpty()) return List.of();
            List<Object> ids = new ArrayList<>(nodes.size());
            for (Node child : nodes) {
                if (child instanceof Element e) ids.add(node(e));
                if (child instanceof TextNode text) ids.add(new InlineContent.InlineRun(id, text, text.getTextContent()));
            }
            return ids;
        }
        Size minimumView, naturalView;
        Size measurement(com.sighs.apricitylayout.api.geometry.Size result, boolean minimum) {
            Size view = minimum ? minimumView : naturalView;
            if (view != null && view.width() == result.width() && view.height() == result.height()) return view;
            if (minimum) return minimumView = Size.view(result);
            return naturalView = Size.view(result);
        }
        public Object styleIdentity() { return element.getComputedStyle(); }
        public LayoutStyle style() { return toLayoutStyle(element); }
        public LayoutEnvironment<?> environment() { return AuiLayoutBridge.environment(); }
        public com.sighs.apricitylayout.api.geometry.Size viewport() {
            if (element.document != null) {
                var viewport = element.document.getViewport();
                if (viewport.layoutWidth() > 1 && viewport.layoutHeight() > 1)
                    return new com.sighs.apricitylayout.api.geometry.Size(viewport.layoutWidth(), viewport.layoutHeight());
            }
            return new com.sighs.apricitylayout.api.geometry.Size(viewportWidth(), viewportHeight());
        }
        public String textContent() { return element.innerText; }
        public String translatedContent() { return element instanceof Translation t ? t.getTranslatedText() : null; }
        public boolean textControl() { return element instanceof AbstractText; }
        public boolean baselineControl() { return isTextBaselineControl(element); }
        public boolean centerBaseline() { return "BUTTON".equalsIgnoreCase(element.tagName); }
        public boolean lineBreak() { return "BR".equals(element.tagName); }
        public boolean replaced() { return Layout.isReplacedElement(element); }
        public boolean atomicInline() { return requiresIndependentInlinePaint(element); }
        public boolean scrollContainer() { return ScrollbarStyle.isLocalScrollContainer(element); }
        public boolean scrollViewport() { return ScrollbarStyle.isViewport(element); }
        public com.sighs.apricitylayout.api.geometry.Size controlContent() {
            return ((AbstractText) element).measureControlScrollContent().core();
        }
        public void guttersChanged() {
            var state = element.getLayout();
            state.invalidateLayoutSubtree();
            state.invalidateLayoutAncestors();
        }
        public void publishScrollMetrics(ScrollMetrics metrics) {
            element.getLayout().scrollMetrics = metrics;
            element.scrollWidth = metrics.content().width();
            element.scrollHeight = metrics.content().height();
            if (element.document != null) element.document.onScrollMetricsCommitted(element);
        }
        public long layoutVersion() { return element.getLayout().layoutDependency(); }
        public long textVersion() { return element.getLayout().textDependency(); }
        public void publishSize(com.sighs.apricitylayout.api.geometry.Size value) {
            var state = element.getLayout();
            state.size.value = Size.view(value);
        }
        public void sizeInvalidated() { LayoutState.invalidateChildrenPositions(element); }
        public void publishPosition(com.sighs.apricitylayout.api.geometry.Position value) {
            var state = element.getLayout();
            state.position.value = Position.view(value);
            if (value == null) state.clearCommittedLayout();
        }
    }

    static Text text(InlineContent content) { return ((Glyphs) content).current(); }

    /** Supply resolved font metrics and CSS values without requesting another layout. */
    public static InlineContent glyphs(Element element, Text text) {
        boolean single = element instanceof AbstractText control && !control.isMultiline();
        // Single-line controls preserve every space as a caret position, even at either edge.
        var mode = single ? InlineContent.WhiteSpace.PRE : keyword(text.whiteSpace, InlineContent.WhiteSpace.NORMAL);
        double height = single && usesNormalLineHeight(element)
                ? Math.round(Text.calculateLineHeight(text.fontSize, "normal")) : text.lineHeight;
        if (!(text.glyphs instanceof Glyphs cached) || cached.element != element
                || cached.lineHeight != height || cached.whiteSpace != mode) {
            text.glyphs = new Glyphs(element, text, height, mode);
        }
        InlineContent glyphs = text.glyphs;
        glyphs.content = text.content == null ? "" : text.content;
        glyphs.metricsVersion = Font.getMetricsRevision() * 31 + text.styleStamp(false);
        glyphs.wordBreak = keyword(text.wordBreak, InlineContent.WordBreak.NORMAL);
        glyphs.overflowWrap = keyword(text.overflowWrap, InlineContent.OverflowWrap.NORMAL);
        glyphs.hyphenBreak = text.hyphenBreak;
        glyphs.textIndent = text.textIndent;
        glyphs.textAlignment = keyword(text.textAlign, Alignment.START);
        glyphs.textDirection = text.isRtl() ? Direction.RTL : Direction.LTR;
        glyphs.verticalAlignment = switch (text.verticalAlign == null ? "" : text.verticalAlign) {
            case "middle", "center" -> Alignment.CENTER;
            case "bottom", "text-bottom" -> Alignment.BOTTOM;
            default -> Alignment.TOP;
        };
        if (element instanceof AbstractText) glyphs.verticalAlignment = single ? Alignment.CENTER : Alignment.TOP;
        glyphs.lineClamp = Text.resolveLineClamp(element);
        glyphs.preserveTrailingLine = element instanceof AbstractText && !single;
        return glyphs;
    }

    private static final class Glyphs extends InlineContent {
        final Element element;
        final Text text;
        Glyphs(Element element, Text text, double height, WhiteSpace mode) {
            super(text.content, height, mode);
            this.element = element;
            this.text = text;
        }
        Text current() {
            text.content = content;
            if (size != null) text.size = Size.view(size);
            return text;
        }
        @Override public double width(String line) { return Text.measureLine(current(), line); }
        @Override public double baseline() { return Text.baselineOffset(current()); }
        @Override public double renderedBaseline() { return Text.renderedBaselineOffset(current()); }
        @Override public InlineContent direct(String value) {
            Text run = Layout.directText(element, value);
            return run == null ? null : glyphs(element, run);
        }
        @Override public InlineContent run(String value) {
            Text run = new Text();
            TextMetrics.copyTextForRun(text, run);
            run.color = text.color;
            run.strokeColor = text.strokeColor;
            run.content = TextTransform.apply(value, element);
            return glyphs(element, run);
        }
    }

    private static Length length(String value) { return CssLength.parse(value).toLength(); }
    private static <T extends Enum<T>> T keyword(String value, T fallback) {
        if (value == null || value.isBlank() || value.equals("unset")) return fallback;
        try { return Enum.valueOf(fallback.getDeclaringClass(), value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_')); }
        catch (IllegalArgumentException ignored) { return fallback; }
    }
    public static Display display(String raw) { return keyword(raw, Display.BLOCK); }
    static Alignment alignment(String raw) {
        return keyword(raw, Alignment.AUTO);
    }
    private static GridStyle.AutoFlow autoFlow(String raw) {
        if (raw == null) return GridStyle.AutoFlow.ROW;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "column" -> GridStyle.AutoFlow.COLUMN;
            case "column dense", "dense column" -> GridStyle.AutoFlow.COLUMN_DENSE;
            case "dense", "row dense", "dense row" -> GridStyle.AutoFlow.ROW_DENSE;
            default -> GridStyle.AutoFlow.ROW;
        };
    }
    private static double number(String raw, double fallback) {
        Double value = CssLength.parseNumber(raw);
        return value == null ? fallback : value;
    }
    private static int order(String raw) {
        if (raw == null || raw.isBlank() || "unset".equals(raw)) return 0;
        try { return Integer.parseInt(raw.trim()); }
        catch (NumberFormatException invalid) { return 0; }
    }
    private static Length margin(String raw) {
        return "auto".equalsIgnoreCase(raw) ? Length.auto() : edgeLength(raw);
    }

    private static Length edgeLength(String raw) {
        Length value = length(raw);
        return value.isAuto() ? Length.px(0) : value;
    }

    private static Length padding(String raw) {
        Length value = edgeLength(raw);
        return value.pixels() ? Length.px(Math.max(0, value.number())) : Length.max(Length.px(0), value);
    }

    private static LayoutStyle.BoxEdges boxEdges(Element element) {
        Style style = element.getComputedStyle();
        Box box = Box.of(element);
        return new LayoutStyle.BoxEdges(
                new Edges(margin(style.marginTop), margin(style.marginRight),
                        margin(style.marginBottom), margin(style.marginLeft)),
                new Edges(padding(style.paddingTop), padding(style.paddingRight),
                        padding(style.paddingBottom), padding(style.paddingLeft)),
                new Borders(new Edges(Length.px(box.getBorderTop()), Length.px(box.getBorderRight()),
                        Length.px(box.getBorderBottom()), Length.px(box.getBorderLeft()))));
    }

    private static boolean hasGridContainingBlock(Element element, Style style) {
        if (!"absolute".equalsIgnoreCase(style.position)) return false;
        for (Element ancestor = element.parentElement; ancestor != null; ancestor = ancestor.parentElement) {
            Style ancestorStyle = ancestor.getComputedStyle();
            String position = ancestorStyle.position;
            if (position == null || position.isBlank() || "static".equalsIgnoreCase(position)
                    || "unset".equalsIgnoreCase(position)) continue;
            return ancestorStyle.isGridDisplay();
        }
        return false;
    }
    static LayoutStyle toLayoutStyle(Element element) {
        Style s = element.getComputedStyle();
        Length rowGap = length("unset".equals(s.rowGap) ? s.gap : s.rowGap);
        Length columnGap = length("unset".equals(s.columnGap) ? s.gap : s.columnGap);
        var builder = LayoutStyle.builder().display(display(s.display))
                .position(keyword(s.position, PositionType.STATIC)).floatType(keyword(s.cssFloat, FloatType.NONE))
                .clearType(keyword(s.clear, ClearType.NONE)).direction(keyword(s.direction, Direction.LTR))
                .overflowX(ScrollbarStyle.overflow(element, true).layout)
                .overflowY(ScrollbarStyle.overflow(element, false).layout)
                .scrollbar(ScrollbarStyle.layout(element))
                .width(s.widthLength().toLength()).height(s.heightLength().toLength())
                .minWidth(s.minWidthLength().toLength()).minHeight(s.minHeightLength().toLength())
                .maxWidth(s.maxWidthLength().toLength()).maxHeight(s.maxHeightLength().toLength())
                .boxSizing(s.isBorderBox() ? BoxSizing.BORDER_BOX : BoxSizing.CONTENT_BOX)
                .boxEdges(() -> boxEdges(element))
                .inset(new Insets(length(s.top), length(s.right), length(s.bottom), length(s.left)))
                .aspectRatio(CssLength.parseAspectRatio(s.aspectRatio))
                .alignToBaseline(s.verticalAlign == null || s.verticalAlign.isBlank()
                        || "unset".equalsIgnoreCase(s.verticalAlign) || "baseline".equalsIgnoreCase(s.verticalAlign))
                .alignContent(alignment(s.alignContent)).alignItems(alignment(s.alignItems)).alignSelf(alignment(s.alignSelf))
                .justifyContent(alignment(s.justifyContent)).justifyItems(alignment(s.justifyItems)).justifySelf(alignment(s.justifySelf))
                .contentBasis("content".equals(s.flexBasis))
                .flex(FlexStyle.builder().direction(keyword(s.flexDirection, FlexStyle.Direction.ROW))
                        .wrap(keyword(s.flexWrap, FlexStyle.Wrap.NOWRAP)).rowGap(rowGap).columnGap(columnGap)
                        .basis(s.flexBasisLength().toLength()).grow(number(s.flexGrow, 0)).shrink(number(s.flexShrink, 1))
                        .order(order(s.order)).build());
        boolean gridParticipant = s.isGridDisplay()
                || element.parentElement != null && element.parentElement.getComputedStyle().isGridDisplay();
        if (gridParticipant || hasGridContainingBlock(element, s)) builder.template(GridSyntax.compile(s));
        if (gridParticipant)
            builder.gridAutoFlow(autoFlow(s.gridAutoFlow))
                    .grid(GridStyle.builder().rowGap(rowGap).columnGap(columnGap).build());
        if ("table-cell".equals(s.display))
            builder.table(new TableStyle(TableStyle.Layout.AUTO, span(element, "colspan", 1000), span(element, "rowspan", 65534)));
        return builder.build();
    }

    static int span(Element cell, String name, int limit) {
        if (!"TD".equalsIgnoreCase(cell.tagName) && !"TH".equalsIgnoreCase(cell.tagName)) return 1;
        String raw = cell.getAttribute(name);
        if (raw == null) return 1;
        int i = 0;
        while (i < raw.length() && " \t\n\r\f".indexOf(raw.charAt(i)) >= 0) i++;
        if (i < raw.length() && raw.charAt(i) == '+') i++;
        int start = i, value = 0;
        while (i < raw.length() && raw.charAt(i) >= '0' && raw.charAt(i) <= '9') {
            value = Math.min(limit, value * 10 + raw.charAt(i++) - '0');
        }
        if (i == start || (value == 0 && "colspan".equals(name))) return 1;
        return value;
    }

    private static boolean usesNormalLineHeight(Element element) {
        if (element == null) return true;
        for (Element current : element.getRouteArray()) {
            String lineHeight = current.getComputedStyle().lineHeight;
            if (lineHeight == null || lineHeight.isBlank() || "unset".equalsIgnoreCase(lineHeight)) continue;
            return "normal".equalsIgnoreCase(lineHeight);
        }
        return true;
    }

    private static boolean isTextBaselineControl(Element element) {
        if (element == null || element.tagName == null) return false;
        return switch (element.tagName.trim().toUpperCase()) {
            case "BUTTON", "INPUT", "SELECT", "TEXTAREA" -> true;
            default -> false;
        };
    }

    private static boolean requiresIndependentInlinePaint(Element element) {
        if (element == null) return false;
        Style style = element.getComputedStyle();
        String position = style.position == null ? "static" : style.position.trim().toLowerCase();
        String zIndex = style.zIndex == null ? "auto" : style.zIndex.trim().toLowerCase();
        if (!"static".equals(position) || !"auto".equals(zIndex)) return true;

        var box = Box.of(element).sides();
        if (box.padding().horizontal() != 0 || box.padding().vertical() != 0
                || box.border().horizontal() != 0 || box.border().vertical() != 0
                || box.margin().horizontal() != 0 || box.margin().vertical() != 0
                || box.isMarginAuto("left") || box.isMarginAuto("right")
                || box.isMarginAuto("top") || box.isMarginAuto("bottom")) {
            return true;
        }

        return hasPaintValue(style.backgroundColor, "transparent")
                || hasPaintValue(style.backgroundImage, "none")
                || hasPaintValue(style.boxShadow, "none")
                || hasPaintValue(style.transform, "none")
                || hasPaintValue(style.rotate, "none")
                || hasPaintValue(style.filter, "none")
                || hasPaintValue(style.clipPath, "none")
                || !isDefaultOpacity(style.opacity);
    }

    private static boolean hasPaintValue(String raw, String emptyValue) {
        if (raw == null || raw.isBlank()) return false;
        String value = raw.trim().toLowerCase();
        return !"unset".equals(value) && !"initial".equals(value) && !emptyValue.equals(value);
    }

    private static boolean isDefaultOpacity(String raw) {
        if (raw == null || raw.isBlank() || "unset".equalsIgnoreCase(raw) || "initial".equalsIgnoreCase(raw)) {
            return true;
        }
        Double opacity = Size.parseNumber(raw);
        return opacity != null && Math.abs(opacity - 1.0d) < 0.0001d;
    }

}
