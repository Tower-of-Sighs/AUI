package com.sighs.apricitytext.internal;

import com.sighs.apricitytext.api.Boundaries;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.Range;
import com.sighs.apricitytext.api.WrapStyle;
import com.sighs.apricitytext.api.WrapStyle.WhiteSpace;
import com.sighs.apricitytext.spi.BoundaryAnalyzer;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Objects;

/** A display boundary maps to the end of all source units consumed to reach it. */
final class Projection {
    final String text;
    final Boundaries original;
    final Boundaries display;
    private final WrapStyle root;
    private final WrapStyle[] styles;
    private final WrapStyle[] boundaries;
    private final int[] source;

    Projection(Paragraph paragraph, BoundaryAnalyzer analyzer) {
        String input = ParagraphAnalysis.displayText(paragraph.text());
        original = ParagraphAnalysis.analyze(paragraph, input, analyzer, i -> i);
        root = paragraph.style().wrap();
        if (paragraph.spans().stream().anyMatch(span -> span.wrap() != null && span.range().length() > 0)) {
            styles = new WrapStyle[input.length()];
            boundaries = new WrapStyle[input.length()];
            resolveStyles(paragraph);
        } else {
            styles = boundaries = null;
        }

        // Allocate a projection only when at least one code unit changes.
        StringBuilder normalized = null;
        int[] mapping = null;
        for (int i = 0; i < input.length(); ) {
            char ch = input.charAt(i);
            int end = i + 1;
            if (ch == '\r' || ch == '\n' || ch == ' ' || ch == '\t') {
                WhiteSpace mode = style(i).whiteSpace();
                if (collapsible(ch, mode)) {
                    boolean newline = ch == '\r' || ch == '\n';
                    while (end < input.length() && (collapsible(input.charAt(end), style(end).whiteSpace())
                            || input.charAt(end - 1) == '\r' && input.charAt(end) == '\n')) {
                        char next = input.charAt(end++);
                        newline |= next == '\r' || next == '\n';
                    }
                    ch = ' ';
                    // A segment break next to a zero-width space disappears with its adjacent spaces.
                    if (newline && i > 0 && input.charAt(i - 1) == '\u200B'
                            && original.graphemes().contains(end)) {
                        if (normalized == null) {
                            normalized = new StringBuilder(input.length()).append(input, 0, i);
                            mapping = identity(input.length());
                        }
                        mapping[normalized.length()] = end;
                        i = end;
                        continue;
                    }
                    if (newline && end < input.length() && input.charAt(end) == '\u200B') {
                        ch = '\u200B';
                        end++;
                    }
                } else if (ch == '\r') {
                    if (end < input.length() && input.charAt(end) == '\n') end++;
                    ch = '\n';
                }
            }
            if (normalized == null && (end != i + 1 || ch != input.charAt(i))) {
                normalized = new StringBuilder(input.length()).append(input, 0, i);
                mapping = identity(input.length());
            }
            if (normalized != null) {
                normalized.append(ch);
                mapping[normalized.length()] = end;
            }
            i = end;
        }
        text = normalized == null ? input : normalized.toString();
        source = mapping == null ? null : Arrays.copyOf(mapping, text.length() + 1);
        display = source == null ? original : ParagraphAnalysis.analyze(paragraph, text, analyzer, i -> displayOffset(i, false));
    }

    private static int[] identity(int length) {
        int[] offsets = new int[length + 1];
        Arrays.setAll(offsets, i -> i);
        return offsets;
    }

    private static boolean collapsible(char ch, WhiteSpace mode) {
        return mode.collapses() && (ch == ' ' || ch == '\t' || !mode.preservesBreaks() && (ch == '\r' || ch == '\n'));
    }

    // Pop before looking up a boundary, push afterwards. This yields the nearest common scope.
    private void resolveStyles(Paragraph paragraph) {
        var stack = new ArrayDeque<Paragraph.Span>();
        int index = 0;
        var spans = paragraph.spans();
        for (int i = 0; i < styles.length; i++) {
            while (!stack.isEmpty() && stack.peek().range().end() <= i) stack.pop();
            boundaries[i] = stack.isEmpty() ? root : stack.peek().wrap();
            while (index < spans.size() && spans.get(index).range().start() == i) {
                var span = spans.get(index++);
                if (span.wrap() != null && span.range().length() > 0) stack.push(span);
            }
            styles[i] = stack.isEmpty() ? root : stack.peek().wrap();
        }
    }

    int sourceOffset(int offset) {
        Objects.checkIndex(offset, text.length() + 1);
        return source == null ? offset : source[offset];
    }

    int displayOffset(int raw, boolean trailing) {
        Objects.checkIndex(raw, sourceOffset(text.length()) + 1);
        if (source == null) return raw;
        int index = Arrays.binarySearch(source, raw);
        return index >= 0 ? index : -index - (trailing ? 1 : 2);
    }

    Range sourceRange(Range range) {
        return new Range(sourceOffset(range.start()), sourceOffset(range.end()));
    }

    private WrapStyle style(int raw) { return styles == null ? root : styles[raw]; }

    WrapStyle at(int offset) {
        return style(sourceOffset(offset));
    }

    WrapStyle between(int offset) {
        return boundaries == null ? root : boundaries[sourceOffset(offset)];
    }

    // Collapsing a nowrap space with an adjacent wrapping space retains the latter's opportunity.
    boolean wrapsAfterSpace(int offset) {
        if (styles == null) return root.whiteSpace().wraps();
        for (int i = sourceOffset(offset - 1); i < sourceOffset(offset); i++) {
            if (style(i).whiteSpace().wraps()) return true;
        }
        return false;
    }
}
