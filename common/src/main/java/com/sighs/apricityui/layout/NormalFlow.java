package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.content.InlineContent.WrappedText;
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
                        run.wrapped(), run.lastLineWidth()))
                .toList();
    }

    public record TextRunLayout(TextNode node, Element owner, Text text, double x, double y,
                                WrappedText wrapped, double lastLineWidth) {
        public List<String> lines() { return wrapped.lines(); }
        public int lineCount() { return wrapped.lines().size(); }
        public double maxWidth() { return wrapped.width(); }
    }
}
