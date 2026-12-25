package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.content.LineBox;
import com.sighs.apricitylayout.api.geometry.Rect;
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
import java.util.Set;

/** AUI view of AL's local line and fragment geometry, with host font caret stops. */
public final class TextFlowGeometry {
    private static final TextFlowGeometry EMPTY = new TextFlowGeometry(List.of(), Map.of(), Set.of());

    private final List<Line> lines;
    private final Map<Element, List<InlineSlice>> slices;
    private final Set<Element> hiddenObjects;

    private TextFlowGeometry(List<Line> lines, Map<Element, List<InlineSlice>> slices, Set<Element> hiddenObjects) {
        this.lines = List.copyOf(lines);
        this.slices = slices;
        this.hiddenObjects = hiddenObjects;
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
    public record InlineSlice(Line line, LineBox.InlineBox box, Rect paintBounds) {
        public boolean visible() {
            return line.visible() && (box.startFragment() < line.visibleEnd() || line.fragments().isEmpty());
        }
    }

    /** Atomic inlines paint separately. Keep their layout boxes for scrolling and keyboard navigation. */
    public static boolean hidesObject(Element element) {
        Element parent = element.parentElement;
        if (parent == null || !element.getComputedStyle().display.startsWith("inline")) return false;
        Element root = NormalFlow.formattingContext(parent);
        var style = root.getComputedStyle();
        return (!"none".equals(style.lineClamp) || "ellipsis".equalsIgnoreCase(style.textOverflow))
                && of(root).hiddenObjects.contains(element);
    }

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
                    line.baseline() + dy, parts, line.baselineAnchor(), line.clamp(),
                    Math.max(0, Math.min(parts.size(), line.visibleEnd() - box.startFragment())), null));
        }
        return new TextFlowGeometry(result, Map.of(), Set.of());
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
        Set<Element> hiddenObjects = null;
        var style = element.getComputedStyle();
        boolean ellipsis = "ellipsis".equalsIgnoreCase(style.textOverflow)
                && style.overflowX() != Interaction.Overflow.VISIBLE;
        for (LineBox sourceLine : sourceLines) {
            var lineBounds = sourceLine.bounds();
            var cut = ellipsis ? ellipsisCut(element, sourceLine) : null;
            int visibleEnd = sourceLine.clamp() == LineBox.Clamp.HIDDEN ? 0
                    : cut == null ? sourceLine.fragments().size() : cut.end();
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
                boolean visible = fragments.size() < visibleEnd;
                String paint = visible ? content : "";
                int selectable = paint.length();
                if (visible && cut != null && fragments.size() == visibleEnd - 1 && cut.replacement() != null) {
                    paint = cut.replacement();
                    selectable = paint.length() - TextMetrics.ELLIPSIS.length();
                }
                if (!visible && sourceFragment.atomic()) {
                    if (hiddenObjects == null) hiddenObjects = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
                    hiddenObjects.add(owner);
                }
                fragments.add(new Fragment(source, owner, text, content, paint, selectable, sourceFragment.start(), sourceFragment.end(),
                        bounds.x(), bounds.y(), bounds.width(), bounds.height(), sourceFragment.baseline(),
                        sourceFragment.atomic(), advances));
            }
            Line line = new Line(lineBounds.x(), lineBounds.y(), lineBounds.width(), lineBounds.height(),
                    sourceLine.baseline(), fragments, usesMixedFonts(fragments), sourceLine.clamp(), visibleEnd,
                    cut == null ? null : cut.marker());
            lines.add(line);
            for (var box : sourceLine.inlineBoxes()) {
                if (slices == null) slices = new IdentityHashMap<>();
                var owner = input.bridge.tree.getOwner(box.owner());
                slices.computeIfAbsent(owner, ignored -> new ArrayList<>())
                        .add(new InlineSlice(line, box, cut == null ? box.bounds() : cut.paintBounds(box)));
            }
        }
        if (slices != null) slices.replaceAll((owner, list) -> List.copyOf(list));
        return new TextFlowGeometry(lines, slices == null ? Map.of() : slices,
                hiddenObjects == null ? Set.of() : hiddenObjects);
    }

    /** A marker following an object or on an empty line has no source characters or caret stops. */
    public record Marker(double x, double y) {}

    private record Cut(int end, String replacement, Marker marker, double edge, boolean rtl) {
        // A decorated inline may extend over a suppressed sibling or the root's marker.
        // Narrow only the painted and clickable slice. Keep the complete box for layout.
        Rect paintBounds(LineBox.InlineBox box) {
            Rect bounds = box.bounds();
            if (box.startFragment() >= end || box.endFragment() < end) return bounds;
            if (rtl && edge > bounds.x()) return new Rect(edge, bounds.y(), bounds.right() - edge, bounds.height());
            if (!rtl && edge < bounds.right()) return new Rect(bounds.x(), bounds.y(), edge - bounds.x(), bounds.height());
            return bounds;
        }
    }

    private static Cut ellipsisCut(Element root, LineBox line) {
        if (line.clamp() == LineBox.Clamp.HIDDEN) return null;
        var parts = line.fragments();
        double left = line.availableLeft(), right = line.availableRight();
        if (line.clamp() != LineBox.Clamp.LAST_VISIBLE) {
            if (line.bounds().right() <= right && line.bounds().x() >= left) return null;
            if (parts.stream().noneMatch(part -> part.text() != null && !part.text().whiteSpace.allowsSoftWrap())) return null;
        }
        Text text = Text.of(root);
        boolean rtl = text.isRtl();
        // Reserve the marker once, walking back over any trailing objects or short runs that cannot fit.
        for (int i = parts.size() - 1; i >= 0; i--) {
            var part = parts.get(i);
            if (rtl ? part.bounds().right() <= left : part.bounds().x() >= right) continue;
            if (part.atomic() || rtl) {
                double edge = rtl ? part.bounds().x() : part.bounds().right();
                for (var box : line.inlineBoxes()) {
                    if (box.endFragment() != i + 1) continue;
                    edge = rtl ? Math.min(edge, box.bounds().x()) : Math.max(edge, box.bounds().right());
                }
                var marker = marker(text, line, edge);
                if (marker != null) return new Cut(i + 1, null, marker, edge, rtl);
            }
            if (!part.atomic() && !part.content().isEmpty()) {
                Text font = AuiLayoutBridge.text(part.text());
                double x = part.bounds().x();
                double limit = rtl ? Math.min(right, part.bounds().right()) : right;
                String painted = TextMetrics.ellipsize(font, part.content(), limit - Math.max(left, x));
                if (!painted.isEmpty()) {
                    double edge = rtl ? x : x + Text.measureLine(font, painted);
                    return new Cut(i + 1, painted, null, edge, rtl);
                }
            }
        }
        double start = rtl ? Math.min(right, line.bounds().right()) : Math.max(left, line.bounds().x());
        return new Cut(0, null, marker(text, line, start), start, rtl);
    }

    private static Marker marker(Text text, LineBox line, double edge) {
        double width = Text.measureLine(text, TextMetrics.ELLIPSIS);
        double x = text.isRtl() ? edge - width : edge;
        if (x < line.availableLeft() || x + width > line.availableRight()) return null;
        return new Marker(x, Math.max(line.bounds().y(), line.baseline() - Text.renderedBaselineOffset(text)));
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
                       List<Fragment> fragments, boolean baselineAnchor, LineBox.Clamp clamp, int visibleEnd, Marker marker) {
        public Line {
            fragments = List.copyOf(fragments);
        }

        public boolean visible() { return clamp != LineBox.Clamp.HIDDEN; }

        public List<Fragment> visibleFragments() {
            if (visibleEnd == 0) return List.of();
            return visibleEnd == fragments.size() ? fragments : fragments.subList(0, visibleEnd);
        }
    }

    /** One AL text or atomic fragment. Offsets are UTF-16 source offsets. */
    public record Fragment(Node source, Element owner, Text text, String content, String paintContent,
                           int selectableLength, int start, int end,
                           double x, double y, double width, double height, double baseline,
                           boolean atomic, Advances advances) {
        public Fragment {
            content = content == null ? "" : content;
            advances = advances == null ? Advances.EMPTY : advances;
        }

        Fragment translated(double dx, double dy) {
            if (dx == 0 && dy == 0) return this;
            return new Fragment(source, owner, text, content, paintContent, selectableLength, start, end,
                    x + dx, y + dy, width, height, baseline + dy, atomic, advances);
        }

        /** End of the full line fragment before clamping, excluding consumed breaks and collapsed space. */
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
