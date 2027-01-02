package com.sighs.apricityui.layout;

import com.sighs.apricityui.style.AuiTextLayout;
import com.sighs.apricitytext.api.Caret;
import com.sighs.apricitytext.api.CaretStops;
import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.Fragment;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.TextLine;
import com.sighs.apricityui.dom.TextNode;
import com.sighs.apricityui.element.AbstractText;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.init.Node;
import com.sighs.apricityui.style.Text;
import com.sighs.apricityui.util.TextMetrics;

import java.util.ArrayList;
import java.util.List;

/** Local text geometry. Document transforms and scrolling do not invalidate its lines. */
public final class TextFlowGeometry {
    private static final TextFlowGeometry EMPTY = new TextFlowGeometry(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    private final List<NormalFlow.TextRunLayout> runs;
    private final List<Line> lines;
    private final List<Layout.DirectTextLayout> direct;
    private final List<DirectLine> directLines;
    private final List<LeafLine> leaf;
    private final List<NormalFlow.Decoration> decorations;
    private final List<Element> hiddenObjects;
    public record Placement(LayoutResult result, double top) {}
    private final List<Placement> paragraphs;
    public List<Placement> paragraphs() { return paragraphs; }

    public static Element inlineRoot(Element element) {
        Element root = element;
        while (NormalFlow.isInlineTextPaintedByAncestor(root)) root = root.parentElement;
        return root;
    }

    /** Use only committed geometry while painting and building the hit-test index. */
    public static boolean hiddenObject(Element element) {
        if (element == null || element.parentElement == null) return false;
        Element parent = inlineRoot(element.parentElement);
        var flow = parent.getLayout().committedTextFlow();
        return flow != null && flow.hiddenObjects.contains(element);
    }
    public List<NormalFlow.Decoration> decorations() { return decorations; }

    private TextFlowGeometry(List<NormalFlow.TextRunLayout> runs, List<Line> lines,
                             List<Layout.DirectTextLayout> direct, List<DirectLine> directLines,
                             List<LeafLine> leaf, List<NormalFlow.Decoration> decorations, List<Element> hiddenObjects,
                             List<Placement> paragraphs) {
        this.paragraphs = paragraphs;
        this.hiddenObjects = hiddenObjects;
        this.decorations = decorations;
        this.runs = runs;
        this.lines = lines;
        this.direct = direct;
        this.directLines = directLines;
        this.leaf = leaf;
    }

    public List<NormalFlow.TextRunLayout> runs() { return runs; }
    public List<Line> lines() { return lines; }
    public List<Layout.DirectTextLayout> direct() { return direct; }
    public List<DirectLine> directLines() { return directLines; }
    public List<LeafLine> leaf() { return leaf; }

    /** Also supports explicit drawing and synthetic events before the first document frame. */
    public static TextFlowGeometry of(Element element) {
        if (element == null) return EMPTY;
        return element.getLayout().textFlow();
    }

    static TextFlowGeometry measure(Element element) {
        if (element instanceof AbstractText) return EMPTY;
        var style = element.getComputedStyle();
        if (style.isFlexDisplay() || style.isGridDisplay()) {
            List<Layout.DirectTextLayout> direct = Layout.computeDirectTextLayouts(element);
            if (direct.isEmpty()) return EMPTY;
            List<DirectLine> directLines = new ArrayList<>();
            int base = 0;
            for (Layout.DirectTextLayout layout : direct) {
                Text text = layout.text();
                if (text == null || text.content == null) continue;
                LayoutResult result = layout.result();
                var content = AuiTextLayout.renderedLines(result);
                for (int i = 0; i < result.visibleLines().size(); i++) {
                    TextLine line = result.visibleLines().get(i);
                    directLines.add(new DirectLine(layout, i, line.visibleStart(), content.get(i),
                            line.width(), Advances.of(line), base));
                }
                base += text.content.length();
            }
            return new TextFlowGeometry(List.of(), List.of(), List.copyOf(direct),
                    List.copyOf(directLines), List.of(), List.of(), List.of(), List.of());
        }
        boolean aroundFloats = NormalFlow.usesFloatLines(element);
        if (!aroundFloats && (element.getRenderChildNodes().isEmpty() || element.getRenderChildren().isEmpty()
                && element.getRenderChildNodes().stream().anyMatch(n -> n instanceof TextNode t && !t.getTextContent().isEmpty()))) {
            return measureLeaf(element);
        }
        var flow = NormalFlow.textFlow(element);
        var runs = flow.textRuns();
        if (runs.isEmpty() && flow.decorations().isEmpty()
                && element.getRenderChildren().isEmpty()) return measureLeaf(element);
        List<Line> lines = new ArrayList<>(runs.size());
        for (int r = 0; r < runs.size(); r++) {
            var run = runs.get(r);
            if (run.marker() != null) continue;
            lines.add(new Line(run, r, run.lines().get(0), run.sourceStart(), run.x(), run.y(), run.lastLineWidth(),
                    Advances.of(run.result(), run.fragment())));
        }
        return new TextFlowGeometry(runs, List.copyOf(lines), List.of(), List.of(), List.of(), flow.decorations(), flow.hiddenObjects(), flow.paragraphs());
    }

    private static TextFlowGeometry measureLeaf(Element element) {
        Text text = Text.of(element);
        if (text.content == null || text.content.isEmpty() || text.content.codePoints().noneMatch(c -> c != 0xfffc
                && !Character.isWhitespace(c) && !Character.isSpaceChar(c))) return EMPTY;
        Size inner = Box.of(element).innerSize();
        var result = AuiTextLayout.layout(text, text.content, Constraints.width(Math.max(0, inner.width())),
                AuiTextLayout.display(element));
        var rendered = AuiTextLayout.renderedLines(result);
        double top = TextMetrics.computeVerticalOffset(text, inner.height(), result.visibleMeasurement().height());
        List<LeafLine> lines = new ArrayList<>(rendered.size());
        for (int i = 0; i < rendered.size(); i++) {
            var line = result.visibleLines().get(i);
            lines.add(new LeafLine(text, rendered.get(i), line.visibleStart(), line.visibleEnd() - line.visibleStart(),
                    line.x(), top + line.top(), line.width(), Advances.of(line)));
        }
        return new TextFlowGeometry(List.of(), List.of(), List.of(), List.of(), List.copyOf(lines), List.of(), List.of(),
                List.of(new Placement(result, top)));
    }

    public record Line(NormalFlow.TextRunLayout run, int runIndex, String content,
                       int start, double x, double y, double width, Advances advances) {
        public double height() { return run.text().lineHeight; }
        public Node source() { return run.node() == null ? run.owner() : run.node(); }
    }

    public record DirectLine(Layout.DirectTextLayout layout, int lineIndex, int start,
                             String content, double width, Advances advances, int base) {
        @Deprecated
        public DirectLine(Layout.DirectTextLayout layout, int lineIndex, int start, String content, double width, Advances advances) {
            this(layout, lineIndex, start, content, width, advances, 0);
        }
        public TextLine line() { return layout.result().visibleLines().get(lineIndex); }
        public int selectableLength() { return line().visibleEnd() - line().visibleStart(); }
    }

    public record LeafLine(Text text, String content, int start, int selectableLength,
                           double x, double y, double width, Advances advances) {
        public double height() { return text.lineHeight; }
    }

    /** AUI offsets are local to the normalized fragment. AT chooses all legal stops. */
    public static final class Advances {
        private final CaretStops stops;
        private final int start;
        private final double origin;

        private Advances(CaretStops stops, int start, double origin) {
            this.stops = stops;
            this.start = start;
            this.origin = origin;
        }

        public static Advances slice(TextLine line, int start, double x) {
            return new Advances(line.stops(), start, x);
        }

        public static Advances of(TextLine line) {
            return new Advances(line.stops(), line.visibleStart(), line.x());
        }

        public static Advances of(LayoutResult result, Fragment part) {
            var boundaries = result.prepared().displayBoundaries().graphemes();
            var direct = CaretStops.consecutive(part, result.prepared().boundaries().edits(), boundaries);
            if (direct != null) return new Advances(direct, part.range().start(), part.originX());
            var stops = new ArrayList<CaretStops.Stop>();
            int offset = part.displayRange().start();
            for (int i = 0; i <= part.lastStop() - part.firstStop(); i++) {
                stops.add(new CaretStops.Stop(new Caret(offset), part.xAt(i)));
                offset = boundaries.next(offset);
            }
            return new Advances(new CaretStops(stops), part.displayRange().start(), part.originX());
        }

        /** @deprecated Use the stops on the laid out line. */
        @Deprecated
        public static Advances measure(Text text, String line, double width) {
            LayoutMeasureCache.recordMeasurement();
            return of(AuiTextLayout.singleLine(text, line).lines().get(0));
        }

        public boolean isStop(int offset) {
            int i = stops.lowerBound(start + offset);
            return i < stops.values().size() && stops.values().get(i).caret().offset() == start + offset;
        }

        public int offsetAt(double x) {
            var stop = stops.nearest(x + origin);
            return stop == null ? 0 : Math.max(0, stop.caret().offset() - start);
        }

        public double xAt(int offset) {
            var values = stops.values();
            if (values.isEmpty()) return 0;
            int index = stops.lowerBound(start + offset);
            if (index == values.size() || values.get(index).caret().offset() > start + offset) index--;
            return values.get(Math.max(0, index)).x() - origin;
        }
    }
}
