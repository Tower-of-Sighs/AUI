package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.content.LineBox;
import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricityui.element.AbstractText;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.init.Node;
import com.sighs.apricityui.style.Text;
import com.sighs.apricityui.style.Interaction;
import com.sighs.apricityui.util.TextMetrics;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** AUI view of AL's local line and fragment geometry, with host font caret stops. */
public final class TextFlowGeometry {
    private static final TextFlowGeometry EMPTY = new TextFlowGeometry(List.of(), Map.of());

    private final List<Line> lines;
    private final Map<Element, List<InlineSlice>> slices;

    private TextFlowGeometry(List<Line> lines, Map<Element, List<InlineSlice>> slices) {
        this.lines = List.copyOf(lines);
        this.slices = slices;
    }

    public List<Line> lines() {
        return lines;
    }

    /** Supports explicit drawing and synthetic events before the first document frame. */
    public static TextFlowGeometry of(Element element) {
        if (element == null) return EMPTY;
        return element.getLayout().textFlow();
    }

    /** The same visual line may cover several ancestors. All slices use its content origin. */
    public record InlineSlice(Line line, LineBox.InlineBox box, boolean visible) {}

    public List<InlineSlice> slicesOf(Element inline) {
        return slices.getOrDefault(inline, List.of());
    }

    /** Reuse the formatting context's breaks, baselines and caret stops in the inline's local coordinates. */
    private TextFlowGeometry forInline(Element element) {
        var covered = slicesOf(element);
        if (covered.isEmpty()) return EMPTY;
        double dx = -covered.get(0).box().ownerContentX();
        double dy = -covered.get(0).box().ownerContentY();
        List<Line> result = new ArrayList<>(covered.size());
        for (var slice : covered) {
            var line = slice.line();
            var box = slice.box();
            var parts = new ArrayList<Fragment>(box.endFragment() - box.startFragment());
            for (int i = box.startFragment(); i < box.endFragment(); i++) {
                parts.add(line.fragments().get(i).translated(dx, dy));
            }
            result.add(new Line(box.bounds().x() + dx, line.y() + dy, box.bounds().width(), line.height(),
                    line.baseline() + dy, parts, line.baselineAnchor()));
        }
        return new TextFlowGeometry(result, Map.of());
    }

    static TextFlowGeometry measure(Element element) {
        if (element == null || element instanceof AbstractText) return EMPTY;
        Element root = NormalFlow.formattingContext(element);
        if (root != element) return of(root).forInline(element);

        AuiLayoutBridge.Input input = AuiLayoutBridge.input(element);
        List<LineBox> sourceLines = input.bridge.tree.getInlineLayout(input.id).lines();
        if (sourceLines.isEmpty()) return EMPTY;

        List<Line> lines = new ArrayList<>(sourceLines.size());
        Map<Element, List<InlineSlice>> slices = null;
        int clamp = Text.resolveLineClamp(element);
        var style = element.getComputedStyle();
        boolean ellipsis = "ellipsis".equalsIgnoreCase(style.textOverflow)
                && style.overflowX() != Interaction.Overflow.VISIBLE;
        double width = ellipsis ? Box.of(element).innerSize().width() : 0;
        for (LineBox sourceLine : sourceLines) {
            var lineBounds = sourceLine.bounds();
            List<Fragment> fragments = new ArrayList<>(sourceLine.fragments().size());
            for (LineBox.Fragment sourceFragment : sourceLine.fragments()) {
                Element owner = sourceFragment.owner() == null
                        ? element : input.bridge.tree.getOwner(sourceFragment.owner());
                Node source = sourceFragment.source() instanceof Node node ? node : owner;
                Text text = sourceFragment.text() == null
                        ? null : AuiLayoutBridge.text(sourceFragment.text());
                String content = sourceFragment.content();
                var bounds = sourceFragment.bounds();
                Advances advances = text == null || sourceFragment.atomic() || content.isEmpty()
                        ? Advances.EMPTY : Advances.measure(text, content, bounds.width());
                String paint = content;
                if (clamp > 0 && lines.size() >= clamp) {
                    paint = "";
                } else if (ellipsis && text != null && !content.isEmpty()) {
                    boolean truncated = clamp > 0 && lines.size() == clamp - 1 && sourceLines.size() > clamp;
                    boolean force = truncated && sourceFragment == sourceLine.fragments().get(sourceLine.fragments().size() - 1);
                    if (force || !sourceFragment.text().whiteSpace.allowsSoftWrap()) {
                        paint = TextMetrics.ellipsize(text, content, width - Math.max(0, bounds.x()), force);
                    }
                }
                fragments.add(new Fragment(source, owner, text, content, paint, sourceFragment.start(), sourceFragment.end(),
                        bounds.x(), bounds.y(), bounds.width(), bounds.height(), sourceFragment.baseline(),
                        sourceFragment.atomic(), advances));
            }
            Line line = new Line(lineBounds.x(), lineBounds.y(), lineBounds.width(), lineBounds.height(),
                    sourceLine.baseline(), fragments, usesMixedFonts(fragments));
            lines.add(line);
            for (var box : sourceLine.inlineBoxes()) {
                if (slices == null) slices = new IdentityHashMap<>();
                var owner = input.bridge.tree.getOwner(box.owner());
                slices.computeIfAbsent(owner, ignored -> new ArrayList<>())
                        .add(new InlineSlice(line, box, clamp <= 0 || lines.size() <= clamp));
            }
        }
        if (slices != null) slices.replaceAll((owner, list) -> List.copyOf(list));
        return new TextFlowGeometry(lines, slices == null ? Map.of() : slices);
    }

    private static boolean usesMixedFonts(List<Fragment> fragments) {
        int backends = 0;
        for (var part : fragments) {
            if (part.atomic() || part.paintContent().isBlank()) continue;
            String family = part.text().fontFamily;
            backends |= family == null || family.equals("unset") ? 1 : 2;
        }
        return backends == 3;
    }

    public record Line(double x, double y, double width, double height, double baseline,
                       List<Fragment> fragments, boolean baselineAnchor) {
        public Line {
            fragments = List.copyOf(fragments);
        }
    }

    /** One AL text or atomic fragment. Offsets are UTF-16 source offsets. */
    public record Fragment(Node source, Element owner, Text text, String content, String paintContent, int start, int end,
                           double x, double y, double width, double height, double baseline,
                           boolean atomic, Advances advances) {
        public Fragment {
            content = content == null ? "" : content;
            advances = advances == null ? Advances.EMPTY : advances;
        }

        Fragment translated(double dx, double dy) {
            if (dx == 0 && dy == 0) return this;
            return new Fragment(source, owner, text, content, paintContent, start, end,
                    x + dx, y + dy, width, height, baseline + dy, atomic, advances);
        }

        /** A synthetic ellipsis has no corresponding selection or caret stops. */
        public int selectableLength() {
            return paintContent.equals(content) ? content.length() : Math.max(0, paintContent.length() - 3);
        }

        /** The selectable painted range excludes source characters consumed as breaks or collapsed space. */
        public int paintedEnd() {
            return Math.min(end, start + content.length());
        }
    }

    /** Pixel stops indexed by UTF-16 offsets; never returns the middle of a surrogate pair. */
    public static final class Advances {
        private static final Advances EMPTY = new Advances(new int[]{0}, new double[]{0});

        private final int[] offsets;
        private final double[] positions;

        private Advances(int[] offsets, double[] positions) {
            this.offsets = offsets;
            this.positions = positions;
        }

        public static Advances measure(Text text, String line, double width) {
            MeasurementScope.recordMeasurement();
            int count = line.codePointCount(0, line.length());
            int[] offsets = new int[count + 1];
            double[] positions = new double[count + 1];
            for (int i = 1, start = 0; i <= count; i++) {
                int end = start + Character.charCount(line.codePointAt(start));
                offsets[i] = end;
                double advance = Text.measureLine(text, line.substring(start, end));
                double stroke = i == 1 ? 0 : text.strokeWidth * 2;
                positions[i] = positions[i - 1] + Math.max(0, advance - stroke);
                start = end;
            }
            if (positions[count] > 0) {
                double scale = Math.max(0, width) / positions[count];
                for (int i = 1; i <= count; i++) positions[i] *= scale;
            }
            return new Advances(offsets, positions);
        }

        public int offsetAt(double x) {
            int hi = positions.length - 1;
            if (x <= 0) return 0;
            if (x >= positions[hi]) return offsets[hi];
            int lo = 0;
            while (lo + 1 < hi) {
                int mid = (lo + hi) >>> 1;
                if (positions[mid] < x) lo = mid;
                else hi = mid;
            }
            return x - positions[lo] <= positions[hi] - x ? offsets[lo] : offsets[hi];
        }

        public double xAt(int offset) {
            int index = Arrays.binarySearch(offsets, offset);
            if (index < 0) index = Math.max(0, -index - 2);
            return positions[index];
        }
    }
}
