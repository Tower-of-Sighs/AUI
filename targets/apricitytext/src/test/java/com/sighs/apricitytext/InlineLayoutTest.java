package com.sighs.apricitytext;

import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.Direction;
import com.sighs.apricitytext.api.FontKey;
import com.sighs.apricitytext.api.FontMetrics;
import com.sighs.apricitytext.api.Fragment;
import com.sighs.apricitytext.api.InlineBox;
import com.sighs.apricitytext.api.InlineEdges;
import com.sighs.apricitytext.api.IntrinsicWidths;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.MeasuredRun;
import com.sighs.apricitytext.api.Measurement;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.ParagraphStyle;
import com.sighs.apricitytext.api.Range;
import com.sighs.apricitytext.api.Rect;
import com.sighs.apricitytext.api.RunStyle;
import com.sighs.apricitytext.api.SourceSlice;
import com.sighs.apricitytext.api.SpanBox;
import com.sighs.apricitytext.api.TextAlign;
import com.sighs.apricitytext.api.TextEngine;
import com.sighs.apricitytext.api.TextLine;
import com.sighs.apricitytext.api.VerticalAlign;
import com.sighs.apricitytext.api.WrapStyle;
import com.sighs.apricitytext.spi.FontMeasurer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class InlineLayoutTest {
    private static final RunStyle SMALL = new RunStyle(new FontKey("test", 10));
    private static final RunStyle LARGE = new RunStyle(new FontKey("test", 20), 0, 24);
    private static final ParagraphStyle STYLE = new ParagraphStyle(SMALL);
    private static final FontMetrics DEFAULT = new FontMetrics(8, 2, 10, 4);
    private static final FontMeasurer MONO = request -> {
        double[] x = new double[request.stops().size()];
        double size = request.font().size();
        for (int i = 1; i < x.length; i++) x[i] = i * size / 10;
        return new MeasuredRun(size == 10 ? DEFAULT : new FontMetrics(14, 6, 20), x, true, List.of());
    };

    private static LayoutResult layout(Paragraph paragraph, double width) {
        try (var engine = TextEngine.open(MONO)) {
            var p = engine.prepare(paragraph);
            var constraint = Constraints.width(width);
            var result = engine.layout(p, constraint);
            assertEquals(engine.measure(p, constraint), result.measurement());
            return result;
        }
    }

    @Test
    void t06SplittingTheNumberForPaintDoesNotBreakItOrReshapeIt() {
        var plain = layout(Paragraph.builder(STYLE).text(1, "aa 12345678").build(), 7);
        var rich = layout(Paragraph.builder(STYLE).text(1, "aa ").openSpan(4).text(2, "1234")
                .closeSpan().text(3, "5678").build(), 7);
        assertEquals(List.of("aa", "12345678"), rich.lines().stream().map(rich::text).toList());
        assertEquals(plain.measurement(), rich.measurement());
        assertEquals(plain.prepared().intrinsics(), rich.prepared().intrinsics());
        var parts = rich.lines().get(1).fragments();
        assertEquals(2, parts.size());
        assertSame(parts.get(0).run(), parts.get(1).run());
        assertEquals(new Rect(0, 10, 4, 10), parts.get(0).bounds());
        assertEquals(new Rect(4, 10, 4, 10), parts.get(1).bounds());
        assertEquals(7, parts.get(0).lastStop());
        assertEquals(7, parts.get(1).firstStop());
    }

    @Test
    void t07EachLayerGetsOneBoxPerLineWithoutMovingTheSuffix() {
        var plain = layout(Paragraph.builder(STYLE).text(1, "aa abc de fgh").text(2, "z").build(), 7);
        var rich = layout(Paragraph.builder(STYLE).text(1, "aa ").openSpan(11).text(3, "a")
                .openSpan(12, null, new InlineEdges(0, 0, 2, 3)).text(4, "bc de")
                .closeSpan().text(5, " fgh").closeSpan().text(2, "z").build(), 7);
        assertEquals(plain.measurement(), rich.measurement());
        assertEquals(plain.lines().stream().map(TextLine::baseline).toList(),
                rich.lines().stream().map(TextLine::baseline).toList());
        assertEquals(List.of(new Rect(3, 0, 3, 10), new Rect(0, 10, 6, 10)),
                rich.boxesFor(11).stream().map(SpanBox::bounds).toList());
        assertEquals(List.of(new Rect(4, -2, 2, 15), new Rect(0, 8, 2, 15)),
                rich.boxesFor(12).stream().map(SpanBox::bounds).toList());
        assertEquals(new Range(2, 3), rich.boxesFor(12).get(0).fragments());
        assertEquals(new Range(7, 9), rich.boxesFor(12).get(1).range());
        assertEquals(plain.lines().get(1).fragments().get(1).bounds(), rich.lines().get(1).fragments().get(2).bounds());
        assertThrows(UnsupportedOperationException.class, () -> rich.lines().get(0).boxes().clear());
        assertThrows(UnsupportedOperationException.class, () -> rich.lines().get(0).fragments().clear());
        assertThrows(UnsupportedOperationException.class, () -> rich.boxesFor(12).clear());
    }

    @Test
    void t11TextObjectAndMixedLineHeightsShareOneBaseline() {
        var image = new InlineBox(4.5, 25, 21);
        var paragraph = Paragraph.builder(STYLE).text(1, "a").object(2, image)
                .text(3, 7, "xy", LARGE).text(4, "z").hardBreak(5).text(6, "last").build();
        var result = layout(paragraph, 20);
        var first = result.lines().get(0);
        assertEquals(new Measurement(10.5, 39, 2), result.measurement());
        assertEquals(21, first.baseline());
        assertEquals(37, result.lines().get(1).baseline());
        assertTrue(first.fragments().stream().allMatch(f -> f.baseline() == 21));
        var object = result.objectsFor(2).get(0);
        assertSame(image, object.object());
        assertEquals(new Range(1, 2), object.range());
        assertEquals(new Rect(1, 0, 4.5, 25), object.bounds());
        assertEquals(new Rect(5.5, 7, 4, 20), first.fragments().get(2).bounds());
        assertEquals(new Rect(9.5, 13, 1, 10), first.fragments().get(3).bounds());
        assertEquals("xy", result.text(first.fragments().get(2)));
        assertTrue(result.objectsFor(3).isEmpty());
    }

    @Test
    void t19CollapsedSpacesAndRepeatedWordsKeepPreciseSourceSlices() {
        var paragraph = Paragraph.builder(STYLE).text(10, "go ").text(11, 4, "  g", SMALL)
                .text(12, "o").text(13, " go").build();
        var result = layout(paragraph, 2);
        var second = result.lines().get(1).fragments();
        assertEquals(List.of(11L, 12L), second.stream().map(Fragment::sourceId).toList());
        assertEquals(List.of(new Range(5, 6), new Range(6, 7)), second.stream().map(Fragment::range).toList());
        assertEquals(new Range(6, 7), second.get(0).sources().get(0).localRange());
        var space = layout(paragraph, 10).lines().get(0).fragments().get(1);
        assertEquals(new Range(2, 5), space.range());
        assertEquals(new Range(2, 3), space.displayRange());
        assertEquals(List.of(10L, 11L), space.sources().stream().map(SourceSlice::sourceId).toList());
        assertEquals(1, space.bounds().width());
    }

    @Test
    void crossFontEmojiHasOnePaintRectAndAllOwners() {
        var p = Paragraph.builder(STYLE).text(1, "a👩").openSpan(20).text(2, 1, "\u200D💻b", LARGE).closeSpan().build();
        var result = layout(p, 8);
        var pieces = result.lines().get(0).fragments();
        assertEquals(List.of("a", "👩‍💻", "b"), pieces.stream().map(result::text).toList());
        var emoji = pieces.get(1);
        assertEquals(new Range(1, 6), emoji.range());
        assertEquals(SMALL, emoji.run().style());
        assertEquals(2, emoji.sources().size());
        assertEquals(1, emoji.bounds().width());
        assertEquals(4, result.measurement().width());
        assertThrows(UnsupportedOperationException.class, () -> emoji.sources().clear());
    }

    @Test
    void fragmentPositionsUseShapedCutStopsEvenAcrossPaintBoundaries() {
        List<String> requests = new ArrayList<>();
        try (var engine = TextEngine.open(request -> {
            String text = request.content();
            requests.add(text);
            double[] x = new double[request.stops().size()];
            for (int i = 1; i < x.length; i++) x[i] = i * 8;
            if (text.equals("AV")) {
                x[1] = 7.25;
                x[2] = 15;
            }
            return new MeasuredRun(DEFAULT, x);
        })) {
            var p = engine.prepare(Paragraph.builder(STYLE).text(1, "A").text(2, "V xy").build());
            requests.clear();
            var result = engine.layout(p, Constraints.width(16));
            var parts = result.lines().get(0).fragments();
            assertEquals(15, result.lines().get(0).width());
            assertEquals(7.25, parts.get(1).bounds().x());
            assertEquals(7.75, parts.get(1).bounds().width());
            assertSame(parts.get(0).run(), parts.get(1).run());
            assertEquals(new Range(0, 2), parts.get(0).run().displayRange());
            assertEquals(1, requests.stream().filter("AV"::equals).count());
            assertFalse(requests.contains("A"));
            assertFalse(requests.contains("V"));
            assertEquals(result, engine.reflow(result, Constraints.width(16)));
        }
    }

    @Test
    void fractionalSpacingDoesNotAccumulateWhenEveryLetterHasItsOwnPaintSource() {
        var style = new ParagraphStyle(new RunStyle(SMALL.font(), -0.1, 10));
        var split = Paragraph.builder(style);
        for (int i = 0; i < 1000; i++) split.text(i, "a");
        var plain = Paragraph.builder(style).text(1, "a".repeat(1000));
        var rich = layout(split.object(1001, new InlineBox(2, 3)).build(), 950);
        var normal = layout(plain.object(1001, new InlineBox(2, 3)).build(), 950);
        assertEquals(normal.objectsFor(1001), rich.objectsFor(1001));
        assertEquals(900, rich.objectsFor(1001).get(0).originX());
        assertEquals(normal.measurement(), rich.measurement());
        assertEquals(1, rich.prepared().runs().size());
        var reversed = new RunStyle(SMALL.font(), -2, 10);
        var overlap = layout(Paragraph.builder(STYLE).text(1, "abc").text(2, 0, "d", reversed).build(), 10);
        var last = overlap.lines().get(0).fragments().get(1);
        assertEquals(3, last.originX());
        assertEquals(new Rect(2, 0, 1, 10), last.bounds());
    }

    @Test
    void nestedInlineEdgesAffectOnlyTheFirstAndLastLines() {
        var p = Paragraph.builder(STYLE).openSpan(1, null, new InlineEdges(1, 2))
                .openSpan(2, null, new InlineEdges(0.25, 0.5)).text(3, "aa bb cc").closeSpan().closeSpan().build();
        var result = layout(p, 5);
        assertEquals(new IntrinsicWidths(4.5, 11.75), result.prepared().intrinsics());
        assertEquals(List.of("aa", "bb", "cc"), result.lines().stream().map(result::text).toList());
        var outer = result.boxesFor(1);
        assertEquals(List.of(new Rect(0, 0, 3.25, 10), new Rect(0, 10, 2, 10), new Rect(0, 20, 4.5, 10)),
                outer.stream().map(SpanBox::bounds).toList());
        assertEquals(List.of(new Rect(1, 0, 2.25, 10), new Rect(0, 10, 2, 10), new Rect(0, 20, 2.5, 10)),
                result.boxesFor(2).stream().map(SpanBox::bounds).toList());
        assertEquals(List.of(true, false, false), outer.stream().map(SpanBox::first).toList());
        assertEquals(List.of(false, false, true), outer.stream().map(SpanBox::last).toList());
        assertEquals(1.25, result.lines().get(0).fragments().get(0).bounds().x());
    }

    @Test
    void decoratedEmptySpanAfterHardBreakIsCountedExactlyOnceOnItsOwnLine() {
        var p = Paragraph.builder(STYLE).text(1, "x").hardBreak(2)
                .openSpan(3, null, new InlineEdges(2, 4)).closeSpan().build();
        var result = layout(p, 12);
        assertEquals(new Measurement(6, 20, 2), result.measurement());
        assertEquals(1, result.lines().get(0).width());
        assertTrue(result.lines().get(0).boxes().isEmpty());
        assertEquals(1, result.boxesFor(3).size());
        assertEquals(new Rect(0, 10, 6, 10), result.boxesFor(3).get(0).bounds());
    }

    @Test
    void mixedAlignmentsAndNegativeLeadingUseTheFinalLineBox() {
        var raised = new RunStyle(SMALL.font(), 0, 6, VerticalAlign.raise(5));
        var result = layout(Paragraph.builder(STYLE).text(1, 0, "a", raised)
                .object(2, new InlineBox(2, 4, 4, VerticalAlign.MIDDLE))
                .object(3, new InlineBox(2, 14, 5, VerticalAlign.TOP))
                .object(4, new InlineBox(2, 18, 4, VerticalAlign.BOTTOM))
                .object(5, new InlineBox(2, 4, 4, VerticalAlign.raise(-3))).build(), 30);
        var line = result.lines().get(0);
        assertEquals(18, line.height());
        assertEquals(15, line.baseline());
        assertEquals(10, line.fragments().get(0).baseline());
        assertEquals(11, result.objectsFor(2).get(0).bounds().y());
        assertEquals(0, result.objectsFor(3).get(0).bounds().y());
        assertEquals(18, result.objectsFor(4).get(0).bounds().bottom());
        assertEquals(18, result.objectsFor(5).get(0).baseline());
    }

    @Test
    void logicalIndentAndAlignmentApplyOnlyToTheFirstVisualLine() {
        for (Direction direction : Direction.values()) {
            for (TextAlign align : TextAlign.values()) {
                var style = new ParagraphStyle(SMALL, Locale.ROOT, direction).withAlignment(align, 2.5);
                var p = Paragraph.builder(style).text(1, "abc def").hardBreak(2).text(3, "gh").build();
                var result = layout(p, 8);
                assertEquals(new IntrinsicWidths(5.5, 9.5), result.prepared().intrinsics());
                assertEquals(List.of("abc", "def", "gh"), result.lines().stream().map(result::text).toList());
                boolean rtl = direction == Direction.RTL;
                double factor = switch (align) {
                    case CENTER -> 0.5;
                    case START -> rtl ? 1 : 0;
                    case END -> rtl ? 0 : 1;
                    case RIGHT -> 1;
                    case LEFT -> 0;
                };
                assertEquals((rtl ? 0 : 2.5) + factor * 2.5, result.lines().get(0).x());
                assertEquals(factor * 5, result.lines().get(1).x());
                assertEquals(factor * 6, result.lines().get(2).x());
            }
        }
    }

    @Test
    void tabPositionsIncludeEdgedContentAndHangingSpacesDoNotShiftAlignment() {
        var style = new ParagraphStyle(SMALL, new WrapStyle(WrapStyle.WhiteSpace.PRE_WRAP))
                .withAlignment(TextAlign.RIGHT, 0);
        var p = Paragraph.builder(style).text(1, "a").openSpan(2, null, new InlineEdges(1, 2))
                .text(3, "\tb").closeSpan().build();
        var result = layout(p, 12);
        assertEquals(new Measurement(11, 10, 1), result.measurement());
        assertEquals(new Rect(3, 0, 6, 10), result.lines().get(0).fragments().get(1).bounds());
        assertEquals(new Rect(2, 0, 10, 10), result.boxesFor(2).get(0).bounds());
        var hanging = layout(Paragraph.builder(style).text(1, "ab   cd").build(), 3);
        assertEquals(1, hanging.lines().get(0).x());
        assertEquals(5, hanging.lines().get(0).width());
    }
}
