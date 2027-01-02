package com.sighs.apricitytext;

import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.FontKey;
import com.sighs.apricitytext.api.FontMetrics;
import com.sighs.apricitytext.api.IntrinsicWidths;
import com.sighs.apricitytext.api.MeasuredRun;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.ParagraphStyle;
import com.sighs.apricitytext.api.RunStyle;
import com.sighs.apricitytext.api.TextEngine;
import com.sighs.apricitytext.api.WrapStyle;
import com.sighs.apricitytext.api.WrapStyle.OverflowWrap;
import com.sighs.apricitytext.api.WrapStyle.WhiteSpace;
import com.sighs.apricitytext.api.WrapStyle.WordBreak;
import com.sighs.apricitytext.spi.FontMeasurer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.regex.Pattern;

import static com.sighs.apricitytext.api.WrapStyle.WhiteSpace.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Edge 155.0.4283.62, scale 1, en, 20px/30px Courier New with SimSun fallback, kerning off.
 * Width is columns times the DOM width of "a" (or "你" for CJK), plus 0.07px for rounding.
 * Group positive-width Range rectangles by line. Convert min/max-content widths to glyph units.
 * The emoji advance is 2.28 Latin cells in Edge, rounded to two in this test font.
 * Derived from the browser cases in ApricityLayoutLib ea0939a1, without a DOM dependency.
 */
class BrowserWrappingTest {
    static final RunStyle FONT = new RunStyle(new FontKey("test", 20));
    static final FontMeasurer MONO = request -> {
        double[] x = new double[request.stops().size()];
        int[] stops = request.stops().toArray();
        for (int i = 1; i < x.length; i++) {
            int start = request.range().start() + stops[i - 1];
            x[i] = x[i - 1] + (request.text().startsWith("👩‍💻", start) ? 2 : 1);
        }
        return new MeasuredRun(new FontMetrics(15, 5, 30), x, true, List.of());
    };

    @Test
    void longWordsAndIntrinsicWidths() {
        check("abcdefghij", 4, NORMAL, "", 10, 10, "abcdefghij");
        check("abcdefghij", 4, NORMAL, "overflow-wrap:break-word", 10, 10, "abcd", "efgh", "ij");
        check("abcdefghij", 4, NORMAL, "word-wrap:break-word", 10, 10, "abcd", "efgh", "ij");
        check("abcdefghij", 4, NORMAL, "overflow-wrap:anywhere", 1, 10, "abcd", "efgh", "ij");
        check("abcdefghij", 4, NORMAL, "word-break:break-all", 1, 10, "abcd", "efgh", "ij");
        check("abcdefghij", 4, NORMAL, "word-break:break-word", 1, 10, "abcd", "efgh", "ij");
        check("abcdefghij", 4, NOWRAP, "overflow-wrap:anywhere", 10, 10, "abcdefghij");
        check("abcdefghij", 4, PRE, "word-break:break-all;overflow-wrap:break-word", 10, 10, "abcdefghij");
    }

    @Test
    void whitespaceAndTabs() {
        check("  a   b  \nc", 3, NORMAL, "", 1, 5, "a b", "c");
        check("  a   b  \nc", 3, PRE, "", 9, 9, "  a   b  ", "c");
        check("  a   b  \nc", 3, PRE_LINE, "", 1, 3, "a b", "c");
        check("  a   b  \nc", 3, PRE_WRAP, "", 1, 9, "  a   ", "b  ", "c");
        check("  a   b  \nc", 3, BREAK_SPACES, "", 2, 9, "  ", "a  ", " b ", " ", "c");
        check("  a   b  \nc", 3, NOWRAP, "", 5, 5, "a b c");
        check("a\tb", 3, NORMAL, "", 1, 3, "a b");
        check("a\tb", 3, PRE, "", 9, 9, "a\tb");
        check("a\tb", 3, PRE_LINE, "", 1, 3, "a b");
        check("a\tb", 3, PRE_WRAP, "", 1, 9, "a\t", "b");
        check("a\tb", 3, BREAK_SPACES, "", 8, 9, "a\t", "b");
        check("a\tb", 3, NOWRAP, "", 3, 3, "a b");
        check("ab  ", 3, PRE_WRAP, "", 2, 4, "ab  ");
        check("ab   cd", 3, PRE_WRAP, "", 2, 7, "ab   ", "cd");
        check("ab cd", 2, PRE_WRAP, "overflow-wrap:anywhere", 1, 5, "ab ", "cd");
        check("ab  ", 3, BREAK_SPACES, "", 3, 4, "ab ", " ");
        check("ab   cd", 3, BREAK_SPACES, "", 3, 7, "ab ", "  ", "cd");
        check("ab cd", 2, BREAK_SPACES, "overflow-wrap:anywhere", 1, 5, "ab", " ", "cd");
    }

    @Test
    void cjkPunctuationAndKeepAll() {
        check("你好，世界", 2, NORMAL, "", 2, 5, "你", "好，", "世界");
        check("你好，世界", 2, NORMAL, "word-break:keep-all", 3, 5, "你好，", "世界");
        check("你好（世界", 2, NORMAL, "", 2, 5, "你好", "（世", "界");
        check("你好（世界", 2, NORMAL, "word-break:keep-all", 3, 5, "你好", "（世界");
        check("你好世界", 2, NORMAL, "", 1, 4, "你好", "世界");
        check("你好世界", 2, NORMAL, "word-break:keep-all", 4, 4, "你好世界");
    }

    @Test
    void ordinaryAndEmergencyBreaks() {
        check("a bcdef", 3, NORMAL, "word-break:break-all", 1, 7, "a b", "cde", "f");
        check("a bcdef", 3, NORMAL, "overflow-wrap:break-word", 5, 7, "a", "bcd", "ef");
        check("ab-cd", 3, NORMAL, "", 3, 5, "ab-", "cd");
        check("1-234", 2, NORMAL, "", 3, 5, "1-", "234");
        check("a--b", 2, NORMAL, "", 2, 4, "a-", "-b");
        check("ab-12", 2, NORMAL, "overflow-wrap:break-word", 3, 5, "ab", "-1", "2");
        check("ab!a", 2, NORMAL, "", 4, 4, "ab!a");
        check("a+b", 2, NORMAL, "word-break:break-all", 1, 3, "a+", "b");
        check("ab,cd", 2, NORMAL, "word-break:break-all", 2, 5, "a", "b,", "cd");
        check("a\u00A0b", 1, NORMAL, "", 3, 3, "a\u00A0b");
        check("\na\n\nb\n", 2, PRE_LINE, "", 1, 1, "", "a", "", "b");
        check("    ", 2, NORMAL, "", 0, 0);
        check("abc  d", 2, BREAK_SPACES, "", 4, 6, "abc ", " d");
        check("abc  d", 2, PRE_WRAP, "", 3, 6, "abc  ", "d");
        check("ab cd", 2, BREAK_SPACES, "word-break:break-all", 2, 5, "a", "b ", "cd");
        check("a👩‍💻b", 1, NORMAL, "overflow-wrap:anywhere", 2, 4, "a", "👩‍💻", "b");
    }

    @Test
    void nestedStylesAndColorBoundaries() {
        check("a <span style='white-space:nowrap'>b c</span>d", 2, NORMAL, "", 4, 6, "a", "b cd");
        check("a<span style='white-space:nowrap'> b c </span>d", 2, NORMAL, "", 7, 7, "a b c d");
        check("a<span style='white-space:pre'>   b  </span>d", 2, NORMAL, "", 8, 8, "a   b  d");
        check("a<span style='word-break:break-all'>bcde</span>f", 2, NORMAL, "", 2, 6, "ab", "cd", "ef");
        check("a<span style='white-space:normal'> b c </span>d", 1, NOWRAP, "", 1, 7, "a", "b", "c", "d");
        check("a<span style='white-space:pre-wrap'>  b</span>", 2, NORMAL, "", 1, 4, "a  ", "b");
        check("aa <span style='color:red'>1234</span>5678", 4, NORMAL, "", 8, 11, "aa", "12345678");
    }

    // Minimal translation of the inline fixtures only. Cascading and aliases belong to AUI.
    private static final Pattern SPAN = Pattern.compile("(.*)<span style='([^']+)'>(.*)</span>(.*)");

    private static void check(String html, int columns, WhiteSpace mode, String css,
                              int min, int max, String... lines) {
        var builder = Paragraph.builder(new ParagraphStyle(FONT, style(mode, css)));
        var span = SPAN.matcher(html);
        if (span.matches()) {
            builder.text(1, span.group(1)).openSpan(2, style(mode, span.group(2)))
                    .text(3, span.group(3)).closeSpan().text(4, span.group(4));
        } else {
            builder.text(1, html);
        }
        try (var engine = TextEngine.open(MONO)) {
            String label = mode + " " + css + " " + html;
            var prepared = engine.prepare(builder.build());
            var constraints = Constraints.width(columns);
            var result = engine.layout(prepared, constraints);
            assertEquals(List.of(lines), result.lines().stream().map(result::text).toList(), label);
            assertEquals(new IntrinsicWidths(min, max), prepared.intrinsics(), label);
            assertEquals(lines.length * 30, result.measurement().height(), label);
            assertEquals(engine.measure(prepared, constraints), result.measurement(), label);
        }
    }

    private static WrapStyle style(WhiteSpace mode, String css) {
        return switch (css) {
            case "", "color:red" -> new WrapStyle(mode);
            case "white-space:normal" -> WrapStyle.NORMAL;
            case "white-space:nowrap" -> new WrapStyle(NOWRAP);
            case "white-space:pre" -> new WrapStyle(PRE);
            case "white-space:pre-wrap" -> new WrapStyle(PRE_WRAP);
            case "word-break:keep-all" -> new WrapStyle(mode, WordBreak.KEEP_ALL, OverflowWrap.NORMAL);
            case "word-break:break-word" -> new WrapStyle(mode, WordBreak.BREAK_WORD, OverflowWrap.NORMAL);
            case "word-break:break-all" -> new WrapStyle(mode, WordBreak.BREAK_ALL, OverflowWrap.NORMAL);
            case "word-break:break-all;overflow-wrap:break-word" ->
                    new WrapStyle(mode, WordBreak.BREAK_ALL, OverflowWrap.BREAK_WORD);
            case "overflow-wrap:break-word", "word-wrap:break-word" ->
                    new WrapStyle(mode, WordBreak.NORMAL, OverflowWrap.BREAK_WORD);
            case "overflow-wrap:anywhere" -> new WrapStyle(mode, WordBreak.NORMAL, OverflowWrap.ANYWHERE);
            default -> throw new IllegalArgumentException(css);
        };
    }
}
