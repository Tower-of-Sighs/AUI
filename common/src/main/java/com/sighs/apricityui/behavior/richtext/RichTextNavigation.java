package com.sighs.apricityui.behavior.richtext;

import com.sighs.apricityui.behavior.SelectionUnits;
import com.sighs.apricityui.behavior.SelectionUnits.FragmentOffsets;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricityui.render.Rect;

import java.util.ArrayList;
import java.util.List;

/** 光标和键盘移动按 AL 的视觉行定位。行内片段保留各自的实际坐标和原文区间。 */
public final class RichTextNavigation {
    public static List<VisualLine> linesOf(Element unit) {
        var flow = TextFlowGeometry.of(unit);
        if (flow.lines().isEmpty()) return List.of();
        Position origin = Rect.of(unit).getContentPosition();
        double left = origin.x - unit.scrollLeft;
        double top = origin.y - unit.scrollTop;
        String text = SelectionUnits.flattenedSelectableText(unit);
        List<VisualLine> result = new ArrayList<>(flow.lines().size());
        int next = 0;
        for (var line : flow.lines()) {
            List<Segment> segments = new ArrayList<>(line.fragments().size());
            int start = text.length();
            int end = 0;
            int visibleEnd = -1;
            for (int i = 0; i < line.fragments().size(); i++) {
                var fragment = line.fragments().get(i);
                FragmentOffsets offsets = SelectionUnits.fragmentOffsets(unit, fragment);
                if (offsets == null) continue;
                segments.add(new Segment(left + fragment.x(), offsets));
                start = Math.min(start, offsets.start());
                end = Math.max(end, offsets.end());
                if (i < line.visibleEnd()) visibleEnd = offsets.selectableEnd();
            }
            if (segments.isEmpty()) {
                if (!line.fragments().isEmpty()) continue;
                start = end = next;
                if (line.visible()) visibleEnd = end;
            }
            result.add(new VisualLine(start, end, visibleEnd, left + line.x(), top + line.y(), line.height(), segments));
            next = end;
            if (next < text.length() && text.charAt(next) == '\n') next++;
        }
        return result;
    }

    private static int nearestIndex(List<VisualLine> lines, int offset) {
        int best = 0;
        int distance = Integer.MAX_VALUE;
        for (int i = 0; i < lines.size(); i++) {
            VisualLine line = lines.get(i);
            int delta = Math.max(line.startNorm() - offset, offset - line.endNorm());
            if (delta <= 0) return i;
            if (delta < distance) {
                best = i;
                distance = delta;
            }
        }
        return best;
    }

    public static VisualLine locateLine(Element unit, int normOffset) {
        var lines = linesOf(unit);
        return lines.isEmpty() ? null : lines.get(nearestIndex(lines, normOffset));
    }

    public static int lineStartOffset(Element unit, int normOffset) {
        VisualLine line = locateLine(unit, normOffset);
        return line == null ? 0 : line.startNorm();
    }

    public static int lineEndOffset(Element unit, int normOffset) {
        VisualLine line = locateLine(unit, normOffset);
        return line == null ? normOffset : line.endNorm();
    }

    public static int lineMoveOffset(Element unit, int normOffset, int delta) {
        if (delta == 0) return normOffset;
        var lines = linesOf(unit);
        if (lines.isEmpty()) return normOffset;
        int current = nearestIndex(lines, normOffset);
        int target = Math.max(0, Math.min(current + delta, lines.size() - 1));
        if (target == current) return normOffset;
        return lines.get(target).offsetForX(lines.get(current).xForOffset(normOffset));
    }

    public static Caret caretPosition(Element unit, int normOffset) {
        if (unit == null) return new Caret(0, 0, Size.DEFAULT_LINE_HEIGHT, true);
        Rect rect = Rect.of(unit);
        VisualLine line = locateLine(unit, normOffset);
        if (line == null) {
            Position origin = rect.getContentPosition();
            return new Caret(origin.x - unit.scrollLeft, origin.y - unit.scrollTop, Size.DEFAULT_LINE_HEIGHT,
                    !rect.isLineClamped());
        }
        return new Caret(line.xForOffset(normOffset), line.y0(), line.lineHeight(),
                !rect.isLineClamped() && normOffset <= line.visibleEnd());
    }

    public record Segment(double x0, FragmentOffsets offsets) {
    }

    public record VisualLine(int startNorm, int endNorm, int visibleEnd, double x0, double y0, double lineHeight,
                             List<Segment> segments) {
        public double xForOffset(int offset) {
            double x = x0;
            for (Segment segment : segments) {
                FragmentOffsets offsets = segment.offsets();
                if (offset < offsets.start()) break;
                x = segment.x0() + offsets.xAt(offset);
                if (offset < offsets.end()) break;
            }
            return x;
        }

        public int offsetForX(double x) {
            double distance = Double.POSITIVE_INFINITY;
            int best = startNorm;
            for (Segment segment : segments) {
                FragmentOffsets offsets = segment.offsets();
                double relative = x - segment.x0();
                double delta = Math.max(0, Math.max(-relative, relative - offsets.fragment().width()));
                if (delta >= distance) continue;
                best = offsets.offsetAt(relative);
                distance = delta;
            }
            return best;
        }
    }

    public record Caret(double x, double y, double lineHeight, boolean visible) {
    }
}
