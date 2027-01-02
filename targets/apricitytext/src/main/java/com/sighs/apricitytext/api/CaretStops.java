package com.sighs.apricitytext.api;

import java.util.AbstractList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

/** Ordered edit positions on one visual line. Negative spacing can reverse their x coordinates. */
public final class CaretStops {
    public record Stop(Caret caret, double x) {}

    private final List<Stop> logical;
    private final List<Stop> visual;

    public CaretStops(List<Stop> stops) {
        logical = List.copyOf(stops);
        boolean ordered = true;
        for (int i = 1; i < logical.size(); i++) {
            if (logical.get(i - 1).x() > logical.get(i).x()) {
                ordered = false;
                break;
            }
        }
        visual = ordered ? logical : logical.stream().sorted(Comparator.comparingDouble(Stop::x)).toList();
    }

    // Common editor rows already have the x positions in the measured run. Avoid allocating
    // a Caret and a Stop for every character on every keystroke.
    private static final class Consecutive extends AbstractList<Stop> implements RandomAccess {
        private final Fragment fragment;

        Consecutive(Fragment fragment) { this.fragment = fragment; }

        @Override
        public int size() { return fragment.range().length() + 1; }

        @Override
        public Stop get(int index) {
            Objects.checkIndex(index, size());
            var side = index == size() - 1 ? Caret.Affinity.UPSTREAM : Caret.Affinity.DOWNSTREAM;
            return new Stop(new Caret(fragment.range().start() + index, side), fragment.xAt(index));
        }
    }

    private CaretStops(Consecutive stops) {
        logical = visual = Collections.unmodifiableList(stops);
    }

    /** Use a lightweight view only when consecutive source and display offsets are both legal. */
    public static CaretStops consecutive(Fragment fragment, Offsets original, Offsets display) {
        int count = fragment.lastStop() - fragment.firstStop();
        // The engine splits fragments on direction changes, so forward pieces are monotone.
        if (fragment.range().length() != count || fragment.displayRange().length() != count
                || fragment.xAt(0) > fragment.xAt(count)
                || !original.containsAll(fragment.range()) || !display.containsAll(fragment.displayRange())) return null;
        return new CaretStops(new Consecutive(fragment));
    }

    public List<Stop> values() { return logical; }

    public int lowerBound(int offset) {
        int low = 0;
        int high = logical.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (logical.get(mid).caret().offset() < offset) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    Stop at(Caret caret) {
        int i = lowerBound(caret.offset());
        if (i == logical.size() || logical.get(i).caret().offset() != caret.offset()) return null;
        if (i + 1 < logical.size() && logical.get(i + 1).caret().equals(caret)) return logical.get(i + 1);
        return logical.get(i);
    }

    public Stop nearest(double x) {
        if (visual.isEmpty()) return null;
        int low = 0;
        int high = visual.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (visual.get(mid).x() < x) low = mid + 1;
            else high = mid;
        }
        if (low == 0) return visual.get(0);
        Stop left = visual.get(low - 1);
        if (low == visual.size()) return left;
        Stop right = visual.get(low);
        return x - left.x() < right.x() - x ? left : right;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CaretStops stops && logical.equals(stops.logical);
    }

    @Override
    public int hashCode() { return logical.hashCode(); }
}
