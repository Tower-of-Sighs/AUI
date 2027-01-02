package com.sighs.apricitytext;

import com.sighs.apricitytext.api.Caret;
import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.FontKey;
import com.sighs.apricitytext.api.FontMetrics;
import com.sighs.apricitytext.api.InlineBox;
import com.sighs.apricitytext.api.InlineEdges;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.LineArea;
import com.sighs.apricitytext.api.MeasuredRun;
import com.sighs.apricitytext.api.NormalizedText;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.ParagraphStyle;
import com.sighs.apricitytext.api.Range;
import com.sighs.apricitytext.api.Rect;
import com.sighs.apricitytext.api.RunStyle;
import com.sighs.apricitytext.api.Selection;
import com.sighs.apricitytext.api.TextEngine;
import com.sighs.apricitytext.api.WrapStyle;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.sighs.apricitytext.BrowserWrappingTest.FONT;
import static com.sighs.apricitytext.BrowserWrappingTest.MONO;
import static com.sighs.apricitytext.api.Caret.Affinity.*;
import static com.sighs.apricitytext.api.DeleteDirection.*;
import static com.sighs.apricitytext.api.HitMode.*;
import static org.junit.jupiter.api.Assertions.*;

class EditingTest {
    static final ParagraphStyle EDITOR = new ParagraphStyle(FONT, new WrapStyle(WrapStyle.WhiteSpace.PRE_WRAP,
            WrapStyle.WordBreak.NORMAL, WrapStyle.OverflowWrap.BREAK_WORD)).withEmptyLines(true);

    static LayoutResult layout(Paragraph paragraph, double width) {
        try (var engine = TextEngine.open(MONO)) {
            return engine.layout(engine.prepare(paragraph), Constraints.width(width));
        }
    }

    static LayoutResult editor(String text, double width) {
        return layout(Paragraph.builder(EDITOR).text(1, text).build(), width);
    }

    @Test
    void plainRowsKeepTheirOriginalOffsetsAndReadOnlyStopsAfterReflow() {
        var paragraph = Paragraph.plain(EDITOR, "abcdef");
        var result = layout(paragraph, 3);
        var row = result.lines().get(1).stops();
        assertEquals(new Caret(3, DOWNSTREAM), row.values().get(0).caret());
        assertEquals(new Caret(6, UPSTREAM), row.values().get(3).caret());
        assertEquals(1, row.lowerBound(4));
        assertEquals(new Caret(5), row.nearest(1.8).caret());
        assertThrows(UnsupportedOperationException.class, () -> row.values().clear());
        assertEquals(1, layout(paragraph, 8).lines().size());
        assertEquals(4, row.values().size());
        assertEquals(3, row.values().get(3).x());
    }

    @Test
    void normalizationWithAndWithoutSourceRangesAgrees() {
        for (var mode : WrapStyle.WhiteSpace.values()) {
            for (String text : List.of("", "  a   b ", "\r\n\t a \r\n ", " \u0301 ", "\u200B\n a", "a 👩‍💻  a")) {
                var result = NormalizedText.of(text, mode);
                assertEquals(result.text(), NormalizedText.content(text, mode));
                assertEquals(result.text().length(), result.sources().size());
            }
        }
        var collapsed = NormalizedText.of(" a  a ", WrapStyle.WhiteSpace.NORMAL);
        assertEquals(List.of(new Range(1, 2), new Range(2, 4), new Range(4, 5)), collapsed.sources());
        assertEquals(List.of(new Range(0, 1), new Range(5, 6)), collapsed.skipped());
    }

    @Test
    void t09DeletionUsesOriginalWholeEditUnitsInBothDirections() {
        for (String cluster : List.of("😀", "👩‍💻", "🇨🇳", "👋🏿", "a\u0301", "\r\n")) {
            String text = "a" + cluster + "b";
            var result = editor(text, 1);
            int end = text.length() - 1;
            var whole = new Range(1, end);
            assertEquals(whole, result.deletionRange(new Caret(1), FORWARD));
            assertEquals(whole, result.deletionRange(new Caret(end, UPSTREAM), BACKWARD));
            assertEquals(whole, result.deletionRange(new Caret(2), BACKWARD));
            assertEquals(whole, result.deletionRange(new Selection(new Caret(2), new Caret(1)), FORWARD));
            assertEquals("ab", text.substring(0, whole.start()) + text.substring(whole.end()));
            assertEquals(new Range(0, 0), result.deletionRange(new Caret(0), BACKWARD));
            assertEquals(new Range(end + 1, end + 1), result.deletionRange(new Caret(end + 1), FORWARD));
        }
    }

    @Test
    void t10AcrossTwoNodesAnEmojiHasTwoEdgesAndOneSelectionBox() {
        var result = layout(Paragraph.builder(EDITOR).text(1, "a👩").text(2, "\u200D💻b").build(), 12);
        var line = result.lines().get(0);
        assertEquals(List.of(0, 1, 6, 7), line.stops().values().stream().map(s -> s.caret().offset()).toList());
        assertEquals(6, result.next(new Caret(1)).offset());
        assertEquals(1, result.previous(new Caret(6)).offset());
        assertEquals(1, result.hitTest(1.9, 15, CONTENT).orElseThrow().caret().offset());
        assertEquals(6, result.hitTest(2.1, 15, CONTENT).orElseThrow().caret().offset());
        assertEquals(1, result.caretRect(new Caret(3, UPSTREAM)).orElseThrow().x());
        assertEquals(3, result.caretRect(new Caret(3, DOWNSTREAM)).orElseThrow().x());
        assertEquals(List.of(new Rect(1, 5, 2, 20)), result.selectionRects(new Range(3, 4)));
        assertEquals(2, result.hitTest(2, 15, CONTENT).orElseThrow().fragment().sources().size());
        assertThrows(UnsupportedOperationException.class, () -> line.stops().values().clear());
    }

    @Test
    void t11ObjectHitHalfSelectionAndDeletionUseItsOwnSourceAndBounds() {
        var big = new RunStyle(new FontKey("large", 30), 0, 40);
        var result = layout(Paragraph.builder(EDITOR).text(1, "a").object(2, new InlineBox(9, 35))
                .text(3, 2, "bc", big).build(), 20);
        var left = result.hitTest(2, 2, CONTENT).orElseThrow();
        var right = result.hitTest(9, 2, CONTENT).orElseThrow();
        assertEquals(2L, left.sourceId());
        assertEquals(1, left.caret().offset());
        assertEquals(2, right.caret().offset());
        assertEquals(new Range(1, 2), result.deletionRange(left.caret(), FORWARD));
        assertEquals(new Range(1, 2), result.deletionRange(right.caret(), BACKWARD));
        assertEquals(List.of(new Rect(1, 0, 9, 35), new Rect(10, 20, 1, 20)),
                result.selectionRects(new Range(1, 3)));
        assertTrue(result.hitTest(1.5, 37, CONTENT).isEmpty());
        assertEquals(50, result.caretRect(right.caret()).orElseThrow().height());
    }

    @Test
    void t12TerminalCrLfAndEmptyEditorKeepTheirOwnCaretLines() {
        var result = editor("a\r\n\n", 4);
        assertEquals(1, result.lines().get(0).logicalEnd());
        assertEquals(3, result.lines().get(0).nextStart());
        assertEquals(3, result.next(new Caret(1)).offset());
        assertEquals(1, result.previous(new Caret(3)).offset());
        assertEquals(2, result.lineOf(new Caret(4, UPSTREAM)));
        assertEquals(new Rect(0, 60, 0, 30), result.caretRect(new Caret(4)).orElseThrow());
        assertEquals(new Caret(4), result.hitTest(40, 200, NEAREST_CARET).orElseThrow().caret());
        assertTrue(result.hitTest(0, 70, CONTENT).isEmpty());
        assertEquals(List.of(new Rect(0, 5, 1, 20)), result.selectionRects(result.fullRange()));
        var empty = editor("", 0);
        assertEquals(new Caret(0), empty.hitTest(0, 0, NEAREST_CARET).orElseThrow().caret());
        assertEquals(new Caret(0), empty.next(new Caret(0)));
        assertEquals(new Caret(0), empty.previous(new Caret(0)));
        var noLine = layout(Paragraph.builder(new ParagraphStyle(FONT)).build(), 0);
        assertTrue(noLine.caretRect(new Caret(0)).isEmpty());
        assertTrue(noLine.hitTest(0, 0, NEAREST_CARET).isEmpty());
    }

    @Test
    void t13BothSidesOfASoftWrapRoundTripWithoutAddingADeletionUnit() {
        var result = editor("abcd", 2);
        var upstream = new Caret(2, UPSTREAM);
        var downstream = new Caret(2);
        assertEquals(upstream, result.hitTest(20, 8, NEAREST_CARET).orElseThrow().caret());
        assertEquals(downstream, result.hitTest(-8, 32, NEAREST_CARET).orElseThrow().caret());
        assertEquals(new Rect(2, 0, 0, 30), result.caretRect(upstream).orElseThrow());
        assertEquals(new Rect(0, 30, 0, 30), result.caretRect(downstream).orElseThrow());
        assertEquals(0, result.lineOf(upstream));
        assertEquals(1, result.lineOf(downstream));
        assertEquals(upstream, result.lineEnd(new Caret(1)));
        assertEquals(downstream, result.lineStart(new Caret(3)));
        assertEquals(3, result.next(upstream).offset());
        assertEquals(1, result.previous(downstream).offset());
        assertEquals(new Range(1, 2), result.deletionRange(downstream, BACKWARD));
        assertEquals(new Range(2, 3), result.deletionRange(upstream, FORWARD));
        assertTrue(result.hitTest(10, 20, CONTENT).isEmpty());
    }

    @Test
    void t15BackwardSelectionSurvivesNarrowingAndRestoringWithoutFontCalls() {
        var calls = new AtomicInteger();
        try (var engine = TextEngine.open(request -> {
            calls.incrementAndGet();
            return MONO.measure(request);
        })) {
            var prepared = engine.prepare(Paragraph.builder(EDITOR).text(1, "ab").text(2, "cdef").build());
            var wide = engine.layout(prepared, Constraints.width(9));
            var selected = new Selection(new Caret(5), new Caret(5)).extend(new Caret(1));
            var before = wide.selectionRects(selected.range());
            assertEquals(List.of(new Rect(1, 5, 4, 20)), before);
            var narrow = engine.reflow(wide, Constraints.width(2));
            assertEquals(List.of(new Rect(1, 5, 1, 20), new Rect(0, 35, 2, 20), new Rect(0, 65, 1, 20)),
                    narrow.selectionRects(selected.range()));
            var restored = engine.reflow(narrow, Constraints.width(9));
            assertEquals(before, restored.selectionRects(selected.range()));
            assertEquals(5, selected.anchor().offset());
            assertEquals(1, selected.focus().offset());
            assertEquals(1, calls.get());
        }
    }

    @Test
    void verticalNavigationKeepsThePreferredColumnAndSkipsFloatGaps() {
        try (var engine = TextEngine.open(MONO)) {
            var p = engine.prepare(Paragraph.builder(EDITOR).text(1, "abcd\nx\nabcdef").build());
            var result = engine.layout(p, Constraints.areas((i, y, h) -> y == 30 ? new LineArea(0, 0, 50)
                    : new LineArea(i == 2 ? 1 : 0, 10)));
            Caret shortLine = result.moveVertical(new Caret(3), 1, 3);
            assertEquals(6, shortLine.offset());
            assertEquals(9, result.moveVertical(shortLine, 1, 3).offset());
            assertEquals(3, result.moveVertical(shortLine, -1, 3).offset());
            assertEquals(shortLine, result.moveVertical(shortLine, Integer.MAX_VALUE, 3));
            assertTrue(result.hitTest(0.5, 42, CONTENT).isEmpty());
            assertEquals(1, result.hitTest(0.5, 42, NEAREST_CARET).orElseThrow().lineIndex());
        }
    }

    @Test
    void foldedSpaceAndPaddingAreNotExtraText() {
        var result = layout(Paragraph.builder(new ParagraphStyle(FONT)).text(1, "go ")
                .text(2, "  ").openSpan(3, null, new InlineEdges(2, 1)).text(4, "go").closeSpan().build(), 20);
        assertEquals(2, result.hitTest(2.2, 12, CONTENT).orElseThrow().caret().offset());
        assertEquals(5, result.hitTest(2.8, 12, CONTENT).orElseThrow().caret().offset());
        assertEquals(3L, result.hitTest(4, 12, CONTENT).orElseThrow().sourceId());
        assertEquals(3, result.caretRect(new Caret(5, UPSTREAM)).orElseThrow().x());
        assertEquals(5, result.caretRect(new Caret(5)).orElseThrow().x());
        assertEquals(List.of(new Rect(2, 5, 1, 20)), result.selectionRects(new Range(3, 4)));
        assertEquals(List.of(new Rect(5, 5, 2, 20)), result.selectionRects(new Range(5, 7)));
        assertEquals(5, result.next(new Caret(2)).offset());
    }

    @Test
    void hitUsesTheVisibleDecorationEvenWhenItExtendsBeyondItsOwnLine() {
        var result = layout(Paragraph.builder(EDITOR).text(1, "a\n")
                .openSpan(2, null, new InlineEdges(0, 2, 12, 12)).text(3, "b").closeSpan()
                .text(4, "\nc").build(), 10);
        for (int y : List.of(24, 62)) {
            var hit = result.hitTest(2, y, CONTENT).orElseThrow();
            assertEquals(2L, hit.sourceId());
            assertEquals(1, hit.lineIndex());
            assertEquals(1, result.lineOf(hit.caret()));
        }
        assertEquals(0, result.hitTest(2, 24, NEAREST_CARET).orElseThrow().lineIndex());
        assertEquals(2, result.hitTest(2, 62, NEAREST_CARET).orElseThrow().lineIndex());
        assertTrue(result.hitTest(2, 22, CONTENT).isEmpty());
    }

    @Test
    void shapedStopsAndNonMonotoneAdvancesAreQueriedWithoutRemeasuring() {
        var requests = new AtomicInteger();
        LayoutResult layout;
        try (var engine = TextEngine.open(request -> {
            requests.incrementAndGet();
            return new MeasuredRun(new FontMetrics(8, 2, 10), 0, 7.25, 5, 5, 15);
        })) {
            layout = engine.layout(engine.prepare(Paragraph.builder(EDITOR).text(1, "abcd").build()), Constraints.width(20));
        }
        assertEquals(7.25, layout.caretRect(new Caret(1)).orElseThrow().x());
        assertEquals(1, layout.hitTest(7, 5, NEAREST_CARET).orElseThrow().caret().offset());
        assertEquals(2, layout.hitTest(5, 5, NEAREST_CARET).orElseThrow().caret().offset());
        assertEquals(List.of(new Rect(5, 0, 2.25, 10)), layout.selectionRects(new Range(1, 2)));
        assertEquals(1, requests.get());
        assertThrows(IndexOutOfBoundsException.class, () -> layout.caretRect(new Caret(5)));
        assertThrows(IllegalArgumentException.class, () -> layout.hitTest(Double.NaN, 0, CONTENT));
    }
}
