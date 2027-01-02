package com.sighs.apricitytext;

import com.sighs.apricitytext.api.Caret;
import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.DisplayOptions;
import com.sighs.apricitytext.api.FontKey;
import com.sighs.apricitytext.api.FontMetrics;
import com.sighs.apricitytext.api.InlineBox;
import com.sighs.apricitytext.api.InlineEdges;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.LineArea;
import com.sighs.apricitytext.api.MeasuredRun;
import com.sighs.apricitytext.api.Measurement;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.ParagraphStyle;
import com.sighs.apricitytext.api.Range;
import com.sighs.apricitytext.api.Rect;
import com.sighs.apricitytext.api.RunStyle;
import com.sighs.apricitytext.api.TextAlign;
import com.sighs.apricitytext.api.TextEngine;
import com.sighs.apricitytext.api.WrapStyle;
import com.sighs.apricitytext.spi.FontMeasurer;
import com.sighs.apricitytext.spi.MeasureRequest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.sighs.apricitytext.BrowserWrappingTest.FONT;
import static com.sighs.apricitytext.BrowserWrappingTest.MONO;
import static com.sighs.apricitytext.EditingTest.EDITOR;
import static com.sighs.apricitytext.api.Caret.Affinity.*;
import static com.sighs.apricitytext.api.HitMode.*;
import static org.junit.jupiter.api.Assertions.*;

class TruncationTest {
    private static final ParagraphStyle SINGLE = new ParagraphStyle(FONT, new WrapStyle(WrapStyle.WhiteSpace.NOWRAP));

    private static LayoutResult display(Paragraph paragraph, double width, DisplayOptions options) {
        try (var engine = TextEngine.open(MONO)) {
            return engine.layout(engine.prepare(paragraph), Constraints.width(width), options);
        }
    }

    @Test
    void t14LimitTheSecondActualLineRemoveATallObjectAndKeepAllOriginalText() {
        var p = Paragraph.builder(EDITOR).object(1, new InlineBox(1, 36)).text(2, "A").hardBreak(3)
                .openSpan(4).text(5, "bc").object(6, new InlineBox(2, 55)).closeSpan()
                .hardBreak(7).text(8, "d").object(9, new InlineBox(1, 8)).build();
        var result = display(p, 4, DisplayOptions.ellipsis(2));
        assertEquals(new Measurement(4, 141, 3), result.measurement());
        assertEquals(new Measurement(3, 76, 2), result.visibleMeasurement());
        assertSame(result.lines().get(0), result.visibleLines().get(0));
        assertEquals(111, result.lines().get(2).top());
        var second = result.visibleLines().get(1);
        assertEquals(66, second.baseline());
        assertEquals("bc", result.text(second));
        assertEquals(6, second.logicalEnd());
        assertEquals(5, second.visibleEnd());
        var cut = result.truncations().get(0);
        assertEquals(new Range(5, 9), cut.hidden());
        assertEquals("…", cut.marker().text());
        assertEquals(new Rect(2, 51, 1, 20), cut.marker().bounds());
        assertEquals(66, cut.marker().baseline());
        assertEquals(new Rect(0, 51, 2, 20), result.boxesFor(4).get(0).bounds());
        assertFalse(result.boxesFor(4).get(0).last());
        assertTrue(result.objectsFor(6).isEmpty());
        assertTrue(result.objectsFor(9).isEmpty());
        assertEquals(1, result.objectsFor(1).size());
        assertTrue(result.hitTest(2.6, 55, CONTENT).isEmpty());
        assertTrue(result.hitTest(0.5, 120, CONTENT).isEmpty());
        var nearest = result.hitTest(2.6, 55, NEAREST_CARET).orElseThrow();
        assertEquals(cut.anchor(), nearest.caret());
        assertNull(nearest.sourceId());
        assertEquals(5, result.hitTest(20, 120, NEAREST_CARET).orElseThrow().caret().offset());
        assertEquals(-1, result.lineOf(new Caret(7)));
        assertEquals(2, result.fullLineOf(new Caret(7)));
        assertTrue(result.caretRect(new Caret(6)).isEmpty());
        assertTrue(result.selectionRects(new Range(5, 9)).isEmpty());
        assertEquals(List.of(new Range(0, 2), new Range(3, 5)), result.visibleRanges());
        assertEquals(result.fullRange(), result.selectAll().range());
        assertEquals("\uFFFCA\u2028bc\uFFFC\u2028d\uFFFC", result.prepared().paragraph().text());
        assertEquals(List.of(new Rect(0, 0, 1, 36), new Rect(1, 21, 1, 20), new Rect(0, 51, 2, 20)),
                result.selectionRects(result.fullRange()));
    }

    @Test
    void wideningRestoresHiddenOriginalAndReusesUnchangedLines() {
        try (var engine = TextEngine.open(MONO)) {
            var prepared = engine.prepare(Paragraph.builder(EDITOR).text(1, "abcdefghij").build());
            var narrow = engine.layout(prepared, Constraints.width(4), DisplayOptions.ellipsis(2));
            assertEquals(List.of("abcd", "efg"), narrow.visibleLines().stream().map(narrow::text).toList());
            assertEquals(new Range(7, 10), narrow.truncations().get(0).hidden());
            assertEquals(List.of("abcd", "efgh", "ij"), narrow.lines().stream().map(narrow::text).toList());
            assertEquals(4, narrow.next(new Caret(3)).offset());
            assertEquals(7, narrow.next(new Caret(7)).offset());
            var wide = engine.reflow(narrow, Constraints.width(10));
            assertEquals(narrow.options(), wide.options());
            assertSame(narrow.prepared(), wide.prepared());
            assertTrue(wide.truncations().isEmpty());
            assertSame(wide.lines().get(0), wide.visibleLines().get(0));
            assertEquals("abcdefghij", wide.text(wide.visibleLines().get(0)));
            assertEquals(narrow, engine.reflow(wide, Constraints.width(4)));
        }
    }

    @Test
    void clipCropsPartialGraphemeAndItsBoxButDoesNotInventACaretAtTheEdge() {
        var p = Paragraph.builder(SINGLE).openSpan(4).text(1, "a👩").text(2, "\u200D💻b")
                .closeSpan().object(3, new InlineBox(2, 7)).build();
        var result = display(p, 2.5, DisplayOptions.clip(1));
        var line = result.visibleLines().get(0);
        assertEquals("a👩‍💻", result.text(line));
        assertEquals(6, line.visibleEnd());
        assertEquals(2.5, line.width());
        assertEquals(new Rect(1, 5, 1.5, 20), line.fragments().get(1).bounds());
        assertEquals(new Rect(0, 5, 2.5, 20), result.boxesFor(4).get(0).bounds());
        assertEquals(List.of(new Rect(1, 5, 1.5, 20)), result.selectionRects(new Range(1, 6)));
        assertEquals(new Range(6, 8), result.truncations().get(0).hidden());
        assertNull(result.truncations().get(0).marker());
        assertTrue(result.caretRect(new Caret(6)).isEmpty());
        assertTrue(result.hitTest(2.5, 14, CONTENT).isEmpty());
        assertEquals(1, result.hitTest(2.25, 14, CONTENT).orElseThrow().caret().offset());
        assertTrue(result.objectsFor(3).isEmpty());
        assertEquals(2, line.stops().values().size());
    }

    @Test
    void ellipsisDropsOnlyWholeGraphemesAndNeverSelectsTheMarker() {
        var p = Paragraph.builder(SINGLE).text(1, "a👩").text(2, "\u200D💻bc").build();
        var shortLine = display(p, 3, DisplayOptions.ellipsis(1));
        assertEquals("a", shortLine.text(shortLine.visibleLines().get(0)));
        assertEquals(new Range(1, 8), shortLine.truncations().get(0).hidden());
        assertEquals(List.of(new Rect(0, 5, 1, 20)), shortLine.selectionRects(shortLine.fullRange()));
        var wider = display(p, 4, DisplayOptions.ellipsis(1));
        assertEquals("a👩‍💻", wider.text(wider.visibleLines().get(0)));
        assertEquals(new Range(6, 8), wider.truncations().get(0).hidden());
        var only = display(Paragraph.builder(SINGLE).text(1, "……").build(), 1, DisplayOptions.ellipsis(1));
        assertEquals("", only.text(only.visibleLines().get(0)));
        assertEquals(0, only.hitTest(0.75, 10, NEAREST_CARET).orElseThrow().caret().offset());
        assertTrue(only.hitTest(0.1, 10, CONTENT).isEmpty());
        assertTrue(only.selectionRects(only.fullRange()).isEmpty());
    }

    @Test
    void tooNarrowForMarkerFallsBackToClipAndZeroWidthDoesNotPaint() {
        var p = Paragraph.builder(SINGLE).text(1, "abc").build();
        var tiny = display(p, 0.5, DisplayOptions.ellipsis(1));
        assertNull(tiny.truncations().get(0).marker());
        assertEquals(List.of(new Rect(0, 5, 0.5, 20)), tiny.selectionRects(tiny.fullRange()));
        var zero = display(p, 0, DisplayOptions.ellipsis(1));
        assertNull(zero.truncations().get(0).marker());
        assertTrue(zero.visibleLines().get(0).fragments().isEmpty());
        assertTrue(zero.selectionRects(zero.fullRange()).isEmpty());
        assertTrue(zero.hitTest(0, 12, CONTENT).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> DisplayOptions.clip(-1));
    }

    @Test
    void actualMarkerWidthAndFallbackAreMeasuredOnlyIfHiddenContentExists() {
        List<String> requests = new ArrayList<>();
        FontMeasurer fonts = new FontMeasurer() {
            @Override
            public boolean hasGlyph(FontKey font, int codePoint) { return codePoint != 0x2026; }

            @Override
            public MeasuredRun measure(MeasureRequest request) {
                requests.add(request.content());
                if (!request.content().equals("...")) return MONO.measure(request);
                return new MeasuredRun(new FontMetrics(15, 5, 30), 0, 0.5, 1, 1.5);
            }
        };
        try (var engine = TextEngine.open(fonts)) {
            var p = engine.prepare(Paragraph.builder(SINGLE).text(1, "abcde").build());
            var wide = engine.layout(p, Constraints.width(5), DisplayOptions.ellipsis(1));
            assertFalse(requests.contains("..."));
            var narrow = engine.reflow(wide, Constraints.width(3.5));
            var marker = narrow.truncations().get(0).marker();
            assertEquals("...", marker.text());
            assertEquals(1.5, marker.bounds().width());
            assertEquals("ab", narrow.text(narrow.visibleLines().get(0)));
            assertEquals(1, requests.stream().filter("..."::equals).count());
            assertEquals(new Caret(2, UPSTREAM), narrow.hitTest(3, 12, NEAREST_CARET).orElseThrow().caret());
        }
    }

    @Test
    void contextDependentCutsAreReshapedAndAlignedWithTheMarker() {
        try (var engine = TextEngine.open(request -> {
            if (request.content().equals("ab")) return new MeasuredRun(new FontMetrics(15, 5, 30), 0, 1, 2.5);
            var run = MONO.measure(request);
            double[] positions = new double[run.stopCount()];
            for (int i = 0; i < positions.length; i++) positions[i] = run.position(i);
            return new MeasuredRun(run.metrics(), positions);
        })) {
            var p = engine.prepare(Paragraph.builder(SINGLE.withAlignment(TextAlign.CENTER, 1))
                    .openSpan(4, null, new InlineEdges(1, 1)).text(1, "abcd").closeSpan().build());
            var result = engine.layout(p, Constraints.areas((i, y, h) -> new LineArea(3, 8)), DisplayOptions.ellipsis(1));
            var line = result.visibleLines().get(0);
            assertEquals("a", result.text(line));
            assertEquals(4.5, line.x());
            assertEquals(5.5, line.fragments().get(0).originX());
            assertEquals(6.5, result.truncations().get(0).marker().bounds().x());
            assertEquals(2, result.boxesFor(4).get(0).bounds().width());
        }
    }

    @Test
    void negativeIndentClipsTheStartWithoutInventingATrailingEllipsis() {
        var shifted = SINGLE.withAlignment(TextAlign.START, -2);
        var shortText = Paragraph.builder(shifted).text(1, "abcde").build();
        var clipped = display(shortText, 4, DisplayOptions.ellipsis(1));
        assertEquals("cde", clipped.text(clipped.visibleLines().get(0)));
        assertEquals(new Range(0, 2), clipped.truncations().get(0).hidden());
        assertNull(clipped.truncations().get(0).marker());
        assertEquals(3, clipped.visibleMeasurement().width());
        assertTrue(clipped.caretRect(new Caret(1)).isEmpty());

        var longText = Paragraph.builder(shifted).text(1, "abcdefgh").build();
        var both = display(longText, 4, DisplayOptions.ellipsis(1));
        assertEquals("cde", both.text(both.visibleLines().get(0)));
        assertEquals(new Range(0, 2), both.truncations().get(0).hidden());
        assertEquals(new Range(5, 8), both.truncations().get(1).hidden());
        assertEquals(new Rect(3, 5, 1, 20), both.truncations().get(1).marker().bounds());
        assertEquals(List.of(new Rect(0, 5, 3, 20)), both.selectionRects(both.fullRange()));
        assertEquals(4, both.visibleMeasurement().width());
    }

    @Test
    void onlyTheMarkerRemainsWhenNegativeIndentHidesThePrefixAndItsTrailingPadding() {
        var shifted = SINGLE.withAlignment(TextAlign.START, -3);
        var p = Paragraph.builder(shifted).openSpan(1, null, new InlineEdges(0, 2))
                .text(2, "a").closeSpan().text(3, "bc").build();
        var result = display(p, 1, DisplayOptions.ellipsis(1));
        assertEquals(List.of(), result.visibleRanges());
        assertEquals(List.of(), result.selectionRects(result.fullRange()));
        assertEquals(new Range(0, 1), result.truncations().get(0).hidden());
        var cut = result.truncations().get(1);
        assertEquals(new Range(1, 3), cut.hidden());
        assertEquals(1, cut.anchor().offset());
        assertEquals(0, result.caretRect(cut.anchor()).orElseThrow().x());
        assertTrue(result.hitTest(0.5, 10, CONTENT).isEmpty());
        assertEquals(cut.anchor(), result.hitTest(0.5, 10, NEAREST_CARET).orElseThrow().caret());
    }

    @Test
    void clippingReversedAdvancesExcludesHiddenInteriorTextEvenWhenTheEndFits() {
        try (var engine = TextEngine.open(request ->
                new MeasuredRun(new FontMetrics(15, 5, 30), 0, 1, 7, 8, 9, 2, 3))) {
            var p = engine.prepare(Paragraph.builder(SINGLE).text(1, "abcdef").build());
            var result = engine.layout(p, Constraints.width(4), DisplayOptions.clip(1));
            assertEquals(List.of(new Range(0, 2), new Range(4, 6)), result.visibleRanges());
            assertEquals("abef", result.text(result.visibleLines().get(0)));
            assertEquals(new Range(2, 4), result.truncations().get(0).hidden());
            assertTrue(result.caretRect(new Caret(3)).isEmpty());
            assertTrue(result.hitTest(5, 10, CONTENT).isEmpty());
            assertTrue(result.selectionRects(new Range(2, 4)).isEmpty());
            assertEquals(List.of(new Rect(2, 5, 2, 20)), result.selectionRects(new Range(4, 5)));
        }
    }

    @Test
    void longContextDependentRunDoesNotReshapeEveryDiscardedPrefix() {
        var sizes = new ArrayList<Integer>();
        try (var engine = TextEngine.open(request -> {
            int count = request.stops().size();
            sizes.add(count - 1);
            double[] positions = new double[count];
            for (int i = 1; i < count; i++) positions[i] = i;
            // A new line end changes the last advance, so the original stops are estimates only.
            if (count > 2) positions[count - 1] += 0.5;
            return new MeasuredRun(new FontMetrics(15, 5, 30), positions);
        })) {
            var p = engine.prepare(Paragraph.builder(SINGLE).text(1, "w".repeat(1024)).build());
            sizes.clear();
            var result = engine.layout(p, Constraints.width(20), DisplayOptions.ellipsis(1));
            assertEquals(18, result.visibleLines().get(0).visibleEnd());
            assertEquals(18.5, result.truncations().get(0).marker().bounds().x());
            assertEquals(List.of(1, 19, 18), sizes);
        }
    }

    @Test
    void partiallyVisibleObjectRetainsItsSourceAndOnlyTheVisibleCaret() {
        var p = Paragraph.builder(SINGLE).text(1, "a").object(2, new InlineBox(4, 10)).text(3, "b").build();
        var result = display(p, 2.5, DisplayOptions.clip(1));
        var obj = result.objectsFor(2).get(0);
        assertEquals(new Rect(1, 10, 1.5, 10), obj.bounds());
        assertEquals(List.of(obj.bounds()), result.selectionRects(new Range(1, 2)));
        assertEquals(2L, result.hitTest(2.2, 12, CONTENT).orElseThrow().sourceId());
        assertTrue(result.hitTest(2.5, 12, CONTENT).isEmpty());
        assertTrue(result.caretRect(new Caret(2)).isEmpty());
        var cut = result.truncations().get(0);
        assertEquals(new Range(2, 3), cut.hidden());
        assertEquals(1, cut.anchor().offset());
        assertEquals(1, result.caretRect(cut.anchor()).orElseThrow().x());
    }

    @Test
    void eachOverflowingRowHasItsOwnMarkerAndLiteralDotsRemainSelectable() {
        var p = Paragraph.builder(SINGLE).text(1, "...abc").hardBreak(2).text(3, "12345")
                .hardBreak(4).text(5, "xy").build();
        var result = display(p, 4, DisplayOptions.ellipsis(0));
        assertEquals(List.of("...", "123", "xy"), result.visibleLines().stream().map(result::text).toList());
        var cuts = result.truncations();
        assertEquals(2, cuts.size());
        assertEquals(new Range(3, 6), cuts.get(0).hidden());
        assertEquals(new Range(10, 12), cuts.get(1).hidden());
        assertEquals(List.of(new Rect(0, 5, 3, 20), new Rect(0, 35, 3, 20), new Rect(0, 65, 2, 20)),
                result.selectionRects(result.fullRange()));
        assertEquals(1L, result.hitTest(2.5, 10, CONTENT).orElseThrow().sourceId());
        for (var cut : cuts) {
            assertEquals("…", cut.marker().text());
            double y = cut.marker().baseline();
            assertTrue(result.hitTest(3.5, y, CONTENT).isEmpty());
            assertEquals(cut.anchor(), result.hitTest(3.5, y, NEAREST_CARET).orElseThrow().caret());
        }
    }

    @Test
    void markerUsesTheRetainedStyleAndReflowRefreshesBothFontAndCaretPositions() {
        var large = new RunStyle(new FontKey("big", 40), 0, 60);
        class Fonts implements FontMeasurer {
            int scale = 1;

            @Override
            public long revision() { return scale; }

            @Override
            public MeasuredRun measure(MeasureRequest request) {
                boolean big = request.font().equals(large.font());
                double[] positions = new double[request.stops().size()];
                for (int i = 1; i < positions.length; i++) positions[i] = i * scale * (big ? 2 : 1);
                return new MeasuredRun(big ? new FontMetrics(30, 10, 60) : new FontMetrics(15, 5, 30),
                        positions, true, List.of());
            }
        }
        var fonts = new Fonts();
        try (var engine = TextEngine.open(fonts)) {
            var p = Paragraph.builder(SINGLE.withAlignment(TextAlign.RIGHT, 0))
                    .text(1, "a").text(2, 0, "BC", large).object(3, new InlineBox(4, 100)).build();
            var initial = engine.layout(engine.prepare(p), Constraints.width(6), DisplayOptions.ellipsis(1));
            var mark = initial.truncations().get(0).marker();
            assertEquals("aB", initial.text(initial.visibleLines().get(0)));
            assertEquals(large, mark.style());
            assertEquals(new Rect(4, 10, 2, 40), mark.bounds());
            assertEquals(60, initial.visibleMeasurement().height());
            assertEquals(2, initial.caretRect(new Caret(1)).orElseThrow().x());
            fonts.scale = 2;
            var updated = engine.reflow(initial, Constraints.width(6));
            assertEquals("a", updated.text(updated.visibleLines().get(0)));
            assertEquals(FONT, updated.truncations().get(0).marker().style());
            assertEquals(30, updated.visibleMeasurement().height());
            assertEquals(4, updated.caretRect(new Caret(1)).orElseThrow().x());
            assertEquals(2, initial.caretRect(new Caret(1)).orElseThrow().x());
        }
    }

    @Test
    void clampWithoutMarkerPreservesOverflowAndTheFinalVisibleAffinity() {
        var p = Paragraph.builder(EDITOR).text(1, "abcdefgh").build();
        var result = display(p, 4, new DisplayOptions(1, DisplayOptions.Overflow.VISIBLE));
        assertEquals(1, result.visibleLines().size());
        assertNull(result.truncations().get(0).marker());
        assertEquals(0, result.lineOf(new Caret(4, UPSTREAM)));
        assertEquals(-1, result.lineOf(new Caret(4, DOWNSTREAM)));
        assertTrue(result.caretRect(new Caret(4, DOWNSTREAM)).isEmpty());
        assertEquals(4, result.lineEnd(new Caret(1)).offset());
        var overflow = display(Paragraph.builder(SINGLE).text(1, "abcde").build(), 2, DisplayOptions.ALL);
        assertEquals(5, overflow.visibleMeasurement().width());
        assertEquals(1L, overflow.hitTest(4.4, 10, CONTENT).orElseThrow().sourceId());
    }
}
