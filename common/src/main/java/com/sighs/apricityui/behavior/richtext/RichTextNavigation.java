package com.sighs.apricityui.behavior.richtext;

import com.sighs.apricitytext.api.Caret.Affinity;
import com.sighs.apricitytext.api.Fragment;
import java.util.IdentityHashMap;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.render.Rect;
import com.sighs.apricityui.style.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * 富文本光标几何与行移动：把单元扁平文本的归一化偏移映射到**视觉行**（同一视觉行的
 * 多个 run 合并为一行，与 {@code TextSelection.locateRuns} / {@code Element.drawChildTextRuns}
 * 同一套 run 几何公式），支撑光标绘制与 Home/End/↑/↓ 移动。
 */
public final class RichTextNavigation {
    /**
     * 单元的全部视觉行（y0 优先排序；原子对象段并入其所属文本行）。
     */
    public static List<VisualLine> linesOf(Element unit) {
        if (unit == null) return List.of();
        var flow = TextFlowGeometry.of(unit);
        Position origin = Rect.of(unit).getContentPosition();
        double x = origin.x - unit.scrollLeft;
        List<VisualLine> rows = new ArrayList<>();
        var parts = new IdentityHashMap<Fragment, TextFlowGeometry.Line>();
        for (var line : flow.lines()) parts.put(line.run().fragment(), line);
        int base = 0;
        for (var placement : flow.paragraphs()) {
            var layout = placement.result();
            for (var line : layout.visibleLines()) {
                double y = origin.y + placement.top() + line.top();
                List<RunSegment> segments = new ArrayList<>();
                for (var part : line.fragments()) {
                    var row = parts.get(part);
                    int offset = base + part.displayRange().start();
                    Text text = row == null ? Text.of(unit) : row.run().text();
                    var advances = row == null ? TextFlowGeometry.Advances.of(layout, part) : row.advances();
                    String content = part.object() == null ? layout.text(part) : "";
                    segments.add(new RunSegment(text, content, offset, x + part.originX(), y,
                            part.bounds().width(), advances));
                }
                var range = line.displayRange();
                rows.add(new VisualLine(base + range.start(), base + range.end(), y, line.height(),
                        List.copyOf(segments), x + line.x()));
            }
            base += layout.prepared().displayText().length();
        }
        return rows;
    }

    /**
     * 包含给定归一化偏移的视觉行；偏移落在行间隙时取最近行。
     */
    public static VisualLine locateLine(Element unit, int normOffset) {
        return locateLine(linesOf(unit), normOffset, Affinity.UPSTREAM);
    }

    static VisualLine locateLine(List<VisualLine> lines, int normOffset, Affinity affinity) {
        if (lines.isEmpty()) return null;
        if (affinity == Affinity.DOWNSTREAM) {
            for (var line : lines) if (line.startNorm() == normOffset) return line;
        }
        for (VisualLine line : lines) {
            if (normOffset >= line.startNorm() && normOffset <= line.endNorm()) {
                return line;
            }
        }
        VisualLine best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (VisualLine line : lines) {
            int distance;
            if (normOffset < line.startNorm()) {
                distance = line.startNorm() - normOffset;
            } else {
                distance = normOffset - line.endNorm();
            }
            if (distance < bestDistance) {
                bestDistance = distance;
                best = line;
            }
        }
        return best;
    }

    /**
     * 当前视觉行首（Home）。
     */
    public static int lineStartOffset(Element unit, int normOffset) {
        VisualLine line = locateLine(unit, normOffset);
        return line == null ? 0 : line.startNorm();
    }

    /**
     * 当前视觉行尾（End）。
     */
    public static int lineEndOffset(Element unit, int normOffset) {
        VisualLine line = locateLine(unit, normOffset);
        return line == null ? normOffset : line.endNorm();
    }

    /**
     * 上/下移动：目标行取视觉顺序上一条/下一条，保持视觉列。
     */
    public static int lineMoveOffset(Element unit, int normOffset, int delta) {
        if (delta == 0) return normOffset;
        List<VisualLine> lines = linesOf(unit);
        if (lines.isEmpty()) return normOffset;
        int current = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (normOffset >= lines.get(i).startNorm() && normOffset <= lines.get(i).endNorm()) {
                current = i;
                break;
            }
        }
        if (current < 0) {
            VisualLine nearest = locateLine(unit, normOffset);
            current = nearest == null ? 0 : lines.indexOf(nearest);
        }
        int target = Math.max(0, Math.min(current + delta, lines.size() - 1));
        if (target == current) return normOffset;
        return lines.get(target).offsetForX(lines.get(current).xForOffset(normOffset));
    }

    /**
     * 归一化偏移 → 光标坐标（左上角 + 行高），供画光标。
     */
    public static Caret caretPosition(Element unit, int normOffset) {
        return caretPosition(unit, normOffset, Affinity.UPSTREAM);
    }

    public static Caret caretPosition(Element unit, int normOffset, Affinity affinity) {
        VisualLine line = locateLine(linesOf(unit), normOffset, affinity);
        if (line == null) {
            var origin = Rect.of(unit).getContentPosition();
            return new Caret(origin.x - unit.scrollLeft, origin.y, Text.of(unit).lineHeight);
        }
        return new Caret(line.xForOffset(normOffset), line.y0(), line.lineHeight());
    }

    /**
     * 视觉行内的一段（run 或原子对象）：归一化区间 [startNorm, startNorm+占位长度) 与几何。
     */
    public record RunSegment(Text text, String content, int startNorm, double x0, double y0, double width,
                             TextFlowGeometry.Advances advances) {
        public RunSegment(Text text, String content, int startNorm, double x0, double y0, double width) {
            this(text, content, startNorm, x0, y0, width, null);
        }
    }

    /**
     * 一个视觉行：多个 run 段的合并（段按 x0 顺序，行内偏移经各段度量）。
     */
    public record VisualLine(int startNorm, int endNorm, double y0, double lineHeight,
                             List<RunSegment> segments, double originX) {
        @Deprecated
        public VisualLine(int startNorm, int endNorm, double y0, double lineHeight, List<RunSegment> segments) {
            this(startNorm, endNorm, y0, lineHeight, segments, segments.isEmpty() ? 0 : segments.get(0).x0());
        }

        /**
         * 行内归一化偏移 → 绝对 X 坐标。
         */
        public double xForOffset(int normOffset) {
            double x = originX;
            for (var segment : segments) {
                if (normOffset <= segment.startNorm()) return segment.x0();
                int relative = normOffset - segment.startNorm();
                if (relative < segment.content().length()) return segment.x0() + segment.advances().xAt(relative);
                x = segment.x0() + segment.width();
            }
            return x;
        }

        /**
         * 绝对 X 坐标 → 行内最近的字符偏移。
         */
        public int offsetForX(double x) {
            if (segments.isEmpty()) return startNorm;
            for (var segment : segments) {
                if (x <= segment.x0() + segment.width()) {
                    return segment.startNorm() + (segment.content().isEmpty() ? 0
                            : segment.advances().offsetAt(x - segment.x0()));
                }
            }
            return endNorm;
        }
    }

    /**
     * 光标位置：左上角坐标 + 行高。
     */
    public record Caret(double x, double y, double lineHeight) {
    }
}
