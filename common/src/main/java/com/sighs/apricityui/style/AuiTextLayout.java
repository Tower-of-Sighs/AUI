package com.sighs.apricityui.style;

import com.sighs.apricitytext.api.Boundaries;
import com.sighs.apricitytext.api.Offsets;
import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.Direction;
import com.sighs.apricitytext.api.DisplayOptions;
import com.sighs.apricitytext.api.FontKey;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.ParagraphStyle;
import com.sighs.apricitytext.api.PreparedParagraph;
import com.sighs.apricitytext.api.RunStyle;
import com.sighs.apricitytext.api.SourceSlice;
import com.sighs.apricitytext.api.TextAlign;
import com.sighs.apricitytext.api.TextEngine;
import com.sighs.apricitytext.api.VerticalAlign;
import com.sighs.apricitytext.api.WrapStyle;
import com.sighs.apricitytext.spi.BoundaryAnalyzer;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.parser.CssString;
import com.sighs.apricityui.resource.Font;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** Document-local AT snapshots. Keys contain geometry and source slots, never DOM nodes or paint. */
public final class AuiTextLayout implements AutoCloseable {
    private record Key(ParagraphStyle style, String text, List<SourceSlice> sources, List<Paragraph.Span> spans) {}
    private static final class Entry {
        PreparedParagraph prepared;
        Constraints constraints;
        LayoutResult result;
        Constraints previousConstraints;
        LayoutResult previous;
    }

    private final TextEngine engine;
    private final LinkedHashMap<Key, Entry> cache = new LinkedHashMap<>(16, 0.75f, true);
    private int retained;
    private long revision = Long.MIN_VALUE;

    public AuiTextLayout() { this(BoundaryAnalyzer.unicode17()); }

    public AuiTextLayout(BoundaryAnalyzer analyzer) { engine = TextEngine.open(new AuiFontMeasurer(), analyzer); }

    public static AuiTextLayout of(Text text) {
        if (text.layouts == null) text.layouts = new AuiTextLayout();
        return text.layouts;
    }

    public static RunStyle run(Text text) {
        FontKey key = new FontKey(text.fontFamily == null ? "unset" : text.fontFamily,
                text.fontSize < 0 ? Text.DEFAULT_FONT_SIZE : Math.max(0.000001, text.fontSize),
                text.fontWeight < 1 ? 400 : Math.min(1000, text.fontWeight), text.oblique, text.strokeWidth);
        VerticalAlign align = switch (text.verticalAlign) {
            case "middle" -> VerticalAlign.MIDDLE;
            case "top", "text-top" -> VerticalAlign.TOP;
            case "bottom", "text-bottom" -> VerticalAlign.BOTTOM;
            default -> VerticalAlign.BASELINE;
        };
        return new RunStyle(key, text.letterSpacing, Math.max(0, text.lineHeight), align);
    }

    public static WrapStyle.WhiteSpace whitespace(String value) {
        return switch (CssString.normalizeWhiteSpace(value)) {
            case "nowrap" -> WrapStyle.WhiteSpace.NOWRAP;
            case "pre" -> WrapStyle.WhiteSpace.PRE;
            case "pre-wrap" -> WrapStyle.WhiteSpace.PRE_WRAP;
            case "pre-line" -> WrapStyle.WhiteSpace.PRE_LINE;
            case "break-spaces" -> WrapStyle.WhiteSpace.BREAK_SPACES;
            default -> WrapStyle.WhiteSpace.NORMAL;
        };
    }

    public static WrapStyle wrap(Text text) {
        return new WrapStyle(whitespace(text.whiteSpace), switch (CssString.normalizeWordBreak(text.wordBreak)) {
            case "break-all" -> WrapStyle.WordBreak.BREAK_ALL;
            case "keep-all" -> WrapStyle.WordBreak.KEEP_ALL;
            case "break-word" -> WrapStyle.WordBreak.BREAK_WORD;
            default -> WrapStyle.WordBreak.NORMAL;
        }, switch (text.overflowWrap) {
            case "anywhere" -> WrapStyle.OverflowWrap.ANYWHERE;
            case "break-word" -> WrapStyle.OverflowWrap.BREAK_WORD;
            default -> WrapStyle.OverflowWrap.NORMAL;
        });
    }

    public static ParagraphStyle style(Text text, boolean emptyLines) {
        var align = switch (text.textAlign) {
            case "center" -> TextAlign.CENTER;
            case "right" -> TextAlign.RIGHT;
            case "left" -> TextAlign.LEFT;
            case "end" -> TextAlign.END;
            default -> TextAlign.START;
        };
        var run = run(text);
        var base = run.align() == VerticalAlign.BASELINE ? run : new RunStyle(run.font(), run.letterSpacing(), run.lineHeight());
        return new ParagraphStyle(base,
                Locale.ROOT, text.isRtl() ? Direction.RTL : Direction.LTR, wrap(text), text.hyphenBreak,
                emptyLines, align, text.textIndent);
    }

    public static DisplayOptions display(Element element) {
        int cap = Text.resolveLineClamp(element);
        Style style = element.getComputedStyle();
        var overflow = style.overflowX();
        if (overflow == Interaction.Overflow.HIDDEN || overflow == Interaction.Overflow.CLIP) {
            return "ellipsis".equalsIgnoreCase(style.textOverflow) ? DisplayOptions.ellipsis(cap) : DisplayOptions.clip(cap);
        }
        return cap == 0 ? DisplayOptions.ALL : new DisplayOptions(cap, DisplayOptions.Overflow.VISIBLE);
    }

    public static Constraints constraint(double width) {
        if (Size.isMinContentMeasurementContext()) return Constraints.minContent();
        return width > 0 && Double.isFinite(width) ? Constraints.width(width) : Constraints.maxContent();
    }

    public static Paragraph paragraph(Text text, String content) {
        return Paragraph.plain(style(text, true), content == null ? "" : content);
    }

    public static LayoutResult layout(Text text, String content, Constraints constraints, DisplayOptions options) {
        return of(text).layout(paragraph(text, content), constraints, options);
    }

    public LayoutResult layout(Paragraph paragraph, Constraints constraints, DisplayOptions options) {
        long current = Font.getMetricsRevision();
        if (revision != current) {
            clear();
            revision = current;
        }
        var key = new Key(paragraph.style(), paragraph.text(), paragraph.sources(), paragraph.spans());
        var entry = cache.get(key);
        if (entry == null) {
            entry = new Entry();
            entry.prepared = engine.prepare(paragraph);
            int length = paragraph.text().length();
            if (length <= 16384) {
                while (cache.size() >= 256 || retained + length > 65536) {
                    Key oldest = cache.keySet().iterator().next();
                    cache.remove(oldest);
                    retained -= oldest.text().length();
                }
                cache.put(key, entry);
                retained += length;
            }
        }
        // Area callbacks capture a live flow pass. Never retain them in the document cache.
        if (constraints instanceof Constraints.Areas) return engine.layout(entry.prepared, constraints, options);
        if (entry.result == null || !constraints.equals(entry.constraints) || !options.equals(entry.result.options())) {
            // Intrinsic and final widths are often queried alternately within one frame.
            var next = constraints.equals(entry.previousConstraints) && options.equals(entry.previous.options())
                    ? entry.previous : engine.layout(entry.prepared, constraints, options);
            entry.previous = entry.result;
            entry.previousConstraints = entry.constraints;
            entry.result = next;
            entry.constraints = constraints;
        }
        return entry.result;
    }

    public static List<String> renderedLines(LayoutResult result) {
        List<String> lines = new ArrayList<>(result.visibleLines().size());
        for (var line : result.visibleLines()) lines.add(result.text(line));
        for (var cut : result.truncations()) {
            if (cut.marker() != null) lines.set(cut.lineIndex(), lines.get(cut.lineIndex()) + cut.marker().text());
        }
        return List.copyOf(lines);
    }

    /** The mask has the same UTF-16 length as the value but may only stop at original edit boundaries. */
    public static LayoutResult masked(ParagraphStyle style, int length, Offsets stops, double width) {
        BoundaryAnalyzer mask = new BoundaryAnalyzer() {
            @Override
            public String unicodeVersion() { return BoundaryAnalyzer.unicode17().unicodeVersion(); }

            @Override
            public Boundaries analyze(String text, Locale language, Direction direction) {
                return new Boundaries(stops, stops, stops, Offsets.of(), stops);
            }
        };
        try (var engine = TextEngine.open(new AuiFontMeasurer(), mask)) {
            var p = Paragraph.builder(style).text(0, "*".repeat(length)).build();
            return engine.layout(engine.prepare(p), Constraints.width(width));
        }
    }

    public static LayoutResult singleLine(Text text, String content) {
        var style = new ParagraphStyle(run(text), new WrapStyle(WrapStyle.WhiteSpace.PRE)).withEmptyLines(true);
        return of(text).layout(Paragraph.plain(style, content), Constraints.maxContent(), DisplayOptions.ALL);
    }

    public static String ellipsize(Text text, String content, double width, boolean force) {
        if (content == null || content.isEmpty() || width <= 0) return "";
        var style = new ParagraphStyle(run(text), new WrapStyle(WrapStyle.WhiteSpace.PRE)).withEmptyLines(true);
        var builder = Paragraph.builder(style).text(0, content);
        if (force) builder.hardBreak(1);
        var result = of(text).layout(builder.build(), Constraints.width(width), DisplayOptions.ellipsis(1));
        return renderedLines(result).get(0);
    }

    public void clear() {
        cache.clear();
        retained = 0;
    }

    @Override
    public void close() {
        clear();
        engine.close();
    }
}
