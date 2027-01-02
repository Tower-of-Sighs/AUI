package com.sighs.apricitytext.internal;

import com.sighs.apricitytext.api.Fragment;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.Range;
import com.sighs.apricitytext.api.Rect;
import com.sighs.apricitytext.api.SpanBox;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Resolve nested decoration edges once, independently of line widths and paint changes. */
final class InlineSpans {
    private record Entry(Paragraph.Span span, int from, int to, double outsideStart, double outsideEnd) {}

    private final List<Entry> entries = new ArrayList<>();
    private final double[] opening;
    private final double[] closing;
    private final double[] prefix;
    private final int length;

    InlineSpans(Paragraph paragraph, Projection projection, int[] offsets) {
        length = offsets.length - 1;
        boolean sized = paragraph.spans().stream().anyMatch(s -> s.edges().start() != 0 || s.edges().end() != 0);
        opening = sized ? new double[offsets.length] : null;
        closing = sized ? new double[offsets.length] : null;
        prefix = sized ? new double[offsets.length] : null;
        for (var span : paragraph.spans()) {
            Range raw = span.range();
            // Map cuts within a grapheme outwards. A collapsed space belongs to its first source.
            int from = Arrays.binarySearch(offsets, projection.displayOffset(raw.start(), true));
            if (from < 0) from = -from - 2;
            int to = Arrays.binarySearch(offsets, projection.displayOffset(raw.end(), true));
            if (to < 0) to = -to - 1;
            if (raw.length() == 0) to = from;
            if (from == to && span.edges().start() + span.edges().end() == 0) continue;
            entries.add(new Entry(span, from, to, before(from), after(to)));
            if (sized) {
                opening[from] += span.edges().start();
                if (from == to) opening[from] += span.edges().end();
                else closing[to] += span.edges().end();
            }
        }
        if (sized) {
            for (int i = 1; i < offsets.length; i++) {
                prefix[i] = prefix[i - 1] + opening[i - 1] + closing[i];
            }
        }
    }

    double before(int index) { return opening == null ? 0 : opening[index]; }
    double after(int end) { return closing == null ? 0 : closing[end]; }
    double width(int from, int to) { return prefix == null ? 0 : prefix[to] - prefix[from]; }

    // Empty inline elements at the very end have no following character to carry their edges.
    double trailing(int end) { return end == length ? before(length) : 0; }

    /** Walk span starts once per layout. Only positions of fragment boundaries are needed. */
    final class Cursor {
        private final List<Entry> active = new ArrayList<>();
        private final double[] positions = entries.isEmpty() ? null : new double[length + 1];
        private int next;

        void boundary(int index, double x) {
            if (positions != null) positions[index] = x;
        }

        List<SpanBox> boxes(int rawStart, int start, int end, int rawEnd, boolean lastLine,
                            List<Fragment> fragments, double origin, double baseline, InlineMetrics strut) {
            if (entries.isEmpty()) return List.of();
            for (int i = rawStart; i <= start; i++) positions[i] = origin + width(rawStart, i);
            for (int i = end + 1; i <= rawEnd; i++) positions[i] = positions[end] + width(end, i);
            active.removeIf(entry -> entry.to <= rawStart);
            while (next < entries.size()) {
                Entry entry = entries.get(next);
                if (entry.from >= rawEnd && !lastLine) break;
                if (entry.to > rawStart || entry.from == entry.to && entry.from >= rawStart) active.add(entry);
                next++;
            }
            if (active.isEmpty()) return List.of();
            List<SpanBox> boxes = new ArrayList<>(active.size());
            int index = 0;
            for (Entry entry : active) {
                var span = entry.span;
                Range raw = span.range();
                while (index < fragments.size() && fragments.get(index).range().end() <= raw.start()) index++;
                int limit = index;
                double top = Double.POSITIVE_INFINITY;
                double bottom = Double.NEGATIVE_INFINITY;
                while (limit < fragments.size() && fragments.get(limit).range().start() < raw.end()
                        && entry.from != entry.to) {
                    Fragment fragment = fragments.get(limit++);
                    if (fragment.object() != null) continue;
                    top = Math.min(top, fragment.bounds().y());
                    bottom = Math.max(bottom, fragment.bounds().bottom());
                }
                if (top == Double.POSITIVE_INFINITY) {
                    top = baseline - strut.ascent();
                    bottom = baseline + strut.descent();
                }
                boolean begins = rawStart <= entry.from;
                boolean ends = rawEnd >= entry.to;
                double left = begins ? positions[entry.from] + entry.outsideStart : origin;
                double right = ends ? positions[entry.to] - entry.outsideEnd : positions[rawEnd];
                if (entry.from == entry.to) right = left + span.edges().start() + span.edges().end();
                if (index == limit && right == left) continue;
                int anchor = begins ? raw.start() : raw.end();
                Range range = index == limit ? new Range(anchor, anchor)
                        : new Range(Math.max(raw.start(), fragments.get(index).range().start()),
                                Math.min(raw.end(), fragments.get(limit - 1).range().end()));
                var rect = new Rect(Math.min(left, right), top - span.edges().top(), Math.abs(right - left),
                        bottom - top + span.edges().top() + span.edges().bottom());
                boxes.add(new SpanBox(span.sourceId(), range, rect, new Range(index, limit), begins, ends));
            }
            return boxes;
        }
    }
}
