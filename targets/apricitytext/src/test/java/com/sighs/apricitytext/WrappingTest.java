package com.sighs.apricitytext;

import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.FontMetrics;
import com.sighs.apricitytext.api.InlineBox;
import com.sighs.apricitytext.api.IntrinsicWidths;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.MeasuredRun;
import com.sighs.apricitytext.api.Measurement;
import com.sighs.apricitytext.api.Offsets;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.ParagraphStyle;
import com.sighs.apricitytext.api.Range;
import com.sighs.apricitytext.api.RunStyle;
import com.sighs.apricitytext.api.SourceSlice;
import com.sighs.apricitytext.api.TextEngine;
import com.sighs.apricitytext.api.TextLine;
import com.sighs.apricitytext.api.WrapStyle;
import com.sighs.apricitytext.api.WrapStyle.OverflowWrap;
import com.sighs.apricitytext.api.WrapStyle.WhiteSpace;
import com.sighs.apricitytext.api.WrapStyle.WordBreak;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.sighs.apricitytext.BrowserWrappingTest.FONT;
import static com.sighs.apricitytext.BrowserWrappingTest.MONO;
import static com.sighs.apricitytext.api.WrapStyle.WhiteSpace.*;
import static org.junit.jupiter.api.Assertions.*;

class WrappingTest {
    private static final ParagraphStyle NORMAL_STYLE = new ParagraphStyle(FONT);

    private static ParagraphStyle style(WhiteSpace ws, WordBreak word, OverflowWrap overflow) {
        return new ParagraphStyle(FONT, new WrapStyle(ws, word, overflow));
    }

    private static LayoutResult layout(ParagraphStyle style, String text, double width) {
        try (var engine = TextEngine.open(MONO)) {
            var p = engine.prepare(Paragraph.builder(style).text(1, text).build());
            return engine.layout(p, Constraints.width(width));
        }
    }

    private static List<String> lines(LayoutResult result) {
        return result.lines().stream().map(result::text).toList();
    }

    @Test
    void collapsedSpaceMapsToAllOriginalNodesWithoutSearchingForRepeatedWords() {
        var p = Paragraph.builder(NORMAL_STYLE).text(1, "go ").text(2, 5, "\t g", FONT).text(3, "o go").build();
        try (var engine = TextEngine.open(MONO)) {
            var prepared = engine.prepare(p);
            assertEquals("go go go", prepared.displayText());
            assertEquals(new Range(2, 5), prepared.sourceRange(new Range(2, 3)));
            assertEquals(new Range(5, 7), prepared.sourceRange(new Range(3, 5)));
            assertEquals(2, prepared.displayOffset(4, false));
            assertEquals(3, prepared.displayOffset(4, true));
            assertEquals(3, prepared.displayOffset(5, false));
            assertThrows(IndexOutOfBoundsException.class, () -> prepared.displayOffset(11, true));
            var result = engine.layout(prepared, Constraints.width(2));
            assertEquals(List.of("go", "go", "go"), lines(result));
            assertEquals(List.of(0, 5, 8), result.lines().stream().map(TextLine::start).toList());
            assertEquals(List.of(2, 7, 10), result.lines().stream().map(TextLine::visibleEnd).toList());
            assertEquals(List.of(5, 8, 10), result.lines().stream().map(TextLine::nextStart).toList());
            var sources = p.sourcesIn(prepared.sourceRange(result.lines().get(1).displayRange()));
            assertEquals(List.of(2L, 3L), sources.stream().map(SourceSlice::sourceId).toList());
            assertEquals(new Range(7, 8), sources.get(0).localRange());
            assertThrows(UnsupportedOperationException.class, () -> result.lines().clear());
        }
    }

    @Test
    void crossNodeCrLfStaysAtomicInAllModesAndExplicitBreakAlwaysWins() {
        for (WhiteSpace ws : WhiteSpace.values()) {
            var style = new ParagraphStyle(FONT, new WrapStyle(ws)).withEmptyLines(true);
            var p = Paragraph.builder(style).text(1, "a\r").text(2, "\nb\rc\nd").hardBreak(3).build();
            try (var engine = TextEngine.open(MONO)) {
                var prepared = engine.prepare(p);
                assertEquals(new Range(1, 3), prepared.sourceRange(new Range(1, 2)));
                assertFalse(prepared.boundaries().edits().contains(2));
                var result = engine.layout(prepared, Constraints.width(50));
                if (ws.preservesBreaks()) {
                    assertEquals(List.of("a", "b", "c", "d", ""), lines(result));
                    assertEquals(List.of(3, 5, 7, 9, 9), result.lines().stream().map(TextLine::nextStart).toList());
                } else {
                    assertEquals(List.of("a b c d", ""), lines(result));
                }
                var terminal = result.lines().get(result.lines().size() - 1);
                assertFalse(terminal.hardBreak());
                assertEquals(9, terminal.start());
                assertTrue(result.lines().get(0).hardBreak());
            }
        }
    }

    @Test
    void mixedWhiteSpaceDoesNotSplitCrLfOrAnExplicitObject() {
        var p = Paragraph.builder(NORMAL_STYLE).text(1, "  a\r")
                .openSpan(2, new WrapStyle(PRE)).text(3, "\nb").closeSpan()
                .object(4, new InlineBox(5, 8, 4)).hardBreak(5).text(6, "  c  ").build();
        try (var engine = TextEngine.open(MONO)) {
            var prepared = engine.prepare(p);
            assertEquals(" a b\uFFFC\u2028 c ", prepared.displayText());
            assertEquals(new Range(3, 5), prepared.sourceRange(new Range(2, 3)));
            var result = engine.layout(prepared, Constraints.width(8));
            assertEquals(List.of("a b\uFFFC", "c"), lines(result));
            assertLine(result.lines().get(0), 0, 2, 7, 8, new Range(1, 5), true, 8, 0);
            assertLine(result.lines().get(1), 8, 10, 11, 13, new Range(7, 8), false, 1, 30);
            assertEquals(new Range(6, 7), prepared.sourceRange(new Range(4, 5)));
        }
    }

    private static void assertLine(TextLine line, int start, int visibleStart, int visibleEnd, int next,
                                   Range display, boolean hard, double width, double top) {
        assertEquals(start, line.start());
        assertEquals(visibleStart, line.visibleStart());
        assertEquals(visibleEnd, line.visibleEnd());
        assertEquals(next, line.nextStart());
        assertEquals(display, line.displayRange());
        assertEquals(hard, line.hardBreak());
        assertEquals(width, line.width());
        assertEquals(width, line.fitWidth());
        assertEquals(30, line.height());
        assertEquals(top, line.top());
        assertEquals(top + 20, line.baseline());
    }

    @Test
    void regularBreaksPrecedeEmergencyCutsAndOnlyAnywhereLowersMinimum() {
        for (OverflowWrap overflow : OverflowWrap.values()) {
            var style = style(NORMAL, WordBreak.NORMAL, overflow);
            var result = layout(style, "aa 12345678", 5);
            assertEquals(overflow == OverflowWrap.NORMAL ? List.of("aa", "12345678") : List.of("aa", "12345", "678"),
                    lines(result));
            assertEquals(overflow == OverflowWrap.ANYWHERE ? 1 : 8, result.prepared().minimum().width());
            assertEquals(11, result.prepared().natural().width());
        }
        for (WhiteSpace ws : List.of(PRE, NOWRAP)) {
            for (WordBreak word : WordBreak.values()) {
                for (OverflowWrap overflow : OverflowWrap.values()) {
                    var result = layout(style(ws, word, overflow), "a b中文-x", 0);
                    assertEquals(List.of("a b中文-x"), lines(result));
                    assertEquals(new IntrinsicWidths(7, 7), result.prepared().intrinsics());
                }
            }
        }
    }

    @Test
    void hyphenPreferenceIsIndependentOfOtherBreaks() {
        for (String mark : List.of("-", "\u2010")) {
            String text = "ab" + mark + "cd";
            assertEquals(List.of("ab" + mark, "cd"), lines(layout(NORMAL_STYLE, text, 3)));
            var off = NORMAL_STYLE.withHyphenBreak(false);
            assertEquals(List.of(text), lines(layout(off, text, 3)));
            assertEquals(List.of("a", text, "b"), lines(layout(off, "a " + text + " b", 3)));
            assertEquals(List.of("ab" + mark, "中"), lines(layout(off, "ab" + mark + "中", 3)));
            var all = style(NORMAL, WordBreak.BREAK_ALL, OverflowWrap.NORMAL).withHyphenBreak(false);
            var emergency = style(NORMAL, WordBreak.NORMAL, OverflowWrap.BREAK_WORD).withHyphenBreak(false);
            assertEquals(List.of("ab" + mark, "cd"), lines(layout(all, text, 3)));
            assertEquals(List.of("ab" + mark, "cd"), lines(layout(emergency, text, 3)));
            assertEquals(5, layout(emergency, text, 3).prepared().minimum().width());
        }
        assertEquals(List.of("-123"), lines(layout(NORMAL_STYLE, "-123", 2)));
        assertEquals(List.of("12-", "34-", "56"), lines(layout(NORMAL_STYLE, "12-34-56", 3)));
    }

    @Test
    void preservedTabsAreLineRelativeAndHangingSpacesKeepTheirExtent() {
        var wrap = new ParagraphStyle(FONT, new WrapStyle(PRE_WRAP));
        var result = layout(wrap, "ab   cd", 3);
        assertEquals(5, result.lines().get(0).width());
        assertEquals(2, result.lines().get(0).fitWidth());
        assertEquals(5, result.lines().get(0).visibleEnd());
        assertEquals(List.of(8.0, 8.0, 2.0), layout(wrap, "ab\tcd\tef", 3).lines().stream().map(TextLine::width).toList());
        assertEquals(17, layout(wrap, "12345678\tx", 20).measurement().width());
        assertEquals(17, layout(wrap, "a\t\tb", 20).measurement().width());
        var spaced = new ParagraphStyle(new RunStyle(FONT.font(), 0.25, 30), new WrapStyle(PRE));
        assertEquals(11.25, layout(spaced, "a\tb", 1).measurement().width());
    }

    @Test
    void controlsDoNotAcquireAdvanceFromTheTestFont() {
        assertEquals(List.of("ab\u200B", "cd"), lines(layout(NORMAL_STYLE, "ab\u200Bcd", 2)));
        assertEquals(new IntrinsicWidths(2, 4), layout(NORMAL_STYLE, "ab\u200B\ncd", 2).prepared().intrinsics());
        assertEquals(new IntrinsicWidths(2, 4), layout(NORMAL_STYLE, "ab\n\u200Bcd", 2).prepared().intrinsics());
        var all = style(NORMAL, WordBreak.BREAK_ALL, OverflowWrap.NORMAL);
        for (String control : List.of("\u2060", "\uFEFF")) {
            assertEquals(new Measurement(2, 30, 1), layout(all, "a" + control + "b", 1).measurement());
        }
        assertEquals(new Measurement(3, 30, 1), layout(all, "a\u00A0b", 1).measurement());
    }

    @Test
    void collapsingAfterZeroWidthSpaceDoesNotLeaveACombiningCharacterWithoutItsBase() {
        var style = style(NORMAL, WordBreak.NORMAL, OverflowWrap.ANYWHERE);
        for (String suffix : List.of("\u0301", "\u200D")) {
            var result = layout(style, "a\u200B\n " + suffix + "b", 0);
            var boundaries = result.prepared().boundaries().graphemes();
            assertFalse(boundaries.contains(4));
            for (var line : result.lines()) {
                assertTrue(boundaries.contains(line.nextStart()));
                assertTrue(boundaries.contains(line.visibleEnd()));
            }
        }
    }

    @Test
    void graphemesSurviveEverySourceSplitAndZeroWidthEmergencyWrapping() {
        var style = style(NORMAL, WordBreak.NORMAL, OverflowWrap.ANYWHERE);
        var clusters = List.of("a", "👩‍💻", "👋🏿", "e\u0301", "🇨🇳", "b");
        String text = String.join("", clusters);
        try (var engine = TextEngine.open(MONO)) {
            for (int split = 0; split <= text.length(); split++) {
                var p = Paragraph.builder(style).text(1, text.substring(0, split))
                        .text(2, text.substring(split)).build();
                var result = engine.layout(engine.prepare(p), Constraints.width(0));
                assertEquals(clusters, lines(result));
                assertEquals(Offsets.of(0, 1, 6, 10, 12, 16, 17), result.prepared().boundaries().edits());
                assertEquals(2, result.measurement().width());
                for (TextLine line : result.lines()) {
                    assertTrue(result.prepared().boundaries().graphemes().contains(line.nextStart()));
                }
            }
        }
    }

    @Test
    void nestedScopesUseTheNearestCommonPolicyAtAnEdge() {
        var p = Paragraph.builder(NORMAL_STYLE).openSpan(1, new WrapStyle(NOWRAP))
                .text(2, "你").openSpan(3).text(4, "好").closeSpan()
                .openSpan(5, WrapStyle.NORMAL).text(6, "世界").closeSpan().text(7, "啊")
                .closeSpan().text(8, "中").build();
        try (var engine = TextEngine.open(MONO)) {
            var result = engine.layout(engine.prepare(p), Constraints.width(1));
            assertEquals(List.of("你好世", "界啊", "中"), lines(result));
            assertEquals(1, result.prepared().runs().size());
        }
    }

    @Test
    void reflowKeepsSourcesAndDoesNotRecomputeStableAdvances() {
        var style = style(NORMAL, WordBreak.NORMAL, OverflowWrap.BREAK_WORD);
        var p = Paragraph.builder(style).text(1, "a".repeat(10000)).build();
        var calls = new AtomicInteger();
        try (var engine = TextEngine.open(request -> {
            calls.incrementAndGet();
            return MONO.measure(request);
        })) {
            var result = engine.layout(engine.prepare(p), Constraints.width(100));
            var narrow = engine.reflow(result, Constraints.width(0));
            assertSame(result.prepared(), narrow.prepared());
            assertEquals(100, result.lines().size());
            assertEquals(10000, narrow.lines().size());
            assertEquals(1, calls.get());
            assertEquals(result, engine.reflow(narrow, Constraints.width(100)));
        }
    }

    @Test
    void fractionalAdvancesDoNotWrapEarlyAtAnExactFit() {
        var style = style(NORMAL, WordBreak.NORMAL, OverflowWrap.ANYWHERE);
        try (var engine = TextEngine.open(request -> {
            double[] x = new double[request.stops().size()];
            for (int i = 1; i < x.length; i++) x[i] = i * 0.1;
            return new MeasuredRun(new FontMetrics(8, 2, 10), x, true, List.of());
        })) {
            var p = engine.prepare(Paragraph.builder(style).text(1, "abcdefghijkl").build());
            assertEquals(List.of("abc", "def", "ghi", "jkl"), lines(engine.layout(p, Constraints.width(0.3))));
            assertEquals(6, engine.measure(p, Constraints.width(0.2999)).lineCount());
            assertEquals(12, engine.measure(p, Constraints.width(0)).lineCount());
        }
    }

    @Test
    void exactCutWidthsWinOverWholeRunPrefixes() {
        var style = style(NORMAL, WordBreak.NORMAL, OverflowWrap.BREAK_WORD);
        try (var engine = TextEngine.open(request -> {
            int length = request.content().length();
            double[] x = new double[length + 1];
            for (int i = 1; i <= length; i++) x[i] = i * (length == 2 ? 1.25 : 1);
            return new MeasuredRun(new FontMetrics(8, 2, 10), x);
        })) {
            var p = engine.prepare(Paragraph.builder(style).text(1, "abcd").build());
            var result = engine.layout(p, Constraints.width(2));
            assertEquals(List.of("a", "b", "c", "d"), lines(result));
            assertEquals(new Measurement(1, 40, 4), result.measurement());
        }
    }
}
