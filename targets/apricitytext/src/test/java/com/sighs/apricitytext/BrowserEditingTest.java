package com.sighs.apricitytext;

import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.DisplayOptions;
import com.sighs.apricitytext.api.FontKey;
import com.sighs.apricitytext.api.FontMetrics;
import com.sighs.apricitytext.api.HitMode;
import com.sighs.apricitytext.api.InlineBox;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.MeasuredRun;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.ParagraphStyle;
import com.sighs.apricitytext.api.Range;
import com.sighs.apricitytext.api.RunStyle;
import com.sighs.apricitytext.api.TextEngine;
import com.sighs.apricitytext.api.WrapStyle;
import com.sighs.apricitytext.spi.FontMeasurer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.sighs.apricitytext.BrowserInlineTest.rect;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Edge 155.0.4283.62, scale 1, en. CSS: font:20px/31px 'Courier New';font-kerning:none;
 * white-space:pre-wrap;overflow-wrap:break-word;width:48.1px. All coordinates are block-local.
 * caretPositionFromPoint offsets count UTF-16 from the start of the block across text nodes.
 * Text rectangles use Range.getClientRects(), objects use getBoundingClientRect().
 */
class BrowserEditingTest {
    private static final RunStyle STYLE = new RunStyle(new FontKey("Courier New", 20), 0, 31);
    private static final ParagraphStyle WRAP = new ParagraphStyle(STYLE, new WrapStyle(WrapStyle.WhiteSpace.PRE_WRAP,
            WrapStyle.WordBreak.NORMAL, WrapStyle.OverflowWrap.BREAK_WORD));
    private static final FontMeasurer FONT = request -> {
        int[] stops = request.stops().toArray();
        double[] x = new double[stops.length];
        for (int i = 1; i < x.length; i++) {
            int start = request.range().start() + stops[i - 1];
            x[i] = x[i - 1] + (request.text().startsWith("👩‍💻", start) ? 27.453125 : 12);
        }
        return new MeasuredRun(new FontMetrics(17, 6, 31), x, true, List.of());
    };

    private static LayoutResult layout(Paragraph paragraph, double width) {
        try (var engine = TextEngine.open(FONT)) {
            return engine.layout(engine.prepare(paragraph), Constraints.width(width));
        }
    }

    private static void point(LayoutResult result, double x, double y, int offset, int index) {
        var hit = result.hitTest(x, y, HitMode.NEAREST_CARET).orElseThrow();
        assertEquals(offset, hit.caret().offset());
        assertEquals(index, hit.lineIndex());
        assertEquals(index, result.lineOf(hit.caret()));
        assertEquals(index * 31, result.caretRect(hit.caret()).orElseThrow().y(), 0.25);
    }

    @Test
    void softWrapHitsAndRangeAcrossThreeLinesThenTwo() {
        try (var engine = TextEngine.open(FONT)) {
            var p = engine.prepare(Paragraph.builder(WRAP).text(1, "abcdefghij").build());
            var narrow = engine.layout(p, Constraints.width(48.1));
            point(narrow, 1, 14, 0, 0);
            point(narrow, 6.5, 14, 1, 0);
            point(narrow, 47, 14, 4, 0);
            point(narrow, 1, 46, 4, 1);
            point(narrow, 28, 48, 6, 1);
            point(narrow, 47, 46, 8, 1);
            point(narrow, 0.5, 74, 8, 2);
            point(narrow, 35, 74, 10, 2);

            var range = new Range(1, 9);
            var before = narrow.selectionRects(range);
            assertEquals(3, before.size());
            rect(before.get(0), 12, 4, 36.015625, 23);
            rect(before.get(1), 0, 35, 48.015625, 23);
            rect(before.get(2), 0, 66, 12.015625, 23);
            var after = engine.reflow(narrow, Constraints.width(84.1)).selectionRects(range);
            assertEquals(2, after.size());
            rect(after.get(0), 12, 4, 72.015625, 23);
            rect(after.get(1), 0, 35, 24.015625, 23);
        }
    }

    @Test
    void emojiAndCollapsedSpacesKeepOriginalOffsets() {
        var emoji = layout(Paragraph.builder(WRAP).text(1, "a👩‍💻b").build(), 200);
        for (int x : List.of(10, 14, 19)) point(emoji, x, 14, 1, 0);
        for (int x : List.of(33, 40)) point(emoji, x, 14, 6, 0);
        point(emoji, 50, 14, 7, 0);
        rect(emoji.selectionRects(new Range(1, 6)).get(0), 12, 4, 27.46875, 23);

        // white-space:normal
        var folded = layout(Paragraph.builder(new ParagraphStyle(STYLE)).text(1, "go   go").build(), 120);
        point(folded, 25, 14, 2, 0);
        point(folded, 35, 14, 5, 0);
        point(folded, 38, 14, 5, 0);
        rect(folded.selectionRects(new Range(5, 7)).get(0), 36, 4, 24.015625, 23);
    }

    @Test
    void spanAndInlineObjectRanges() {
        // a<span>bc</span>d
        var rich = layout(Paragraph.builder(WRAP).text(1, "a").openSpan(2).text(3, "bc")
                .closeSpan().text(4, "d").build(), 48.1);
        point(rich, 11, 14, 1, 0);
        point(rich, 23, 14, 2, 0);
        point(rich, 34, 14, 3, 0);
        point(rich, 46, 14, 4, 0);
        rect(rich.selectionRects(new Range(1, 3)).get(0), 12.015625, 4, 24.015625, 23);

        // a<i style="display:inline-block;width:24px;height:18px"></i>b
        var image = layout(Paragraph.builder(WRAP).text(1, "a").object(2, new InlineBox(24, 18))
                .text(3, "b").build(), 100);
        rect(image.selectionRects(new Range(1, 2)).get(0), 12.015625, 3, 24, 18);
    }

    @Test
    void singleLineEllipsisAndTwoLineClampUseOnlyTheVisibleTextRect() {
        // overflow:hidden with either white-space:nowrap;text-overflow:ellipsis or
        // display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical.
        // DOM Range also reports hidden text. Compare only the painted prefix of the final row.
        var nowrap = new ParagraphStyle(STYLE, new WrapStyle(WrapStyle.WhiteSpace.NOWRAP));
        try (var engine = TextEngine.open(FONT)) {
            for (int count : List.of(1, 2)) {
                var p = engine.prepare(Paragraph.builder(count == 1 ? nowrap : WRAP).text(1, "abcdefghij").build());
                var result = engine.layout(p, Constraints.width(48.1), DisplayOptions.ellipsis(count));
                assertEquals(count * 31, result.visibleMeasurement().height(), 0.25);
                var selected = result.selectionRects(result.fullRange());
                assertEquals(count, selected.size());
                rect(selected.get(count - 1), 0, count == 1 ? 4 : 35, 36.015625, 23);
            }
        }
    }
}
