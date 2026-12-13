package com.sighs.apricityui.layout;

import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.dom.TextNode;
import com.sighs.apricityui.style.Text;
import java.util.List;

/** Text runs retained by AUI for painting and selection. */
public final class NormalFlow {
    public static boolean isInlineTextPaintedByAncestor(Element element) {
        if (element == null) return false;
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.isInlineTextPaintedByAncestor(input.id);
    }
    static boolean usesFloatLines(Element element) {
        if (element == null) return false;
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.usesFloatLines(input.id);
    }
    public static List<TextRunLayout> computeTextRuns(Element element) {
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.textRuns(input.id).stream()
                .map(run -> new TextRunLayout(run.node() == null ? null : (TextNode) run.node().source(),
                        input.bridge.tree.getOwner(run.owner()), AuiLayoutBridge.text(run.text()), run.x(), run.y(),
                        run.lines(), run.maxWidth(), run.lastLineWidth(), run.startedOnNewLine(), run.sourceStart()))
                .toList();
    }

    public record TextRunLayout(TextNode node, Element owner, Text text, double x, double y, List<String> lines,
                                double maxWidth, double lastLineWidth, boolean startedOnNewLine, int sourceStart) {
        public TextRunLayout(TextNode node, Element owner, Text text, double x, double y, List<String> lines,
                             double maxWidth, double lastLineWidth, boolean startedOnNewLine) {
            this(node, owner, text, x, y, lines, maxWidth, lastLineWidth, startedOnNewLine, 0);
        }

        public int lineCount() { return lines.size(); }
    }
}
