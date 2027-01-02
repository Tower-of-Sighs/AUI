package com.sighs.apricitytext.internal;

import com.sighs.apricitytext.api.NormalizedText;
import com.sighs.apricitytext.api.ParagraphStyle;
import com.sighs.apricitytext.api.WrapStyle;
import com.sighs.apricitytext.api.Boundaries;
import com.sighs.apricitytext.api.Caret;
import com.sighs.apricitytext.api.Caret.Affinity;
import com.sighs.apricitytext.api.CaretStops;
import com.sighs.apricitytext.api.CaretStops.Stop;
import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.Direction;
import com.sighs.apricitytext.api.DisplayOptions;
import com.sighs.apricitytext.api.FontKey;
import com.sighs.apricitytext.api.FontMetrics;
import com.sighs.apricitytext.api.Fragment;
import com.sighs.apricitytext.api.InlineBox;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.LineArea;
import com.sighs.apricitytext.api.MeasuredRun;
import com.sighs.apricitytext.api.Measurement;
import com.sighs.apricitytext.api.Offsets;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.PreparedParagraph;
import com.sighs.apricitytext.api.PreparedParagraph.Run;
import com.sighs.apricitytext.api.Range;
import com.sighs.apricitytext.api.Rect;
import com.sighs.apricitytext.api.RunStyle;
import com.sighs.apricitytext.api.SourceSlice;
import com.sighs.apricitytext.api.TextLine;
import com.sighs.apricitytext.api.TextLine.AreaDiagnostic;
import com.sighs.apricitytext.api.Truncation.Marker;
import com.sighs.apricitytext.api.WrapStyle.WhiteSpace;
import com.sighs.apricitytext.spi.BoundaryAnalyzer;
import com.sighs.apricitytext.spi.FontMeasurer;
import com.sighs.apricitytext.spi.LineAreaProvider;
import com.sighs.apricitytext.spi.MeasureRequest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Measured source text, indexed by whole grapheme. All arrays are private to the snapshot. */
public final class MeasurementPlan {
    private record Segment(int start, int end, Run run, InlineMetrics metrics, double tabStep) {}

    private final Paragraph paragraph;
    private final Projection projection;
    private final String text;
    private final Boundaries boundaries;
    private final int[] offsets;
    private final Segment[] segments;
    private final double[] advances;
    private final int[] nextTab;
    private final WrapRules.Break[] breaks;
    private final List<Run> runs;
    private final InlineMetrics strut;
    private final double xHeight;
    private final InlineSpans spans;

    public Paragraph paragraph() { return paragraph; }
    public Boundaries boundaries() { return projection.original; }
    public Boundaries displayBoundaries() { return boundaries; }
    public String displayText() { return text; }
    public Range sourceRange(Range range) { return projection.sourceRange(range); }
    public int displayOffset(int raw, boolean trailing) { return projection.displayOffset(raw, trailing); }
    public List<Run> runs() { return runs; }

    private int raw(int index) { return projection.sourceOffset(offsets[index]); }

    private int index(int displayOffset) {
        return Arrays.binarySearch(offsets, displayOffset);
    }

    /** Selection snaps outward at an interior UTF-16 offset, including collapsed whitespace. */
    public Rect selectionRect(Fragment fragment, Range range) {
        int start = index(fragment.displayRange().start());
        int from = start;
        int to = start + fragment.lastStop() - fragment.firstStop();
        if (range.start() > fragment.range().start()) {
            from = index(projection.displayOffset(range.start(), false));
            if (from < 0) from = -from - 2;
        }
        if (range.end() < fragment.range().end()) {
            to = index(projection.displayOffset(range.end(), true));
            if (to < 0) to = -to - 1;
        }
        double left = fragment.xAt(from - start);
        double right = fragment.xAt(to - start);
        return fragment.bounds().clipX(Math.min(left, right), Math.max(left, right));
    }

    private CaretStops stops(List<Fragment> fragments, double x, int start) {
        if (fragments.size() == 1) {
            var direct = CaretStops.consecutive(fragments.get(0), projection.original.edits(), boundaries.edits());
            if (direct != null) return direct;
        }
        List<Stop> stops = new ArrayList<>();
        if (fragments.isEmpty() && projection.original.edits().contains(raw(start))) {
            stops.add(new Stop(new Caret(raw(start)), x));
        }
        int at = start;
        for (Fragment fragment : fragments) {
            int count = fragment.lastStop() - fragment.firstStop();
            for (int i = 0; i <= count; i++) {
                int offset = raw(at + i);
                if (!projection.original.edits().contains(offset) || !boundaries.edits().contains(offsets[at + i])) continue;
                double position = fragment.xAt(i);
                if (i == 0 && !stops.isEmpty()) {
                    Stop previous = stops.get(stops.size() - 1);
                    if (previous.caret().offset() == offset && Math.abs(previous.x() - position) < 1e-9) {
                        stops.remove(stops.size() - 1);
                    }
                }
                Affinity affinity = i == count ? Affinity.UPSTREAM : Affinity.DOWNSTREAM;
                stops.add(new Stop(new Caret(offset, affinity), position));
            }
            at += count;
        }
        return new CaretStops(stops);
    }

    /** Run the same projection without resolving a font or constructing line boxes. */
    public static NormalizedText normalize(String input, WhiteSpace mode) {
        List<Range> sources = new ArrayList<>();
        List<Range> skipped = new ArrayList<>();
        String text = normalize(input, mode, sources, skipped);
        return new NormalizedText(text, sources, skipped);
    }

    public static String normalizeContent(String input, WhiteSpace mode) {
        return normalize(input, mode, null, null);
    }

    private static String normalize(String input, WhiteSpace mode, List<Range> sources, List<Range> skipped) {
        var style = new ParagraphStyle(new RunStyle(new FontKey("plain", 1)), new WrapStyle(mode));
        var p = new Projection(Paragraph.plain(style, input), BoundaryAnalyzer.unicode17());
        StringBuilder normalized = null;
        for (int i = 0; i < p.text.length(); i++) {
            char c = p.text.charAt(i);
            boolean trim = mode.collapses() && c == ' ' && p.display.graphemes().contains(i + 1)
                    && (i == 0 || i + 1 == p.text.length() || p.text.charAt(i - 1) == '\n' || p.text.charAt(i + 1) == '\n');
            if (sources != null) {
                (trim ? skipped : sources).add(new Range(p.sourceOffset(i), p.sourceOffset(i + 1)));
            }
            if (trim) {
                if (normalized == null) normalized = new StringBuilder(p.text.length()).append(p.text, 0, i);
            } else if (normalized != null) normalized.append(c);
        }
        return normalized == null ? p.text : normalized.toString();
    }

    public MeasurementPlan(Paragraph paragraph, BoundaryAnalyzer analyzer, FontMeasurer fonts) {
        this.paragraph = paragraph;
        projection = new Projection(paragraph, analyzer);
        text = projection.text;
        boundaries = projection.display;
        offsets = boundaries.graphemes().toArray();
        segments = new Segment[offsets.length - 1];
        advances = new double[offsets.length];
        breaks = new WrapRules.Break[offsets.length];
        WrapRules rules = new WrapRules(projection, paragraph.style().hyphenBreak());
        for (int i = 1; i < segments.length; i++) {
            breaks[i] = rules.between(offsets[i - 1], offsets[i]);
        }
        Map<FontKey, MeasuredRun> spaces = new HashMap<>();

        List<Run> measured = new ArrayList<>();
        List<SourceSlice> sources = paragraph.sources();
        RunStyle root = paragraph.style().defaultStyle();
        FontMetrics rootMetrics = null;
        int source = 0;
        for (int start = 0; start < segments.length; ) {
            while (sources.get(source).range().end() <= projection.sourceOffset(offsets[start])) source++;
            SourceSlice current = sources.get(source);
            if (boundaries.mandatoryBreaks().contains(offsets[start + 1])) {
                advances[start + 1] = advances[start];
                start++;
                continue;
            }
            if (current.kind() == SourceSlice.Kind.OBJECT) {
                InlineBox box = current.box();
                segments[start] = new Segment(start, start + 1, null, InlineMetrics.object(box), 0);
                advances[start + 1] = advances[start] + box.width();
                start++;
                continue;
            }

            // Start a new measurement only on a grapheme boundary with changed metrics.
            RunStyle style = current.style();
            if (special(start)) {
                double tab = 0;
                InlineMetrics metrics = null;
                if (text.charAt(offsets[start]) == '\t') {
                    MeasuredRun space = spaces.computeIfAbsent(style.font(), font -> space(fonts, font));
                    if (style.font().equals(root.font())) rootMetrics = space.metrics();
                    metrics = InlineMetrics.text(style, space.metrics());
                    tab = Math.max(0, 8 * (space.width() + style.letterSpacing()));
                }
                segments[start] = new Segment(start, start + 1, null, metrics, tab);
                advances[start + 1] = advances[start];
                start++;
                continue;
            }
            int end = start + 1;
            while (end < segments.length && !boundaries.mandatoryBreaks().contains(offsets[end + 1]) && !special(end)) {
                while (sources.get(source).range().end() <= projection.sourceOffset(offsets[end])) source++;
                SourceSlice next = sources.get(source);
                if (next.kind() != SourceSlice.Kind.TEXT || !next.style().equals(style)) break;
                end++;
            }
            MeasuredRun metrics = request(fonts, style.font(), start, end);
            if (rootMetrics == null && style.font().equals(root.font())) rootMetrics = metrics.metrics();
            Range displayRange = new Range(offsets[start], offsets[end]);
            Run run = new Run(projection.sourceRange(displayRange), displayRange, style, metrics);
            measured.add(run);
            Segment segment = new Segment(start, end, run, InlineMetrics.text(style, metrics.metrics()), 0);
            for (int i = start; i < end; i++) {
                segments[i] = segment;
                int n = i - start + 1;
                advances[i + 1] = advances[start] + metrics.position(n) + style.letterSpacing() * n;
            }
            start = end;
        }
        runs = List.copyOf(measured);
        nextTab = spaces.isEmpty() ? null : new int[offsets.length];
        if (nextTab != null) {
            nextTab[segments.length] = segments.length;
            for (int i = segments.length - 1; i >= 0; i--) {
                nextTab[i] = segments[i] != null && segments[i].tabStep() > 0 ? i : nextTab[i + 1];
            }
        }
        if (rootMetrics == null) rootMetrics = request(fonts, root.font(), 0, 0).metrics();
        strut = InlineMetrics.text(root, rootMetrics);
        xHeight = rootMetrics.xHeight();
        spans = new InlineSpans(paragraph, projection, offsets);
    }

    private boolean special(int index) {
        if (offsets[index + 1] != offsets[index] + 1) return false;
        return switch (text.charAt(offsets[index])) {
            case '\t', '\u200B', '\u2060', '\uFEFF', '\u200C', '\u200D' -> true;
            default -> false;
        };
    }

    private MeasuredRun space(FontMeasurer fonts, FontKey font) {
        var style = paragraph.style();
        var request = new MeasureRequest(" ", new Range(0, 1), font, style.language(), style.direction(), Offsets.of(0, 1));
        return checked(fonts, request, 2);
    }

    private MeasuredRun request(FontMeasurer fonts, FontKey font, int start, int end) {
        Range range = new Range(offsets[start], offsets[end]);
        Offsets stops = boundaries.graphemes().slice(range);
        var style = paragraph.style();
        MeasureRequest request = new MeasureRequest(text, range, font, style.language(), style.direction(), stops);
        return checked(fonts, request, end - start + 1);
    }

    private static MeasuredRun checked(FontMeasurer fonts, MeasureRequest request, int count) {
        MeasuredRun run = Objects.requireNonNull(fonts.measure(request), "Font measurer returned null");
        if (run.stopCount() != count) throw new IllegalArgumentException("Expected one advance per stop");
        Offsets stops = request.stops();
        for (var glyph : run.glyphs()) {
            if (!stops.contains(glyph.cluster().start()) || !stops.contains(glyph.cluster().end())) {
                throw new IllegalArgumentException("Invalid glyph cluster");
            }
        }
        return run;
    }

    public Measurement measure(Constraints constraints, FontMeasurer fonts) {
        return new Pass(constraints, fonts, null, 0).compute();
    }

    /** Both intrinsic measurement and final line output go through the same break decisions. */
    public LayoutResult layout(PreparedParagraph prepared, Constraints constraints, FontMeasurer fonts,
                               DisplayOptions options, long revision) {
        double intrinsic = constraints == Constraints.minContent() ? prepared.minimum().width() : prepared.natural().width();
        var lines = new ArrayList<TextLine>();
        Pass pass = new Pass(constraints, fonts, lines, intrinsic);
        Measurement full = pass.compute();
        return Visibility.apply(prepared, revision, full, List.copyOf(lines), options, pass::ellipsize);
    }

    private boolean space(int i) {
        return offsets[i + 1] == offsets[i] + 1 && WrapRules.space(text.charAt(offsets[i]));
    }

    private boolean collapsible(int i) {
        return space(i) && projection.at(offsets[i]).whiteSpace().collapses();
    }

    private record Cut(int next, int visible, double width, double fit) {}

    private record MarkerShape(String text, RunStyle style, MeasuredRun run, double width, InlineMetrics metrics) {}

    private static double tabEnd(double x, double step) {
        return (Math.floor(x / step) + 1) * step;
    }

    private final class Pass {
        private static final int MAX_CLEARANCES = 256;
        private final FontMeasurer fonts;
        private final List<TextLine> output;
        private InlineSpans.Cursor boxes;
        private final boolean minimum;
        private final boolean natural;
        private final LineArea fixed;
        private final InlineMetrics.Line lineMetrics = new InlineMetrics.Line(strut, xHeight);
        private final Widths widths = new Widths();
        private final LineAreaProvider provider;
        private double limit;
        private double width;
        private double height;
        private int lines;
        private int sourceIndex;
        // Carry the next regular stop across emergency cuts, even for very long words.
        private int stop;
        private int fitted;
        // A cut depends on both shaping edges. Only committed fragments retain their measured runs.
        private Map<Range, Run> cuts;
        private Map<RunStyle, MarkerShape> markers;

        Pass(Constraints constraints, FontMeasurer fonts, List<TextLine> output, double intrinsicWidth) {
            this.fonts = fonts;
            this.output = output;
            boxes = output == null ? null : spans.new Cursor();
            minimum = constraints == Constraints.minContent();
            natural = constraints == Constraints.maxContent();
            fixed = new LineArea(0, constraints instanceof Constraints.Width w ? w.pixels() : intrinsicWidth);
            provider = constraints instanceof Constraints.Areas areas ? areas.provider() : null;
        }

        Measurement compute() {
            int start = 0;
            for (int i = 0; i <= segments.length; i++) {
                if (i == segments.length || segments[i] == null) {
                    paragraphLine(start, i, i < segments.length);
                    start = i + 1;
                }
            }
            return new Measurement(width, height, lines);
        }

        private void paragraphLine(int rawStart, int end, boolean hard) {
            int start = rawStart;
            while (start < end && collapsible(start)) start++;
            int last = end;
            while (last > start && collapsible(last - 1)) last--;
            if (start == last && !hard && !paragraph.style().preserveEmptyLines()
                    && spans.width(rawStart, end) + spans.trailing(end) == 0) return;
            stop = start;
            do {
                int next = place(rawStart, start, last, hard ? end + 1 : end, hard);
                if (next == last) return;
                rawStart = start = next;
                while (start < last && collapsible(start)) start++;
            } while (start < last);
        }

        private int place(int rawStart, int start, int last, int next, boolean hard) {
            double indent = lines == 0 ? paragraph.style().indent() : 0;
            double probe = strut.height();
            LineArea area = area(probe);
            int clearances = 0;
            while (true) {
                limit = Math.max(0, area.width() - indent);
                Cut cut = choose(rawStart, start, last, next, hard);
                InlineMetrics.Line metrics = metrics(start, cut.visible);
                if (provider != null && metrics.height() > probe) {
                    // Keep the intersection even if moving the tall box off this line shortens it again.
                    probe = metrics.height();
                    LineArea taller = area(probe);
                    double left = Math.max(area.left(), taller.left());
                    double right = Math.max(left, Math.min(area.right(), taller.right()));
                    double previousWidth = area.width();
                    area = new LineArea(left, right, Math.min(area.nextY(), taller.nextY()));
                    if (area.width() < previousWidth) {
                        stop = start;
                        continue;
                    }
                }
                AreaDiagnostic diagnostic = AreaDiagnostic.NONE;
                if (provider != null && !fits(cut.fit, cut.visible) && Double.isFinite(area.nextY())) {
                    if (area.nextY() <= height) {
                        diagnostic = AreaDiagnostic.NON_ADVANCING_NEXT_Y;
                    } else if (clearances >= MAX_CLEARANCES) {
                        diagnostic = AreaDiagnostic.RETRY_LIMIT;
                    } else {
                        height = area.nextY();
                        probe = strut.height();
                        area = area(probe);
                        clearances++;
                        stop = start;
                        continue;
                    }
                }

                boolean terminal = cut.next == last;
                if (output != null) {
                    double x = alignedX(area, indent, cut.fit);
                    int consumed = terminal ? next : cut.next;
                    var fragments = fragments(start, cut.visible, x, spans.width(rawStart, start), metrics);
                    int logicalEnd = terminal && hard ? consumed - 1 : consumed;
                    output.add(new TextLine(raw(rawStart), raw(start), raw(cut.visible), raw(logicalEnd), raw(consumed),
                            new Range(offsets[start], offsets[cut.visible]), terminal && hard, cut.width, cut.fit,
                            metrics.height(), x, height, height + metrics.baseline(), area, diagnostic,
                            fragments, boxes.boxes(rawStart, start, cut.visible, consumed, terminal && !hard, fragments, x,
                                    height + metrics.baseline(), strut), stops(fragments, x + spans.width(rawStart, start), start)));
                }
                width = Math.max(width, (minimum ? cut.fit : cut.width) + indent);
                height += metrics.height();
                lines++;
                // Future lines cannot reuse a shaping request starting before the committed cut.
                if (cuts != null) cuts.keySet().removeIf(range -> range.start() < cut.next);
                return cut.next;
            }
        }

        private LineArea area(double probe) {
            return provider == null ? fixed : Objects.requireNonNull(provider.area(lines, height, probe));
        }

        private double alignedX(LineArea area, double indent, double fit) {
            boolean rtl = paragraph.style().direction() == Direction.RTL;
            double left = area.left() + (rtl ? 0 : indent);
            double spare = area.width() - indent - fit;
            if (spare < 0) return rtl ? left + spare : left;
            return left + switch (paragraph.style().align()) {
                case START -> rtl ? spare : 0;
                case END -> rtl ? 0 : spare;
                case RIGHT -> spare;
                case LEFT -> 0;
                case CENTER -> spare * 0.5;
            };
        }

        private Cut choose(int rawStart, int start, int last, int next, boolean hard) {
            // Trim the whitespace glyphs, but retain any inline edges they carried.
            double leading = spans.width(rawStart, start);
            double trailing = spans.width(last, next) + (hard ? 0 : spans.trailing(next));
            if (start == last) return new Cut(last, last, leading + trailing, leading + trailing);
            widths.reset(start, leading);
            double estimate = advances[last] - advances[start] + spans.width(rawStart, last) + trailing;
            if (natural || !minimum && nextTab == null && fits(estimate, last)) {
                double span = widths.to(last) + trailing;
                if (natural || fits(span, last)) return new Cut(last, last, span, span);
            }

            int best = start;
            double bestWidth = 0;
            while (best < last) {
                if (stop <= best || stop < last && !regular(start, stop)) {
                    stop = best + 1;
                    while (stop < last && !regular(start, stop)) stop++;
                    fitted = fittingEnd(best, stop);
                }
                double candidate = widths.to(fitted) + spans.width(fitted, stop) + (stop == last ? trailing : 0);
                boolean overflow = !minimum && !fits(candidate, fitted);
                if (overflow) {
                    if (best > start) break;
                    int cut = emergency(start, fitted);
                    if (cut > start) {
                        best = cut;
                        bestWidth = widths.to(cut);
                        break;
                    }
                }
                best = stop;
                bestWidth = candidate;
                if (minimum || overflow) break;
            }
            int visible = best;
            while (visible > start && collapsible(visible - 1)) visible--;
            double actual = minimum && output == null ? bestWidth
                    : widths.to(visible) + spans.width(visible, best) + (best == last ? trailing : 0);
            return new Cut(best, visible, actual, bestWidth);
        }

        private MarkerShape marker(RunStyle style) {
            boolean single = fonts.hasGlyph(style.font(), 0x2026);
            String value = single ? "…" : "...";
            Offsets stops = single ? Offsets.of(0, 1) : Offsets.of(0, 1, 2, 3);
            var root = paragraph.style();
            var request = new MeasureRequest(value, new Range(0, value.length()), style.font(),
                    root.language(), root.direction(), stops);
            MeasuredRun run = checked(fonts, request, value.length() + 1);
            double width = Math.max(0, run.width() + style.letterSpacing() * value.length());
            return new MarkerShape(value, style, run, width, InlineMetrics.text(style, run.metrics()));
        }

        // A single forward-moving run has one marker style and no tabs or objects. Use its
        // existing positions to locate the cut, then check the actual reshaped prefix and its
        // neighbour. Mixed or reversing runs need the general end-to-start scan below.
        private int ellipsisEnd(int start, int last, double leading) {
            if (start == last) return start;
            Segment segment = segments[start];
            if (segment.end() < last || segment.run() == null) return last;
            RunStyle style = segment.run().style();
            if (style.letterSpacing() < 0) return last;
            double markerWidth = markers.computeIfAbsent(style, this::marker).width();
            if (!fits(markerWidth, last)) return start;
            int estimate = start;
            for (int end = start + 1; end <= last; end++) {
                if (advances[end] < advances[end - 1]) return last;
                double prefix = leading + (advances[end] - advances[start]) + spans.width(start, end);
                if (fits(prefix + markerWidth, end)) estimate = end;
            }
            if (segment.run().measurement().sliceSafe()) return estimate;
            int low = start;
            int high = last + 1;
            if (estimate > start) {
                if (fits(widths.to(estimate) + markerWidth, estimate)) low = estimate;
                else high = estimate;
            }
            int probe = high == estimate ? estimate - 1 : estimate + 1;
            while (high - low > 1) {
                if (fits(widths.to(probe) + markerWidth, probe)) low = probe;
                else high = probe;
                probe = (low + high) >>> 1;
            }
            return low;
        }

        // Reuse the full pass's shaping and positioning code. Only shortened lines need new geometry.
        private Visibility.Marked ellipsize(int lineIndex, TextLine full, boolean finalLine) {
            if (markers == null) {
                markers = new HashMap<>();
                boxes = spans.new Cursor();
                sourceIndex = 0;
            }
            height = full.top();
            int rawStart = index(projection.displayOffset(full.start(), false));
            int start = index(full.displayRange().start());
            int last = index(full.displayRange().end());
            double indent = lineIndex == 0 ? paragraph.style().indent() : 0;
            limit = Math.max(0, full.area().width() - indent);
            double leading = spans.width(rawStart, start);
            widths.reset(start, leading);
            for (int end = ellipsisEnd(start, last, leading); end >= start; end--) {
                if (end > start && collapsible(end - 1)) continue;
                Segment adjacent = end > start ? segments[end - 1] : start < last ? segments[start] : null;
                RunStyle style = adjacent == null || adjacent.run() == null
                        ? paragraph.style().defaultStyle() : adjacent.run().style();
                MarkerShape mark = markers.computeIfAbsent(style, this::marker);
                if (!fits(mark.width(), end) || mark.width() > full.area().width()) continue;
                double prefix = widths.to(end);
                double total = prefix + mark.width();
                if (!fits(total, end)) {
                    // Do not retain a failed trial's glyph array for every suffix of a long word.
                    if (cuts != null) cuts.clear();
                    continue;
                }

                boolean rtl = paragraph.style().direction() == Direction.RTL;
                double x = alignedX(full.area(), indent, total);
                double markerX = rtl ? x : x + prefix;
                if (indent < 0 && (markerX < full.area().left() || markerX + mark.width() > full.area().right())) {
                    continue;
                }
                InlineMetrics.Line metrics = metrics(start, end);
                metrics.include(mark.metrics());
                double origin = rtl ? x + mark.width() : x;
                var pieces = fragments(start, end, origin, leading, metrics);
                var regions = boxes.boxes(rawStart, start, end, end, false, pieces, origin,
                        height + metrics.baseline(), strut);
                var stops = stops(pieces, origin + leading, start);
                double baseline = height + metrics.baselineOf(mark.metrics());
                var bounds = new Rect(markerX, baseline - mark.metrics().ascent(),
                        mark.width(), mark.metrics().ascent() + mark.metrics().descent());
                var marker = new Marker(mark.text(), mark.style(), mark.run(), bounds, baseline);
                // Non-final rows keep their allocated strip so later rows retain their committed tops.
                var line = new TextLine(full.start(), raw(start), raw(end), full.logicalEnd(), full.nextStart(),
                        new Range(offsets[start], offsets[end]), full.hardBreak(), total, total,
                        finalLine ? metrics.height() : full.height(), x, height, height + metrics.baseline(),
                        full.area(), full.diagnostic(), pieces, regions, stops);
                if (cuts != null) cuts.clear();
                return new Visibility.Marked(line, marker);
            }
            if (cuts != null) cuts.clear();
            return null;
        }

        private boolean fits(double candidate, int end) {
            // Subtracting two cumulative positions can lose a few bits on a long line.
            if (candidate <= limit) return true;
            return limit > 0 && candidate - limit <= 4 * Math.ulp(Math.max(limit, Math.abs(advances[end])));
        }

        private boolean regular(int start, int i) {
            return switch (breaks[i]) {
                case REGULAR -> true;
                case NUMERIC_HYPHEN -> i > start + 1 || minimum;
                case ANYWHERE -> minimum;
                default -> false;
            };
        }

        private int fittingEnd(int start, int end) {
            while (end > start && space(end - 1)) {
                var mode = projection.at(offsets[end - 1]).whiteSpace();
                if (!mode.collapses() && mode != WhiteSpace.PRE_WRAP) break;
                end--;
            }
            return end;
        }

        private int emergency(int start, int end) {
            int fit = start;
            for (int i = start + 1; i < end; i++) {
                if (breaks[i] == WrapRules.Break.NONE || breaks[i] == WrapRules.Break.REGULAR) continue;
                if (!fits(widths.to(i), i)) return fit == start ? i : fit;
                fit = i;
            }
            return fit;
        }

        // Tabs depend on the current line origin. Cache the last tab reached during the forward scan.
        private final class Widths {
            private int start;
            private double leading;
            private int afterTab;
            private double x;

            void reset(int start, double leading) {
                this.start = afterTab = start;
                this.leading = x = leading;
            }

            double to(int end) {
                if (end < afterTab) {
                    afterTab = start;
                    x = leading;
                }
                while (nextTab != null && nextTab[afterTab] < end) {
                    int tab = nextTab[afterTab];
                    x += span(afterTab, tab) + spans.before(tab);
                    double step = segments[tab].tabStep();
                    x = tabEnd(x, step) + spans.after(tab + 1);
                    afterTab = tab + 1;
                }
                return Math.max(0, x + span(afterTab, end));
            }
        }

        private double span(int start, int end) {
            if (start == end) return 0;
            double value = advances[end] - advances[start] + spans.width(start, end);
            Segment first = segments[start];
            Segment last = segments[end - 1];
            value += correction(first, start, Math.min(first.end(), end));
            if (first != last) value += correction(last, last.start(), end);
            return value;
        }

        private double correction(Segment segment, int start, int end) {
            Run run = shaped(segment, start, end);
            if (run == segment.run()) return 0;
            return run.measurement().width() + run.style().letterSpacing() * (end - start)
                    - (advances[end] - advances[start]);
        }

        private Run shaped(Segment segment, int start, int end) {
            Run run = segment.run();
            if (run == null || start == segment.start() && end == segment.end() || run.measurement().sliceSafe()) {
                return run;
            }
            if (cuts == null) cuts = new HashMap<>();
            return cuts.computeIfAbsent(new Range(start, end), ignored -> {
                Range display = new Range(offsets[start], offsets[end]);
                MeasuredRun measured = request(fonts, run.style().font(), start, end);
                return new Run(projection.sourceRange(display), display, run.style(), measured);
            });
        }

        private InlineMetrics metrics(Segment segment, Run run) {
            if (run != segment.run()) return InlineMetrics.text(run.style(), run.measurement().metrics());
            return segment.metrics() == null ? strut : segment.metrics();
        }

        private InlineMetrics.Line metrics(int start, int end) {
            var line = lineMetrics;
            line.reset(strut);
            for (int i = start; i < end; i = segments[i].end()) {
                Segment segment = segments[i];
                Run run = shaped(segment, i, Math.min(end, segment.end()));
                line.include(metrics(segment, run));
            }
            return line;
        }

        private List<Fragment> fragments(int start, int end, double origin, double x, InlineMetrics.Line line) {
            List<Fragment> result = new ArrayList<>(1);
            for (int i = start; i < end; ) {
                Segment segment = segments[i];
                int until = Math.min(end, segment.end());
                Run run = shaped(segment, i, until);
                int base = run == segment.run() ? segment.start() : i;
                InlineMetrics metrics = metrics(segment, run);
                double baseline = height + line.baselineOf(metrics);
                double segmentX = x;
                int first = i;
                while (i < until) {
                    int next = fragmentEnd(i, until, run, base);
                    x += spans.before(i);
                    double from = x;
                    if (run != null) {
                        // Anchor to the shaped segment, so splitting sources cannot accumulate rounding error.
                        x = segmentX + (run.measurement().position(next - base) - run.measurement().position(first - base))
                                + run.style().letterSpacing() * (next - first) + spans.width(first, next) - spans.after(next);
                    } else if (segment.tabStep() > 0) {
                        x = tabEnd(x, segment.tabStep());
                    } else {
                        x += advances[next] - advances[i];
                    }
                    Range range = new Range(raw(i), raw(next));
                    Rect bounds = new Rect(origin + Math.min(from, x), baseline - metrics.ascent(),
                            Math.abs(x - from), metrics.ascent() + metrics.descent());
                    result.add(new Fragment(range, new Range(offsets[i], offsets[next]), paragraph.sourcesIn(range),
                            bounds, origin + from, baseline, run, i - base, next - base));
                    x += spans.after(next);
                    boxes.boundary(next, origin + x);
                    i = next;
                }
            }
            return result;
        }

        // Group by source only after shaping. A cluster straddling sources has one rectangle and all owners.
        private int fragmentEnd(int start, int end, Run run, int base) {
            List<SourceSlice> sources = paragraph.sources();
            while (sources.get(sourceIndex).range().end() <= raw(start)) sourceIndex++;
            int boundary = sources.get(sourceIndex).range().end();
            int next = start + 1;
            boolean backwards = run != null && backwards(run, start - base);
            while (next < end && raw(next + 1) <= boundary && spans.after(next) == 0 && spans.before(next) == 0) {
                // Each piece must have monotone advances for clipping and range geometry.
                if (backwards != backwards(run, next - base)) break;
                next++;
            }
            return next;
        }

        private boolean backwards(Run run, int index) {
            return run.measurement().position(index + 1) - run.measurement().position(index)
                    + run.style().letterSpacing() < 0;
        }
    }
}
