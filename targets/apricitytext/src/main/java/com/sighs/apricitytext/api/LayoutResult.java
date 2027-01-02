package com.sighs.apricitytext.api;

import com.sighs.apricitytext.api.Caret.Affinity;
import com.sighs.apricitytext.api.CaretStops.Stop;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable full layout and visible view. Painting and hit testing use visibleLines and the
 * synthetic markers from truncations. Logical deletion and selectAll use the original paragraph.
 * maxVerticalOverhang bounds how far a fragment or decoration can extend outside its row.
 */
public record LayoutResult(PreparedParagraph prepared, long areaRevision, Measurement measurement,
                           List<TextLine> lines, DisplayOptions options, Measurement visibleMeasurement,
                           List<TextLine> visibleLines, List<Truncation> truncations, double maxVerticalOverhang) {
    public LayoutResult {
        lines = List.copyOf(lines);
        visibleLines = List.copyOf(visibleLines);
        truncations = List.copyOf(truncations);
    }

    public String text(TextLine line) {
        if (!truncations.isEmpty() && line.fragments().size() > 1) {
            int end = line.displayRange().start();
            for (Fragment part : line.fragments()) {
                if (part.displayRange().start() != end) {
                    StringBuilder visible = new StringBuilder();
                    for (Fragment piece : line.fragments()) visible.append(text(piece));
                    return visible.toString();
                }
                end = part.displayRange().end();
            }
        }
        return display(line.displayRange());
    }
    public String text(Fragment fragment) { return display(fragment.displayRange()); }

    private String display(Range range) {
        return prepared.displayText().substring(range.start(), range.end());
    }

    public Range fullRange() { return new Range(0, length()); }

    /** One original UTF-16 range per contiguous visible part of a row. Excludes synthetic markers. */
    public List<Range> visibleRanges() {
        List<Range> ranges = new ArrayList<>();
        for (TextLine line : visibleLines) {
            int start = line.visibleStart();
            int end = start;
            for (Fragment part : line.fragments()) {
                if (part.range().start() > end) {
                    ranges.add(new Range(start, end));
                    start = part.range().start();
                }
                end = part.range().end();
            }
            if (start < end) ranges.add(new Range(start, end));
        }
        return List.copyOf(ranges);
    }

    public List<SpanBox> boxesFor(long sourceId) {
        return visibleLines.stream().flatMap(line -> line.boxes().stream())
                .filter(box -> box.sourceId() == sourceId).toList();
    }

    public List<Fragment> objectsFor(long sourceId) {
        return visibleLines.stream().flatMap(line -> line.fragments().stream())
                .filter(fragment -> fragment.object() != null && fragment.sourceId() == sourceId).toList();
    }

    private int length() { return prepared.paragraph().text().length(); }

    private void check(int offset) {
        if (offset > length()) throw new IndexOutOfBoundsException(offset);
    }

    /** Full logical ownership, including hidden lines. Returns -1 for a paragraph without a line box. */
    public int fullLineOf(Caret caret) {
        int offset = caret.offset();
        check(offset);
        int low = 0;
        int high = lines.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (lines.get(mid).start() <= offset) low = mid + 1;
            else high = mid;
        }
        int index = low - 1;
        if (index > 0 && caret.affinity() == Affinity.UPSTREAM && lines.get(index).start() == offset) {
            TextLine previous = lines.get(index - 1);
            if (!previous.hardBreak() && previous.visibleEnd() == offset) return index - 1;
        }
        return index;
    }

    /** A hidden or clipped-away stop does not belong to a visible line. */
    public int lineOf(Caret caret) {
        int index = fullLineOf(caret);
        if (index < 0 || index >= visibleLines.size()) return -1;
        TextLine line = visibleLines.get(index);
        if (line.stops().at(caret) != null) return index;
        if (line.stops().values().isEmpty()) return -1;
        TextLine original = lines.get(index);
        int offset = caret.offset();
        if (line != original && original.stops().at(caret) != null) return -1;
        // Snap only within the original visible content or its folded leading/trailing whitespace.
        if (offset < line.visibleStart() && line.visibleStart() == original.visibleStart()) return index;
        if (line == original && offset > line.visibleEnd() && offset <= line.logicalEnd()) return index;
        return offset > line.visibleStart() && offset < line.visibleEnd() ? index : -1;
    }

    /** A zero-width caret. The host chooses its drawn thickness. */
    public Optional<Rect> caretRect(Caret caret) {
        int index = lineOf(caret);
        if (index < 0) return Optional.empty();
        TextLine line = visibleLines.get(index);
        Stop stop = line.stops().at(caret);
        if (stop == null) {
            int i = line.stops().lowerBound(caret.offset());
            if (caret.affinity() == Affinity.UPSTREAM) i--;
            var values = line.stops().values();
            stop = values.get(Math.max(0, Math.min(i, values.size() - 1)));
        }
        return Optional.of(new Rect(stop.x(), line.top(), 0, line.height()));
    }

    private int nearestLine(double y) {
        int low = 0;
        int high = visibleLines.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (visibleLines.get(mid).top() <= y) low = mid + 1;
            else high = mid;
        }
        if (low == 0) return 0;
        TextLine before = visibleLines.get(low - 1);
        if (low < visibleLines.size() && y - (before.top() + before.height()) > visibleLines.get(low).top() - y) {
            return low;
        }
        return low - 1;
    }

    /** CONTENT resolves a painted source. NEAREST_CARET also accepts empty areas and has no source. */
    public Optional<Hit> hitTest(double x, double y, HitMode mode) {
        Objects.requireNonNull(mode);
        if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("Non-finite point");
        if (visibleLines.isEmpty()) return Optional.empty();
        int index = nearestLine(y);
        var truncation = markerAt(index, x);
        if (mode == HitMode.NEAREST_CARET) {
            if (truncation != null) return Optional.of(new Hit(truncation.anchor(), index, null, null));
            Stop stop = visibleLines.get(index).stops().nearest(x);
            return stop == null ? Optional.empty() : Optional.of(new Hit(stop.caret(), index, null, null));
        }
        if (truncation != null && truncation.marker().bounds().contains(x, y)) return Optional.empty();
        Hit hit = contentAt(index, x, y);
        // A short line-height or vertical padding can paint into an adjacent row or a float gap.
        if (hit == null && maxVerticalOverhang > 0) {
            for (int i = index + 1; i < visibleLines.size() && hit == null; i++) {
                if (visibleLines.get(i).top() - maxVerticalOverhang > y) break;
                hit = contentAt(i, x, y);
            }
            for (int i = index - 1; i >= 0 && hit == null; i--) {
                TextLine line = visibleLines.get(i);
                if (line.top() + line.height() + maxVerticalOverhang <= y) break;
                hit = contentAt(i, x, y);
            }
        }
        return Optional.ofNullable(hit);
    }

    private Hit contentAt(int index, double x, double y) {
        TextLine line = visibleLines.get(index);
        Fragment fragment = null;
        SpanBox box = null;
        for (var part : line.fragments()) {
            if (part.bounds().contains(x, y)) {
                fragment = part;
                break;
            }
        }
        for (int i = line.boxes().size() - 1; i >= 0; i--) {
            var span = line.boxes().get(i);
            if (span.bounds().contains(x, y)) {
                box = span;
                break;
            }
        }
        if (fragment == null && box == null) return null;
        Stop stop = line.stops().nearest(x);
        return stop == null ? null : new Hit(stop.caret(), index, fragment, box);
    }

    private Truncation markerAt(int line, double x) {
        int low = 0;
        int high = truncations.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (truncations.get(mid).lineIndex() < line) low = mid + 1;
            else high = mid;
        }
        for (int i = low; i < truncations.size() && truncations.get(i).lineIndex() == line; i++) {
            Truncation cut = truncations.get(i);
            if (cut.marker() == null) continue;
            Rect bounds = cut.marker().bounds();
            if (x >= bounds.x() && x < bounds.right()) return cut;
        }
        return null;
    }

    public Caret previous(Caret caret) { return adjacent(caret, -1); }
    public Caret next(Caret caret) { return adjacent(caret, 1); }

    private Caret adjacent(Caret caret, int step) {
        int line = lineOf(caret);
        if (line < 0) return caret;
        for (int i = line; i >= 0 && i < visibleLines.size(); i += step) {
            CaretStops stops = visibleLines.get(i).stops();
            int index = stops.lowerBound(caret.offset());
            if (step < 0) index--;
            else while (index < stops.values().size() && stops.values().get(index).caret().offset() == caret.offset()) index++;
            if (index >= 0 && index < stops.values().size()) return stops.values().get(index).caret();
        }
        return caret;
    }

    public Caret lineStart(Caret caret) { return lineEdge(caret, false); }
    public Caret lineEnd(Caret caret) { return lineEdge(caret, true); }

    private Caret lineEdge(Caret caret, boolean end) {
        int line = lineOf(caret);
        if (line < 0) return caret;
        var stops = visibleLines.get(line).stops().values();
        return stops.get(end ? stops.size() - 1 : 0).caret();
    }

    /** Keep preferredX unchanged across consecutive up/down moves, even on short lines. */
    public Caret moveVertical(Caret caret, int delta, double preferredX) {
        if (!Double.isFinite(preferredX)) throw new IllegalArgumentException("Non-finite target");
        int line = lineOf(caret);
        if (line < 0 || delta == 0) return caret;
        long target = (long) line + delta;
        if (target < 0 || target >= visibleLines.size()) return caret;
        Stop stop = visibleLines.get((int) target).stops().nearest(preferredX);
        return stop == null ? caret : stop.caret();
    }

    public Selection selectAll() {
        return new Selection(new Caret(0), new Caret(length(), Affinity.UPSTREAM));
    }

    /** Only actual character and object boxes contribute, never a soft break or marker. */
    public List<Rect> selectionRects(Range range) {
        check(range.end());
        if (range.length() == 0) return List.of();
        int first = fullLineOf(new Caret(range.start()));
        if (first < 0) return List.of();
        List<Rect> result = new ArrayList<>();
        for (int i = first; i < visibleLines.size(); i++) {
            TextLine line = visibleLines.get(i);
            if (line.start() >= range.end()) break;
            boolean merge = false;
            for (Fragment part : line.fragments()) {
                if (part.range().start() >= range.end()) break;
                if (part.range().end() <= range.start()) continue;
                Rect rect = prepared.plan.selectionRect(part, range);
                if (rect.width() == 0 || rect.height() == 0) continue;
                if (merge && part.object() == null) {
                    Rect last = result.get(result.size() - 1);
                    if (last.y() == rect.y() && last.height() == rect.height()
                            && Math.abs(last.right() - rect.x()) < 1e-9) {
                        result.set(result.size() - 1, new Rect(last.x(), last.y(), rect.right() - last.x(), last.height()));
                        continue;
                    }
                }
                result.add(rect);
                merge = part.object() == null;
            }
        }
        return List.copyOf(result);
    }

    /** Logical editing uses original edit boundaries, independently of wrapping and clipping. */
    public Range deletionRange(Caret caret, DeleteDirection direction) {
        Objects.requireNonNull(direction);
        int offset = caret.offset();
        check(offset);
        Offsets edits = prepared.boundaries().edits();
        if (!edits.contains(offset)) return new Range(edits.previous(offset), edits.next(offset));
        if (direction == DeleteDirection.BACKWARD) return new Range(Math.max(0, edits.previous(offset)), offset);
        int next = edits.next(offset);
        return new Range(offset, next < 0 ? offset : next);
    }

    public Range deletionRange(Selection selection, DeleteDirection direction) {
        Objects.requireNonNull(direction);
        Range range = selection.range();
        check(range.end());
        if (range.length() == 0) return deletionRange(selection.focus(), direction);
        Offsets edits = prepared.boundaries().edits();
        int from = edits.contains(range.start()) ? range.start() : edits.previous(range.start());
        int to = edits.contains(range.end()) ? range.end() : edits.next(range.end());
        return new Range(from, to);
    }
}
