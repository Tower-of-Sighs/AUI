package com.sighs.apricitytext;

import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.FontKey;
import com.sighs.apricitytext.api.FontMetrics;
import com.sighs.apricitytext.api.InlineBox;
import com.sighs.apricitytext.api.IntrinsicWidths;
import com.sighs.apricitytext.api.MeasuredRun;
import com.sighs.apricitytext.api.Measurement;
import com.sighs.apricitytext.api.Offsets;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.ParagraphStyle;
import com.sighs.apricitytext.api.Range;
import com.sighs.apricitytext.api.RunStyle;
import com.sighs.apricitytext.api.TextEngine;
import com.sighs.apricitytext.api.WrapStyle;
import com.sighs.apricitytext.spi.FontMeasurer;
import com.sighs.apricitytext.spi.MeasureRequest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MeasurementTest {
    private static final FontKey FONT = new FontKey("demo", 10);
    private static final ParagraphStyle STYLE = new ParagraphStyle(new RunStyle(FONT));
    private static final FontMetrics METRICS = new FontMetrics(8, 2, 10);

    private static final class Monospace implements FontMeasurer {
        int calls;
        long revision;

        @Override
        public long revision() { return revision; }

        @Override
        public MeasuredRun measure(MeasureRequest request) {
            calls++;
            double[] positions = new double[request.stops().size()];
            for (int i = 1; i < positions.length; i++) positions[i] = i * (1 + revision);
            return new MeasuredRun(METRICS, positions, true, List.of());
        }
    }

    @Test
    void distinctIntrinsicAndFixedMeasurementsReuseHostAdvances() {
        Monospace fonts = new Monospace();
        try (var engine = TextEngine.open(fonts)) {
            var p = Paragraph.builder(STYLE).text(1, "aa ").text(2, "1234").text(3, "5678").build();
            var prepared = engine.prepare(p);
            assertEquals(new IntrinsicWidths(8, 11), prepared.intrinsics());
            assertEquals(new Measurement(11, 10, 1), engine.measure(prepared, Constraints.maxContent()));
            assertEquals(new Measurement(8, 20, 2), engine.measure(prepared, Constraints.minContent()));
            assertEquals(new Measurement(8, 20, 2), engine.measure(prepared, Constraints.width(10)));
            assertEquals(new Measurement(8, 20, 2), engine.measure(prepared, Constraints.width(0)));
            assertNotEquals(Constraints.minContent(), Constraints.width(0));
            assertEquals(1, fonts.calls);
        }
    }

    @Test
    void naturalWidthAndStopsComeFromTheWholeRun() {
        double[] positions = {0, 8, 15};
        var glyph = new MeasuredRun.Glyph(FONT, 13, new Range(0, 2), 0.25, 0);
        try (var engine = TextEngine.open(request -> {
            assertEquals("AV", request.content());
            assertEquals(Offsets.of(0, 1, 2), request.stops());
            return new MeasuredRun(METRICS, positions, false, List.of(glyph));
        })) {
            var p = Paragraph.builder(STYLE).text(1, "A").text(2, "V").build();
            var prepared = engine.prepare(p);
            positions[1] = 0;
            var run = prepared.runs().get(0).measurement();
            assertEquals(8, run.position(1));
            assertEquals(List.of(glyph), run.glyphs());
            assertEquals(new IntrinsicWidths(15, 15), prepared.intrinsics());
            assertEquals(15, engine.measure(prepared, Constraints.width(0)).width());
            var fragments = engine.layout(prepared, Constraints.width(0)).lines().get(0).fragments();
            assertTrue(fragments.get(0).owns(glyph));
            assertFalse(fragments.get(1).owns(glyph));
            assertEquals(8, fragments.get(1).originX());
            assertEquals(7, fragments.get(1).bounds().width());
        }
    }

    @Test
    void prefixAdapterRequestsOnlyCompleteCharacters() {
        List<String> prefixes = new ArrayList<>();
        var fonts = FontMeasurer.fromWidths(font -> METRICS, (font, prefix) -> {
            prefixes.add(prefix);
            return prefix.equals("AV") ? 15 : 8;
        });
        try (var engine = TextEngine.open(fonts)) {
            var p = Paragraph.builder(STYLE).text(1, "AV").hardBreak(2).text(3, "👩‍💻").build();
            var prepared = engine.prepare(p);
            assertEquals(List.of("A", "AV", "👩‍💻"), prefixes);
            assertEquals(15, prepared.natural().width());
        }
    }

    @Test
    void longParagraphCanBeResizedWithoutReshapingStableRuns() {
        Monospace fonts = new Monospace();
        try (var engine = TextEngine.open(fonts)) {
            var p = engine.prepare(Paragraph.builder(STYLE).text(1, "文".repeat(4000)).build());
            assertEquals(new IntrinsicWidths(1, 4000), p.intrinsics());
            assertEquals(4000, engine.measure(p, Constraints.width(0)).lineCount());
            assertEquals(40, engine.measure(p, Constraints.width(100)).lineCount());
            assertEquals(1, fonts.calls);
        }
    }

    @Test
    void aContextSensitiveCutIsMeasuredAtItsActualEdges() {
        try (var engine = TextEngine.open(request -> request.content().equals("中文")
                ? new MeasuredRun(METRICS, 0, 8, 15) : new MeasuredRun(METRICS, 0, 9))) {
            var p = engine.prepare(Paragraph.builder(STYLE).text(1, "中文").build());
            assertEquals(new IntrinsicWidths(9, 15), p.intrinsics());
            assertEquals(new Measurement(9, 20, 2), engine.measure(p, Constraints.width(9)));
        }
    }

    @Test
    void separatorsAndEmptyLinesConsumeNoWidth() {
        try (var engine = TextEngine.open(new Monospace())) {
            var editor = new ParagraphStyle(STYLE.defaultStyle(), new WrapStyle(WrapStyle.WhiteSpace.PRE_WRAP))
                    .withEmptyLines(true);
            var p = Paragraph.builder(editor).text(1, "ab\r").text(2, "\nc\r").hardBreak(3).build();
            var prepared = engine.prepare(p);
            assertEquals(Offsets.of(4, 6, 7), prepared.boundaries().mandatoryBreaks());
            assertFalse(prepared.boundaries().edits().contains(3));
            assertEquals(new Measurement(2, 40, 4), prepared.natural());
            assertEquals(new Measurement(0, 10, 1), engine.prepare(Paragraph.builder(editor).build()).natural());
            assertEquals(new Measurement(0, 0, 0), engine.prepare(Paragraph.builder(STYLE).build()).natural());
        }
    }

    @Test
    void objectAndGraphemeSpacingContributeOnce() {
        var style = new RunStyle(FONT, 0.25, 12);
        var p = Paragraph.builder(STYLE).text(1, 0, "e\u0301👩‍💻", style)
                .object(2, new InlineBox(10.5, 16, 10)).build();
        try (var engine = TextEngine.open(new Monospace())) {
            var prepared = engine.prepare(p);
            assertEquals(new Measurement(13, 16, 1), prepared.natural());
            assertEquals(3, prepared.runs().get(0).measurement().stopCount());
        }
    }

    @Test
    void sizingHonorsPunctuationAndZeroWidthStillConsumesAnUnbreakableWord() {
        try (var engine = TextEngine.open(new Monospace())) {
            var p = engine.prepare(Paragraph.builder(STYLE).text(1, "你好，世界").build());
            assertEquals(Offsets.of(1, 3, 4, 5), p.boundaries().lineBreaks());
            assertEquals(new Measurement(2, 30, 3), engine.measure(p, Constraints.width(2)));
            var word = engine.prepare(Paragraph.builder(STYLE).text(1, "abcdefghij").build());
            assertEquals(new Measurement(10, 10, 1), engine.measure(word, Constraints.width(0)));
        }
    }

    @Test
    void staleOrForeignSnapshotsCannotSupplyNewMeasurements() {
        Monospace fonts = new Monospace();
        var engine = TextEngine.open(fonts);
        var p = Paragraph.builder(STYLE).text(1, "abc").build();
        var snapshot = engine.prepare(p);
        try (var other = TextEngine.open(fonts)) {
            assertThrows(IllegalArgumentException.class, () -> other.measure(snapshot, Constraints.maxContent()));
        }
        fonts.revision++;
        assertEquals(6, engine.measure(snapshot, Constraints.maxContent()).width());
        engine.close();
        assertEquals(3, snapshot.natural().width());
        assertThrows(IllegalStateException.class, () -> engine.prepare(p));
        assertThrows(IllegalStateException.class, () -> engine.measure(snapshot, Constraints.width(20)));
    }

    @Test
    void invalidMeasurementsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> Constraints.width(-1));
        assertThrows(IllegalArgumentException.class, () -> Constraints.width(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new MeasuredRun(METRICS, 0, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new InlineBox(-1, 1, 1));
        try (var engine = TextEngine.open(request -> new MeasuredRun(METRICS, 0))) {
            assertThrows(IllegalArgumentException.class, () -> engine.prepare(Paragraph.builder(STYLE).text(1, "abc").build()));
        }
    }
}
