package com.sighs.apricitytext;

import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.InlineBox;
import com.sighs.apricitytext.api.InlineEdges;
import com.sighs.apricitytext.api.LineArea;
import com.sighs.apricitytext.api.Measurement;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.ParagraphStyle;
import com.sighs.apricitytext.api.Rect;
import com.sighs.apricitytext.api.TextAlign;
import com.sighs.apricitytext.api.TextEngine;
import com.sighs.apricitytext.api.TextLine;
import com.sighs.apricitytext.api.TextLine.AreaDiagnostic;
import com.sighs.apricitytext.api.WrapStyle;
import com.sighs.apricitytext.spi.LineAreaProvider;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.sighs.apricitytext.BrowserWrappingTest.FONT;
import static com.sighs.apricitytext.BrowserWrappingTest.MONO;
import static org.junit.jupiter.api.Assertions.*;

class LineAreaTest {
    private static final ParagraphStyle STYLE = new ParagraphStyle(FONT);

    @Test
    void variedStripsPositionTextObjectsAndNestedBoxesTogether() {
        var p = Paragraph.builder(STYLE.withAlignment(TextAlign.CENTER, 1))
                .openSpan(3).text(1, "aa bbb ").object(2, new InlineBox(2, 12)).closeSpan().build();
        var regions = List.of(new LineArea(1.25, 5.25), new LineArea(6, 10), new LineArea(0, 12));
        var constraint = Constraints.areas((line, top, h) -> {
            assertEquals(line * 30, top);
            assertEquals(30, h);
            return regions.get(line);
        });
        try (var engine = TextEngine.open(MONO)) {
            var prepared = engine.prepare(p);
            var result = engine.layout(prepared, constraint);
            assertEquals(engine.measure(prepared, constraint), result.measurement());
            assertEquals(new Measurement(3, 90, 3), result.measurement());
            assertEquals(regions, result.lines().stream().map(TextLine::area).toList());
            assertEquals(List.of(2.75, 6.5, 5.0), result.lines().stream().map(TextLine::x).toList());
            assertEquals(new Rect(5, 68, 2, 12), result.objectsFor(2).get(0).bounds());
            assertEquals(5, result.boxesFor(3).get(2).bounds().x());
            assertEquals(1, engine.reflow(result, Constraints.width(10)).lines().size());
        }
    }

    @Test
    void tallObjectTriggersOneNarrowerRetryAndDoesNotOscillate() {
        var paragraph = Paragraph.builder(STYLE).text(1, "a b ").object(2, new InlineBox(3, 44)).text(3, "c").build();
        List<Double> probes = new ArrayList<>();
        var constraint = Constraints.areas((line, top, h) -> {
            probes.add(h);
            if (line > 0) return new LineArea(0, 10);
            return h <= 30 ? new LineArea(1, 10) : new LineArea(0, 4);
        });
        try (var engine = TextEngine.open(MONO)) {
            var prepared = engine.prepare(paragraph);
            var result = engine.layout(prepared, constraint);
            assertEquals(List.of(30.0, 54.0, 30.0, 54.0), probes);
            assertEquals(List.of("a b", "\uFFFCc"), result.lines().stream().map(result::text).toList());
            assertEquals(new LineArea(1, 4), result.lines().get(0).area());
            assertEquals(30, result.lines().get(0).height());
            assertEquals(new Rect(0, 30, 3, 44), result.objectsFor(2).get(0).bounds());
            assertEquals(84, result.measurement().height());
            assertEquals(engine.measure(prepared, constraint), result.measurement());
        }
    }

    @Test
    void clearanceIncludesTheGapAndDoesNotConsumeIndentOrLineNumber() {
        var p = Paragraph.builder(STYLE.withAlignment(TextAlign.LEFT, 1))
                .openSpan(7, null, new InlineEdges(1, 1)).text(1, "word").closeSpan().build();
        var constraint = Constraints.areas((line, y, h) -> {
            assertEquals(0, line);
            if (y == 0) return new LineArea(10, 10, 3.5);
            if (y == 3.5) return new LineArea(6, 12, 20.25);
            return new LineArea(2, 9);
        });
        try (var engine = TextEngine.open(MONO)) {
            var prepared = engine.prepare(p);
            var result = engine.layout(prepared, constraint);
            assertEquals(new Measurement(7, 50.25, 1), engine.measure(prepared, constraint));
            assertEquals(20.25, result.lines().get(0).top());
            assertEquals(40.25, result.lines().get(0).baseline());
            assertEquals(3, result.lines().get(0).x());
            assertEquals(4, result.lines().get(0).fragments().get(0).bounds().x());
            assertEquals(AreaDiagnostic.NONE, result.lines().get(0).diagnostic());
        }
    }

    @Test
    void recheckFullObjectHeightBeforeClearingAndUseActualHeightForTheNextLine() {
        var p = Paragraph.builder(STYLE).object(1, new InlineBox(5, 45)).hardBreak(2).text(3, "ok").build();
        var constraints = Constraints.areas((line, top, h) -> top < 12 && h > 30
                ? new LineArea(4, 8, 12) : new LineArea(0, 8));
        try (var engine = TextEngine.open(MONO)) {
            var result = engine.layout(engine.prepare(p), constraints);
            assertEquals(new Measurement(5, 97, 2), result.measurement());
            assertEquals(new Rect(0, 12, 5, 45), result.objectsFor(1).get(0).bounds());
            assertEquals(67, result.lines().get(1).top());
        }
    }

    @Test
    void emergencyBreaksUseTheCurrentStripUnlessEvenOneClusterCannotFit() {
        var wrap = new WrapStyle(WrapStyle.WhiteSpace.NORMAL, WrapStyle.WordBreak.NORMAL, WrapStyle.OverflowWrap.ANYWHERE);
        var paragraph = Paragraph.builder(new ParagraphStyle(FONT, wrap)).text(1, "👩‍💻abc").build();
        var c = Constraints.areas((line, top, h) -> top == 0 ? new LineArea(0, 1, 6)
                : new LineArea(0, 3, 12));
        try (var engine = TextEngine.open(MONO)) {
            var result = engine.layout(engine.prepare(paragraph), c);
            assertEquals(6, result.lines().get(0).top());
            assertEquals("👩‍💻", result.text(result.lines().get(0)));
            assertEquals(36, result.lines().get(1).top());
        }
    }

    @Test
    void unhelpfulAreaProvidersCannotCauseInfiniteLayout() {
        var counter = new AtomicInteger();
        try (var engine = TextEngine.open(MONO)) {
            var prepared = engine.prepare(Paragraph.builder(STYLE).text(1, "word").build());
            var zero = engine.layout(prepared, Constraints.areas((line, y, h) -> new LineArea(5, 5, y)));
            assertEquals(AreaDiagnostic.NON_ADVANCING_NEXT_Y, zero.lines().get(0).diagnostic());
            assertEquals(4, zero.lines().get(0).width());
            var runaway = engine.layout(prepared, Constraints.areas((line, y, h) -> {
                assertTrue(counter.incrementAndGet() <= 300);
                return new LineArea(0, 1, y + 1);
            }));
            assertEquals(AreaDiagnostic.RETRY_LIMIT, runaway.lines().get(0).diagnostic());
            assertEquals("word", runaway.text(runaway.lines().get(0)));
            assertEquals(AreaDiagnostic.NONE, engine.layout(prepared, Constraints.width(0)).lines().get(0).diagnostic());
        }
        assertThrows(IllegalArgumentException.class, () -> new LineArea(4, 3));
        assertThrows(IllegalArgumentException.class, () -> new LineArea(0, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new LineArea(0, 1, Double.NaN));
    }

    @Test
    void newAreaRevisionsReuseMeasurementAndOldGeometryIsFrozen() {
        var calls = new AtomicInteger();
        class Areas implements LineAreaProvider {
            int width = 3;
            boolean changing;

            @Override
            public LineArea area(int line, double top, double h) {
                if (changing) width++;
                return new LineArea(0, width);
            }

            @Override
            public long revision() { return width; }
        }
        var provider = new Areas();
        var constraint = Constraints.areas(provider);
        try (var engine = TextEngine.open(request -> {
            calls.incrementAndGet();
            return MONO.measure(request);
        })) {
            var prepared = engine.prepare(Paragraph.builder(STYLE).text(1, "aa bb").build());
            var narrow = engine.layout(prepared, constraint);
            provider.width = 7;
            var wide = engine.reflow(narrow, constraint);
            assertEquals(3, narrow.areaRevision());
            assertEquals(3, narrow.lines().get(0).area().width());
            assertEquals(2, narrow.lines().size());
            assertEquals(7, wide.areaRevision());
            assertEquals(1, wide.lines().size());
            assertEquals(1, calls.get());
            provider.changing = true;
            assertThrows(IllegalStateException.class, () -> engine.layout(prepared, constraint));
            assertThrows(IllegalStateException.class, () -> engine.measure(prepared, constraint));
        }
    }
}
