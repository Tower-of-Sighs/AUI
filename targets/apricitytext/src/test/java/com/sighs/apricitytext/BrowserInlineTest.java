package com.sighs.apricitytext;

import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.Direction;
import com.sighs.apricitytext.api.FontKey;
import com.sighs.apricitytext.api.FontMetrics;
import com.sighs.apricitytext.api.InlineBox;
import com.sighs.apricitytext.api.InlineEdges;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.MeasuredRun;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.ParagraphStyle;
import com.sighs.apricitytext.api.Rect;
import com.sighs.apricitytext.api.RunStyle;
import com.sighs.apricitytext.api.TextAlign;
import com.sighs.apricitytext.api.TextEngine;
import com.sighs.apricitytext.api.VerticalAlign;
import com.sighs.apricitytext.spi.FontMeasurer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Edge 155.0.4283.62, scale 1, en, Courier New, no kerning. Origin is the host's top left.
 * DOM Range for text, getClientRects for spans and inline blocks. b is a zero-size baseline mark.
 * The surrogate font uses the observed advances and font boxes, without browser pixel rounding.
 */
class BrowserInlineTest {
    private static final RunStyle NORMAL = new RunStyle(new FontKey("Courier New", 20), 0, 31);
    private static final RunStyle BIG = new RunStyle(new FontKey("Courier New", 32), 0, 45);
    private static final ParagraphStyle STYLE = new ParagraphStyle(NORMAL);
    private static final FontMeasurer FONT = request -> {
        boolean big = request.font().equals(BIG.font());
        double[] stops = new double[request.stops().size()];
        for (int i = 1; i < stops.length; i++) stops[i] = i * (big ? 19.2 : 12);
        FontMetrics metrics = big ? new FontMetrics(27, 10, 45) : new FontMetrics(17, 6, 31, 8.46875);
        return new MeasuredRun(metrics, stops, true, List.of());
    };

    private static LayoutResult layout(Paragraph paragraph, double width) {
        try (var engine = TextEngine.open(FONT)) {
            return engine.layout(engine.prepare(paragraph), Constraints.width(width));
        }
    }

    static void rect(Rect actual, double x, double y, double width, double height) {
        assertEquals(x, actual.x(), 0.25);
        assertEquals(y, actual.y(), 0.25);
        assertEquals(width, actual.width(), 0.25);
        assertEquals(height, actual.height(), 0.25);
    }

    @Test
    void baselineMarkerAndDifferentFontsWithAndWithoutAnImage() {
        // <b></b>a<span style="font-size:32px;line-height:45px">XX</span><i></i>z
        for (boolean image : List.of(true, false)) {
            var b = Paragraph.builder(STYLE).text(1, "a").openSpan(2).text(3, 0, "XX", BIG).closeSpan();
            if (image) b.object(4, new InlineBox(18, 34));
            var result = layout(b.text(5, "z").build(), 110);
            var line = result.lines().get(0);
            assertEquals(image ? 48 : 45, line.height(), 0.25);
            assertEquals(image ? 34 : 31, line.baseline(), 0.25);
            rect(result.boxesFor(2).get(0).bounds(), 12.015625, image ? 7 : 4, 38.40625, 37);
            rect(line.fragments().get(0).bounds(), 0, image ? 17 : 14, 12.015625, 23);
            if (image) rect(result.objectsFor(4).get(0).bounds(), 50.421875, 0, 18, 34);
            rect(line.fragments().get(image ? 3 : 2).bounds(), image ? 68.421875 : 50.421875,
                    image ? 17 : 14, 12.015625, 23);
        }
    }

    @Test
    void verticalAlignmentInAnIndentedCenteredLine() {
        // <b></b>a<i style="vertical-align:..."></i>z, width 110px, indent 12px, i is 18px by 34px.
        record Sample(VerticalAlign align, double height, double baseline) {}
        for (var sample : List.of(new Sample(VerticalAlign.BASELINE, 44, 34),
                new Sample(VerticalAlign.MIDDLE, 34, 21.234375), new Sample(VerticalAlign.TOP, 34, 21),
                new Sample(VerticalAlign.BOTTOM, 34, 24), new Sample(VerticalAlign.raise(4), 48, 38),
                new Sample(VerticalAlign.raise(-4), 40, 30))) {
            var p = Paragraph.builder(STYLE.withAlignment(TextAlign.CENTER, 12)).text(1, "a")
                    .object(2, new InlineBox(18, 34, 34, sample.align())).text(3, "z").build();
            var result = layout(p, 110);
            var line = result.lines().get(0);
            assertEquals(sample.height(), line.height(), 0.25);
            assertEquals(sample.baseline(), line.baseline(), 0.25);
            rect(result.objectsFor(2).get(0).bounds(), 52, 0, 18, 34);
            rect(line.fragments().get(0).bounds(), 39.984375, sample.baseline() - 17, 12.015625, 23);
            rect(line.fragments().get(2).bounds(), 70, sample.baseline() - 17, 12.015625, 23);
        }
    }

    @Test
    void nestedBoxesAcrossHardBreaksAndSoftWraps() {
        // aa <span style="padding:3px 4px;border:2px solid"><em>abc<br>abcdefgh<br>j</em></span>z
        var p = Paragraph.builder(STYLE).text(1, "aa ").openSpan(2, null, new InlineEdges(6, 6, 5, 5))
                .openSpan(3).text(4, "abc").hardBreak(5).text(6, "abcdefgh").hardBreak(7).text(8, "j")
                .closeSpan().closeSpan().text(9, "z").build();
        var result = layout(p, 200);
        assertEquals(93, result.measurement().height());
        var outer = result.boxesFor(2);
        rect(outer.get(0).bounds(), 36.015625, -1, 42.015625, 33);
        rect(outer.get(1).bounds(), 0, 30, 96.015625, 33);
        rect(outer.get(2).bounds(), 0, 61, 18.015625, 33);
        var inner = result.boxesFor(3);
        rect(inner.get(0).bounds(), 42.015625, 4, 36.015625, 23);
        rect(inner.get(1).bounds(), 0, 35, 96.015625, 23);
        rect(inner.get(2).bounds(), 0, 66, 12.015625, 23);
        rect(result.lines().get(2).fragments().get(1).bounds(), 18.015625, 66, 12.015625, 23);

        // aa <span style="background:blue;opacity:.5">abc de fgh</span>z
        var soft = layout(Paragraph.builder(STYLE).text(1, "aa ").openSpan(2).text(3, "abc de fgh")
                .closeSpan().text(4, "z").build(), 85);
        rect(soft.boxesFor(2).get(0).bounds(), 36.015625, 4, 36.015625, 23);
        rect(soft.boxesFor(2).get(1).bounds(), 0, 35, 72.015625, 23);
        rect(soft.lines().get(1).fragments().get(1).bounds(), 72.015625, 35, 12.015625, 23);
    }

    @Test
    void emptyAndTrimmedSpanEdgesStayOnTheirOwnLines() {
        // a<span style="padding:0 5px"> b </span>c
        var edges = new InlineEdges(5, 5);
        var p = Paragraph.builder(STYLE).text(1, "a").openSpan(2, null, edges).text(3, " b ")
                .closeSpan().text(4, "c").build();
        var wide = layout(p, 110);
        rect(wide.boxesFor(2).get(0).bounds(), 12.015625, 4, 46.015625, 23);
        rect(wide.lines().get(0).fragments().get(1).bounds(), 17.015625, 4, 36.015625, 23);
        var narrow = layout(p, 39);
        assertEquals(3, narrow.lines().size());
        rect(narrow.boxesFor(2).get(0).bounds(), 12.015625, 4, 5, 23);
        rect(narrow.boxesFor(2).get(1).bounds(), 0, 35, 17.015625, 23);
        var empty = layout(Paragraph.builder(STYLE).text(1, "a").openSpan(2, null, edges)
                .closeSpan().text(3, "c").build(), 110);
        rect(empty.boxesFor(2).get(0).bounds(), 12.015625, 4, 10, 23);
        rect(empty.lines().get(0).fragments().get(1).bounds(), 22.015625, 4, 12.015625, 23);
        var only = layout(Paragraph.builder(STYLE).openSpan(1, null, edges).closeSpan().build(), 40);
        rect(only.boxesFor(1).get(0).bounds(), 0, 4, 10, 23);
        assertEquals(10, only.measurement().width());
    }

    @Test
    void directionControlsIndentAndAnOverflowingWordStaysAtLogicalStart() {
        for (var align : List.of(TextAlign.START, TextAlign.END)) {
            var style = new ParagraphStyle(NORMAL, Locale.ROOT, Direction.RTL).withAlignment(align, 12);
            var result = layout(Paragraph.builder(style).text(1, "aaa").build(), 110);
            rect(result.lines().get(0).fragments().get(0).bounds(), align == TextAlign.START ? 61.984375 : 0,
                    4, 36.015625, 23);
        }
        for (var direction : Direction.values()) {
            for (var align : TextAlign.values()) {
                var style = new ParagraphStyle(NORMAL, Locale.ROOT, direction).withAlignment(align, 0);
                var result = layout(Paragraph.builder(style).text(1, "abc").build(), 20);
                rect(result.lines().get(0).fragments().get(0).bounds(), direction == Direction.RTL ? -16.015625 : 0,
                        4, 36.015625, 23);
            }
        }
    }
}
