package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.content.LineBox;
import com.sighs.apricitylayout.api.geometry.LayoutResult;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.style.Text;
import com.sighs.apricityui.webapi.TestDocumentFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LayoutSizingParityTest {
    private final Element root = TestDocumentFactory.createDocument().body;

    private Element item(String containerStyle, String style) {
        root.setAttribute("style", "width:100px;height:80px;margin:0;padding:0;" + containerStyle);
        return block(root, style);
    }

    private static Element block(Element parent, String style) {
        var child = new Element(parent.document, "div");
        child.setAttribute("style", style);
        parent.appendChild(child);
        return child;
    }

    private static NodeId copySubtree(LayoutTree<Element> tree, Element element) {
        var id = tree.createNode(element);
        tree.setStyle(id, AuiLayoutBridge.tree(element).getStyle(AuiLayoutBridge.node(element)));
        if (!element.innerText.isEmpty() || Text.resolveLineClamp(element) > 0) {
            tree.setInlineContentProvider(id, e -> AuiLayoutBridge.glyphs(e, Text.of(e)));
        }
        for (Element child : element.children) tree.appendChild(id, copySubtree(tree, child));
        return id;
    }

    // Compare the retained AUI subtree against a fresh tree with the very same resolved inputs.
    private LayoutResult assertParity(Element item) {
        var actual = AuiLayoutBridge.resolve(item);
        var bound = AuiLayoutBridge.tree(item);
        var boundId = AuiLayoutBridge.node(item);
        var tree = new LayoutTree<Element>();
        var parent = copySubtree(tree, root);
        var id = tree.getChildren(parent).get(root.children.indexOf(item));
        tree.compute(parent, LayoutConstraints.exact(100, 80), LayoutEnvironment.of(100, 80));

        var expected = tree.getLayout(id);
        assertEquals(expected.borderBox().width(), actual.borderBox().width(), 0.001, "border width");
        assertEquals(expected.borderBox().height(), actual.borderBox().height(), 0.001, "border height");
        assertEquals(expected.contentBox().width(), actual.contentBox().width(), 0.001, "content width");
        assertEquals(expected.contentBox().height(), actual.contentBox().height(), 0.001, "content height");
        assertEquals(expected.baseline() - expected.contentBox().y(),
                actual.baseline() - actual.contentBox().y(), 0.001, "local baseline");
        if (!item.innerText.isEmpty()) {
            assertEquals(tree.getWrappedText(id).lines(), bound.getWrappedText(boundId).lines());
            assertEquals(tree.getInlineLayout(id).lines().size(), bound.getInlineLayout(boundId).lines().size());
        }
        if (Text.resolveLineClamp(item) > 0) {
            var reference = tree.getInlineLayout(id).lines();
            var actualLines = bound.getInlineLayout(boundId).lines();
            var hostLines = TextFlowGeometry.of(item).lines();
            assertEquals(reference.size(), actualLines.size());
            assertEquals(reference.size(), hostLines.size());
            for (int i = 0; i < reference.size(); i++) {
                var line = reference.get(i);
                assertEquals(line.clamp(), actualLines.get(i).clamp());
                assertEquals(line.availableLeft(), actualLines.get(i).availableLeft(), .001);
                assertEquals(line.availableRight(), actualLines.get(i).availableRight(), .001);
                assertEquals(line.clamp(), hostLines.get(i).clamp());
                assertEquals(line.bounds().y(), hostLines.get(i).y(), .001);
                assertEquals(line.bounds().height(), hostLines.get(i).height(), .001);
                assertEquals(line.baseline(), hostLines.get(i).baseline(), .001);
            }
        }
        var scroll = tree.getScrollMetrics(id);
        var host = bound.getScrollMetrics(boundId);
        assertEquals(scroll.verticalGutter(), host.verticalGutter(), 0.001, "vertical gutter");
        assertEquals(scroll.maxScrollLeft(), host.maxScrollLeft(), 0.001, "horizontal scroll range");
        assertEquals(scroll.maxScrollTop(), host.maxScrollTop(), 0.001, "scroll range");
        return actual;
    }

    @ParameterizedTest
    @CsvSource({"block", "flex", "grid"})
    void lineLimitReservesOnlyTwoLinesButScrollAndSelectionKeepAllThree(String display) {
        var box = item("", "display:" + display + ";width:90px;line-clamp:2;white-space:pre;"
                + "line-height:18px;overflow:hidden");
        box.setTextContent("one\ntwo\nthree");
        root.document.tickFrame();
        root.document.hitTest(Position.ZERO);
        var result = assertParity(box);
        assertEquals(36, result.contentBox().height(), .001);
        assertEquals(54, box.scrollHeight, .001);
        assertEquals(List.of(LineBox.Clamp.NONE, LineBox.Clamp.LAST_VISIBLE, LineBox.Clamp.HIDDEN),
                TextFlowGeometry.of(box).lines().stream().map(TextFlowGeometry.Line::clamp).toList());
    }

    @ParameterizedTest
    @CsvSource({"content-box,19,15", "border-box,15,11"})
    void maxWidthIncludesPaddingOnlyForBorderBox(String sizing, int outer, int inner) {
        var box = item("", "width:50px;height:10px;max-width:15px;padding:2px;box-sizing:" + sizing);
        var result = assertParity(box);
        assertEquals(outer, result.borderBox().width());
        assertEquals(inner, result.contentBox().width());
    }

    @ParameterizedTest
    @CsvSource({"content-box,56,26", "border-box,50,20"})
    void percentageMinimumsIncludeTheCorrectEdges(String sizing, int width, int height) {
        var box = item("", "width:10px;height:10px;min-width:50%;min-height:25%;"
                + "padding:2px;border:1px solid black;box-sizing:" + sizing);
        var result = assertParity(box);
        assertEquals(width, result.borderBox().width());
        assertEquals(height, result.borderBox().height());
    }

    @Test
    void cappedScrollContainerReservesItsGutterInsideTheContentLimit() {
        var box = item("", "box-sizing:content-box;width:90px;max-width:60%;height:70px;max-height:50%;"
                + "padding:2px;overflow:auto;scrollbar-width:6px;scrollbar-gutter:stable");
        block(box, "height:100px");
        var result = assertParity(box);
        assertEquals(64, result.borderBox().width());
        assertEquals(52, result.contentBox().width());
        assertEquals(40, result.contentBox().height());
        assertEquals(60, ScrollLayout.resolve(box).maxScrollTop());
    }

    @ParameterizedTest
    @CsvSource({"content-box,24,20", "border-box,20,16"})
    void tableRowsFillTheMinimumContentHeight(String sizing, int outer, int inner) {
        var table = item("", "display:table;min-height:20px;padding:2px;box-sizing:" + sizing);
        var row = block(table, "display:table-row");
        block(row, "display:table-cell;height:5px");
        assertEquals(outer, assertParity(table).borderBox().height());
        assertEquals(inner, AuiLayoutBridge.resolve(row).borderBox().height());
    }

    @ParameterizedTest
    @CsvSource({"content-box,20", "border-box,0"})
    void minimumWidthDeterminesWhetherTheBlockFitsBesideAFloat(String sizing, int top) {
        item("", "float:left;width:40px;height:20px");
        var box = block(root, "display:flow-root;min-width:60px;padding:2px;height:10px;box-sizing:" + sizing);
        assertEquals(top, assertParity(box).borderBox().y(), 0.001);
    }

    @Test
    void changingAndRestoringMaxWidthUpdatesWrappingAndHeight() {
        String style = "box-sizing:content-box;padding:2px;font-size:12px;line-height:16px;";
        var label = item("", style);
        label.innerText = "abc abc";
        int narrow = (int) Math.ceil(Text.measureLine(Text.of(label), "abc"));
        for (int width : new int[]{narrow, 90, narrow}) {
            label.setAttribute("style", style + "max-width:" + width + "px");
            var result = assertParity(label);
            var lines = width == narrow ? List.of("abc", "abc") : List.of("abc abc");
            assertEquals(lines, AuiLayoutBridge.tree(label).getWrappedText(AuiLayoutBridge.node(label)).lines());
            assertEquals(lines.size() * 16, result.contentBox().height());
        }
    }

    @ParameterizedTest
    @CsvSource({
            "column,120,auto,visible,10,80",
            "column,60,auto,visible,10,60",
            "column,120,auto,visible,0,80",
            "column,120,auto,visible,100,100",
            "column,120,0,visible,100,80",
            "column,120,auto,auto,100,80",
            "row,120,auto,visible,10,100"
    })
    void flexBasisIsNotAnImplicitMinimum(String axis, int basis, String minimum, String overflow,
                                         int childSize, int expected) {
        var box = item("display:flex;flex-direction:" + axis, "flex-shrink:1;flex-basis:" + basis
                + "px;min-height:" + minimum + ";overflow:" + overflow);
        if (childSize > 0) block(box, "width:10px;height:" + childSize + "px");
        var result = assertParity(box).borderBox();
        assertEquals(expected, axis.equals("column") ? result.height() : result.width());
    }
}
