package com.sighs.apricitytext.api;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Immutable snapshot of the original text, source identities, nested spans and typed objects. */
public final class Paragraph {
    public record Span(long sourceId, Range range, WrapStyle wrap, InlineEdges edges) {
        public Span {
            Objects.requireNonNull(range);
            Objects.requireNonNull(edges);
        }

        /** A null wrap inherits the enclosing scope. */
        public Span(long sourceId, Range range) { this(sourceId, range, null, InlineEdges.NONE); }
    }

    private final ParagraphStyle style;
    private final String text;
    private final List<SourceSlice> sources;
    private final List<Span> spans;

    private Paragraph(Builder b) {
        style = b.style;
        text = b.text.toString();
        sources = List.copyOf(b.sources);
        spans = List.copyOf(b.spans);
    }

    private Paragraph(ParagraphStyle style, String text) {
        this.style = Objects.requireNonNull(style);
        this.text = Objects.requireNonNull(text);
        sources = List.of(new SourceSlice(0, 0, new Range(0, text.length()), SourceSlice.Kind.TEXT,
                style.defaultStyle(), null));
        spans = List.of();
    }

    /** One unmodified text source with id and local start both zero. */
    public static Paragraph plain(ParagraphStyle style, String text) {
        return new Paragraph(style, text);
    }

    public static Builder builder(ParagraphStyle style) {
        return new Builder(style);
    }

    public ParagraphStyle style() { return style; }
    public String text() { return text; }
    public List<SourceSlice> sources() { return sources; }
    public List<Span> spans() { return spans; }

    /** Resolve a paragraph range into precisely clipped source ranges in document order. */
    public List<SourceSlice> sourcesIn(Range range) {
        if (range.end() > text.length()) throw new IndexOutOfBoundsException(range.end());
        if (range.length() == 0) return List.of();
        int low = 0;
        int high = sources.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (sources.get(mid).range().end() <= range.start()) low = mid + 1;
            else high = mid;
        }
        SourceSlice first = sources.get(low);
        if (first.range().end() >= range.end()) {
            return List.of(first.range().equals(range) ? first : new SourceSlice(first.sourceId(),
                    first.localStart() + (range.start() - first.range().start()), range,
                    first.kind(), first.style(), first.box()));
        }
        List<SourceSlice> result = new ArrayList<>();
        for (int i = low; i < sources.size(); i++) {
            SourceSlice s = sources.get(i);
            if (s.range().start() >= range.end()) break;
            int start = Math.max(s.range().start(), range.start());
            int end = Math.min(s.range().end(), range.end());
            if (start < end) {
                result.add(new SourceSlice(s.sourceId(), s.localStart() + (start - s.range().start()),
                        new Range(start, end), s.kind(), s.style(), s.box()));
            }
        }
        return List.copyOf(result);
    }

    public static final class Builder {
        private final ParagraphStyle style;
        private final StringBuilder text = new StringBuilder();
        private final List<SourceSlice> sources = new ArrayList<>();
        private final List<Span> spans = new ArrayList<>();
        private final ArrayDeque<Integer> open = new ArrayDeque<>();

        private Builder(ParagraphStyle style) {
            this.style = Objects.requireNonNull(style);
        }

        public Builder text(long sourceId, int localStart, String content, RunStyle runStyle) {
            return append(sourceId, localStart, content, SourceSlice.Kind.TEXT, runStyle, null);
        }

        public Builder text(long sourceId, String content) {
            return text(sourceId, 0, content, style.defaultStyle());
        }

        public Builder hardBreak(long sourceId) {
            // U+2028 keeps a preceding literal CR distinct from an explicit break.
            return append(sourceId, 0, "\u2028", SourceSlice.Kind.HARD_BREAK, style.defaultStyle(), null);
        }

        public Builder object(long sourceId, InlineBox box) {
            return append(sourceId, 0, "\uFFFC", SourceSlice.Kind.OBJECT, style.defaultStyle(), box);
        }

        private Builder append(long id, int localStart, String content, SourceSlice.Kind kind, RunStyle run, InlineBox box) {
            Range range = new Range(text.length(), Math.addExact(text.length(), content.length()));
            sources.add(new SourceSlice(id, localStart, range, kind, run, box));
            text.append(content);
            return this;
        }

        /** Spans describe ownership. Each text slice already carries its computed style. */
        public Builder openSpan(long sourceId) {
            return openSpan(sourceId, null);
        }

        /** Apply computed wrapping rules without interrupting font measurement. */
        public Builder openSpan(long sourceId, WrapStyle wrap) {
            return openSpan(sourceId, wrap, InlineEdges.NONE);
        }

        public Builder openSpan(long sourceId, WrapStyle wrap, InlineEdges edges) {
            Span span = new Span(sourceId, new Range(text.length(), text.length()), wrap, edges);
            open.push(spans.size());
            spans.add(span);
            return this;
        }

        public Builder closeSpan() {
            if (open.isEmpty()) throw new IllegalStateException("No open inline span");
            int index = open.pop();
            Span span = spans.get(index);
            spans.set(index, new Span(span.sourceId(), new Range(span.range().start(), text.length()), span.wrap(),
                    span.edges()));
            return this;
        }

        public Paragraph build() {
            if (!open.isEmpty()) throw new IllegalStateException("Unclosed inline span");
            return new Paragraph(this);
        }
    }
}
