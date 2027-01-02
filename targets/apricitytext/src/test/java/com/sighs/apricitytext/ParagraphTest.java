package com.sighs.apricitytext;

import com.sighs.apricitytext.api.Boundaries;
import com.sighs.apricitytext.api.Direction;
import com.sighs.apricitytext.api.FontKey;
import com.sighs.apricitytext.api.FontMetrics;
import com.sighs.apricitytext.api.InlineBox;
import com.sighs.apricitytext.api.MeasuredRun;
import com.sighs.apricitytext.api.Offsets;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.ParagraphStyle;
import com.sighs.apricitytext.api.Range;
import com.sighs.apricitytext.api.RunStyle;
import com.sighs.apricitytext.api.SourceSlice;
import com.sighs.apricitytext.api.TextEngine;
import com.sighs.apricitytext.spi.BoundaryAnalyzer;
import com.sighs.apricitytext.spi.FontMeasurer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class ParagraphTest {
    private static final RunStyle NORMAL = new RunStyle(new FontKey("test", 10));
    private static final ParagraphStyle STYLE = new ParagraphStyle(NORMAL);
    private static final FontMeasurer MONO = request -> new MeasuredRun(new FontMetrics(8, 2, 10),
            Arrays.stream(request.stops().toArray()).asDoubleStream().toArray(), true, List.of());

    @Test
    void repeatedWordsKeepSourceRangesAndNestedOwners() {
        var builder = Paragraph.builder(STYLE).openSpan(1).text(10, "go ")
                .openSpan(2).text(11, 3, "  g", NORMAL).text(12, "o go").closeSpan().closeSpan();
        var p = builder.build();
        builder.text(13, "!");
        assertEquals("go   go go", p.text());
        assertEquals(List.of(new Paragraph.Span(1, new Range(0, 10)), new Paragraph.Span(2, new Range(3, 10))), p.spans());
        var second = p.sourcesIn(new Range(5, 7));
        assertEquals(List.of(11L, 12L), second.stream().map(SourceSlice::sourceId).toList());
        assertEquals(new Range(5, 6), second.get(0).localRange());
        assertEquals(new Range(0, 1), second.get(1).localRange());
        assertThrows(UnsupportedOperationException.class, () -> p.sources().clear());
        assertThrows(IllegalStateException.class, builder::closeSpan);
        assertThrows(IllegalStateException.class, () -> builder.openSpan(7).build());
        assertThrows(IllegalArgumentException.class, () -> builder.text(8, -1, "x", NORMAL));
    }

    @Test
    void arbitrarySourceSplitsCannotChangeEmojiOrWordBoundaries() {
        String text = "a👩🏽‍💻b🇨🇳e\u0301";
        var original = BoundaryAnalyzer.unicode17().analyze(text);
        try (var engine = TextEngine.open(MONO)) {
            for (int split = 0; split <= text.length(); split++) {
                var p = Paragraph.builder(STYLE).text(1, text.substring(0, split)).text(2, text.substring(split)).build();
                var prepared = engine.prepare(p);
                assertEquals(original.graphemes(), prepared.boundaries().graphemes());
                assertEquals(original.words(), prepared.boundaries().words());
                assertEquals(1, prepared.runs().size());
            }
        }
    }

    @Test
    void firstStyleOwnsOneClusterAcrossSources() {
        var bold = new RunStyle(new FontKey("test", 10, 700, false));
        var p = Paragraph.builder(STYLE).text(1, "a👩").text(2, 0, "‍💻b", bold).build();
        try (var engine = TextEngine.open(MONO)) {
            var prepared = engine.prepare(p);
            var edits = prepared.boundaries().edits();
            assertArrayEquals(new int[]{0, 1, 6, 7}, edits.toArray());
            assertEquals(1, edits.previous(6));
            assertEquals(6, edits.next(1));
            assertEquals(-1, edits.previous(0));
            assertEquals(-1, edits.next(7));
            assertEquals(new Range(0, 6), prepared.runs().get(0).range());
            assertEquals(bold, prepared.runs().get(1).style());
            assertEquals(2, p.sourcesIn(new Range(1, 6)).size());
        }
    }

    @Test
    void explicitObjectDiffersFromLiteralPlaceholder() {
        var box = new InlineBox(12, 10, 8);
        var p = Paragraph.builder(STYLE).object(1, box).text(2, "\u0301\uFFFC\u0301").build();
        try (var engine = TextEngine.open(MONO)) {
            var prepared = engine.prepare(p);
            assertEquals(Offsets.of(0, 1, 2, 4), prepared.boundaries().edits());
            assertEquals(new Range(1, 4), prepared.runs().get(0).range());
            assertEquals(15, prepared.natural().width());
        }
    }

    @Test
    void malformedUtf16IsRepairedOnlyForDisplay() {
        List<String> seen = new ArrayList<>();
        var p = Paragraph.builder(STYLE).text(1, "\uD800!\uDC00").build();
        try (var engine = TextEngine.open(request -> {
            seen.add(request.text());
            return MONO.measure(request);
        })) {
            var prepared = engine.prepare(p);
            assertEquals("\uD800!\uDC00", p.text());
            assertEquals("\uFFFD!\uFFFD", seen.get(0));
            assertEquals(Offsets.of(0, 1, 2, 3), prepared.boundaries().edits());
        }
    }

    @Test
    void alternativeAnalyzerReceivesContextAndCanRestrictEditing() {
        var analyzer = new BoundaryAnalyzer() {
            @Override
            public String unicodeVersion() { return "custom"; }

            @Override
            public Boundaries analyze(String text, Locale language, Direction direction) {
                assertEquals(Locale.JAPANESE, language);
                assertEquals(Direction.RTL, direction);
                var all = Offsets.of(0, 1, 2);
                var pair = Offsets.of(0, 2);
                return new Boundaries(all, pair, Offsets.of(2), Offsets.of(), pair);
            }
        };
        try (var engine = TextEngine.open(MONO, analyzer)) {
            var style = new ParagraphStyle(NORMAL, Locale.JAPANESE, Direction.RTL);
            var prepared = engine.prepare(Paragraph.builder(style).text(1, "ab").build());
            assertEquals("custom", prepared.unicodeVersion());
            assertEquals(2, prepared.boundaries().edits().next(0));
            assertThrows(IllegalArgumentException.class, () -> engine.prepare(Paragraph.builder(style).text(1, "😀").build()));
        }
    }
}
