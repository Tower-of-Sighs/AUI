package com.sighs.apricitytext.internal;

import com.sighs.apricitytext.api.Caret;
import com.sighs.apricitytext.api.Caret.Affinity;
import com.sighs.apricitytext.api.CaretStops;
import com.sighs.apricitytext.api.Direction;
import com.sighs.apricitytext.api.DisplayOptions;
import com.sighs.apricitytext.api.DisplayOptions.Overflow;
import com.sighs.apricitytext.api.Fragment;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.Measurement;
import com.sighs.apricitytext.api.PreparedParagraph;
import com.sighs.apricitytext.api.Range;
import com.sighs.apricitytext.api.Rect;
import com.sighs.apricitytext.api.SpanBox;
import com.sighs.apricitytext.api.TextLine;
import com.sighs.apricitytext.api.Truncation;
import com.sighs.apricitytext.api.Truncation.Marker;

import java.util.ArrayList;
import java.util.List;

/** Build a visible projection after full layout. No host, callback or mutable cursor escapes the pass. */
final class Visibility {
    record Marked(TextLine line, Marker marker) {}

    @FunctionalInterface
    interface Ellipsizer {
        Marked fit(int index, TextLine line, boolean finalLine);
    }

    static LayoutResult apply(PreparedParagraph prepared, long revision, Measurement full, List<TextLine> lines,
                              DisplayOptions options, Ellipsizer ellipsizer) {
        int count = options.maxLines() == 0 ? lines.size() : Math.min(lines.size(), options.maxLines());
        if (options.overflow() == Overflow.VISIBLE && count == lines.size()) {
            return new LayoutResult(prepared, revision, full, lines, options, full, lines, List.of(), overhang(lines));
        }
        List<TextLine> visible = new ArrayList<>(count);
        List<Truncation> cuts = new ArrayList<>();
        double width = 0;
        double bottom = 0;
        for (int i = 0; i < count; i++) {
            TextLine original = lines.get(i);
            boolean last = i == count - 1;
            boolean clamp = last && count < lines.size();
            boolean overflow = options.overflow() != Overflow.VISIBLE && overflows(original);
            TextLine view = original;
            if (clamp || overflow) {
                boolean rtl = prepared.paragraph().style().direction() == Direction.RTL;
                boolean endOverflow = rtl ? original.x() < original.area().left()
                        : original.x() + original.width() > original.area().right();
                Marked marked = options.overflow() == Overflow.ELLIPSIS && (clamp || endOverflow)
                        ? ellipsizer.fit(i, original, last) : null;
                Marker marker = marked == null ? null : marked.marker();
                if (marked != null) view = marked.line();
                if (overflow && (marked == null || overflows(view))) view = clip(prepared, view, marker);
                int end = clamp ? prepared.paragraph().text().length() : original.visibleEnd();
                recordCuts(cuts, i, view, original.visibleStart(), end, clamp, marker);
            }
            visible.add(view);
            double indent = i == 0 ? prepared.paragraph().style().indent() : 0;
            double extent = view.width() + (overflow ? Math.max(0, indent) : indent);
            if (overflow) extent = Math.min(extent, view.area().width());
            width = Math.max(width, extent);
            bottom = view.top() + view.height();
        }
        if (cuts.isEmpty()) {
            return new LayoutResult(prepared, revision, full, lines, options, full, lines, List.of(), overhang(lines));
        }
        return new LayoutResult(prepared, revision, full, lines, options, new Measurement(width, bottom, count),
                visible, cuts, overhang(visible));
    }

    private static void recordCuts(List<Truncation> cuts, int index, TextLine view, int start, int end,
                                   boolean clamp, Marker marker) {
        int before = cuts.size();
        var stops = view.stops().values();
        if (start < view.visibleStart()) {
            Caret anchor = stops.isEmpty() ? new Caret(view.visibleStart()) : stops.get(0).caret();
            cuts.add(new Truncation(index, new Range(start, view.visibleStart()), anchor, null));
        }
        // Negative advances can take text out of the clip and back in on the same row.
        int previous = view.visibleStart();
        int stop = 0;
        for (Fragment fragment : view.fragments()) {
            if (previous < fragment.range().start()) {
                while (stop + 1 < stops.size() && stops.get(stop + 1).caret().offset() <= previous) stop++;
                Caret anchor = stops.isEmpty() ? new Caret(previous, Affinity.UPSTREAM) : stops.get(stop).caret();
                cuts.add(new Truncation(index, new Range(previous, fragment.range().start()), anchor, null));
            }
            previous = fragment.range().end();
        }
        if (marker != null || clamp || view.visibleEnd() < end || before == cuts.size()) {
            Caret anchor = stops.isEmpty() ? new Caret(view.visibleEnd(), Affinity.UPSTREAM)
                    : stops.get(stops.size() - 1).caret();
            cuts.add(new Truncation(index, new Range(view.visibleEnd(), end), anchor, marker));
        }
    }

    private static double overhang(List<TextLine> lines) {
        double max = 0;
        for (var line : lines) {
            double top = line.top();
            double bottom = top + line.height();
            for (var part : line.fragments()) {
                top = Math.min(top, part.bounds().y());
                bottom = Math.max(bottom, part.bounds().bottom());
            }
            for (var box : line.boxes()) {
                top = Math.min(top, box.bounds().y());
                bottom = Math.max(bottom, box.bounds().bottom());
            }
            max = Math.max(max, Math.max(line.top() - top, bottom - (line.top() + line.height())));
        }
        return max;
    }

    private static boolean overflows(TextLine line) {
        double tolerance = 4 * Math.ulp(Math.max(Math.abs(line.area().right()), Math.abs(line.x()) + line.width()));
        double left = line.area().left() - tolerance;
        double right = line.area().right() + tolerance;
        if (line.x() < left || line.x() + line.width() > right) return true;
        for (Fragment part : line.fragments()) {
            if (part.bounds().x() < left || part.bounds().right() > right) return true;
        }
        return false;
    }

    private static TextLine clip(PreparedParagraph prepared, TextLine full, Marker marker) {
        double left = full.area().left();
        double right = full.area().right();
        List<Fragment> pieces = new ArrayList<>();
        int[] retained = new int[full.fragments().size() + 1];
        int index = 0;
        for (Fragment part : full.fragments()) {
            Fragment clipped = clipFragment(prepared, part, left, right);
            if (clipped != null) pieces.add(clipped);
            retained[++index] = pieces.size();
        }
        // A negative indent can hide the entire prefix to the left of a visible marker.
        int emptyOffset = marker == null ? full.visibleStart() : full.visibleEnd();
        int start = pieces.isEmpty() ? emptyOffset : pieces.get(0).range().start();
        int end = pieces.isEmpty() ? start : pieces.get(pieces.size() - 1).range().end();
        Range display = new Range(prepared.displayOffset(start, false), prepared.displayOffset(end, true));
        List<SpanBox> boxes = new ArrayList<>();
        for (SpanBox box : full.boxes()) {
            Rect bounds = box.bounds().clipX(left, right);
            if (bounds.width() <= 0) continue;
            int from = Math.max(start, box.range().start());
            int to = Math.min(end, box.range().end());
            if (to < from) continue;
            var included = new Range(retained[box.fragments().start()], retained[box.fragments().end()]);
            boxes.add(new SpanBox(box.sourceId(), new Range(from, to), bounds, included,
                    box.first() && from == box.range().start(), box.last() && to == box.range().end()));
        }
        var stops = new CaretStops(full.stops().values().stream()
                .filter(s -> s.x() >= left && s.x() <= right && s.caret().offset() >= start && s.caret().offset() <= end)
                .toList());
        if (marker != null && stops.values().isEmpty() && !full.stops().values().isEmpty()) {
            var original = full.stops().values();
            Caret anchor = original.get(original.size() - 1).caret();
            stops = new CaretStops(List.of(new CaretStops.Stop(anchor, marker.bounds().x())));
        }
        double x = Math.max(left, Math.min(full.x(), right));
        double width = Math.max(0, Math.min(right, full.x() + full.width()) - x);
        return new TextLine(full.start(), start, end, full.logicalEnd(), full.nextStart(), display, full.hardBreak(),
                width, Math.min(full.fitWidth(), width), full.height(), x, full.top(), full.baseline(), full.area(),
                full.diagnostic(), pieces, boxes, stops);
    }

    /** Retain intersecting whole units and crop their paint. A clip edge is never an invented caret. */
    private static Fragment clipFragment(PreparedParagraph prepared, Fragment part, double left, double right) {
        Rect bounds = part.bounds();
        if (bounds.x() >= left && bounds.right() <= right) return part;
        Rect crop = bounds.clipX(left, right);
        if (crop.width() <= 0) return null;
        var graphemes = prepared.displayBoundaries().graphemes();
        int from = 0;
        int to = part.lastStop() - part.firstStop();
        int start = part.displayRange().start();
        int end = part.displayRange().end();
        while (from < to && outside(part.xAt(from), part.xAt(from + 1), left, right)) {
            from++;
            start = graphemes.next(start);
        }
        while (to > from && outside(part.xAt(to - 1), part.xAt(to), left, right)) {
            to--;
            end = graphemes.previous(end);
        }
        if (from == to) return null;
        Range display = new Range(start, end);
        Range raw = prepared.sourceRange(display);
        return new Fragment(raw, display, prepared.paragraph().sourcesIn(raw), crop, part.xAt(from), part.baseline(),
                part.run(), part.firstStop() + from, part.firstStop() + to);
    }

    private static boolean outside(double a, double b, double left, double right) {
        return Math.max(a, b) <= left || Math.min(a, b) >= right;
    }
}
