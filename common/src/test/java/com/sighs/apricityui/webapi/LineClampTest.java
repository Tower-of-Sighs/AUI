package com.sighs.apricityui.webapi;

import com.sighs.apricityui.behavior.TextSelection;
import com.sighs.apricityui.dom.TextNode;
import com.sighs.apricityui.element.RichText;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricityui.render.Rect;
import com.sighs.apricityui.style.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LineClampTest {
    @ParameterizedTest
    @ValueSource(strings = {"wrap", "nowrap"})
    void isolatedFlexTextCanUseTheRestOfItsRowForTheMarker(String wrap) {
        Document document = TestDocumentFactory.createDocument();
        Element row = document.createElement("div");
        row.setAttribute("style", "display:flex;flex-wrap:" + wrap + ";width:200px;white-space:pre;"
                + "line-clamp:1;overflow:hidden;text-overflow:ellipsis");
        row.setTextContent("a\nb");
        document.body.appendChild(row);
        commit(document);
        assertEquals(List.of("a...", ""), painted(row));
    }

    @ParameterizedTest
    @ValueSource(strings = {"flex", "grid"})
    void sideBySideTextItemsEachKeepTheirFirstLine(String display) {
        Document document = TestDocumentFactory.createDocument();
        Element row = document.createElement("div");
        row.setAttribute("style", "display:" + display + ";width:260px;grid-template-columns:120px 20px 120px;"
                + "white-space:pre;line-height:20px;line-clamp:1;user-select:text");
        row.appendChild(new TextNode(document, "A\nB"));
        row.appendChild(document.createHTML("<span style='width:20px;height:10px'></span>"));
        row.appendChild(new TextNode(document, "C\nD"));
        document.body.appendChild(row);
        commit(document);

        var lines = TextFlowGeometry.of(row).lines();
        assertEquals(4, lines.size());
        assertEquals(20, Size.of(row).height(), .001);
        assertEquals(lines.get(0).y(), lines.get(2).y(), .001);
        assertTrue(lines.get(2).x() > lines.get(0).x());
        assertEquals(List.of("A", "", "C", ""), painted(row));
        for (int i = 0; i < lines.size(); i++) {
            Position point = nearStart(row, lines.get(i));
            assertEquals(i % 2 == 0, TextSelection.isPositionOverSelectableText(row, point.x, point.y));
            if (i % 2 == 0) {
                assertSame(row, document.hitTest(point));
                assertEquals(i == 0 ? 0 : "A\nB".length(), TextSelection.resolveUnitOffset(row, point.x, point.y).offset());
            }
        }
        row.selectAllInnerText();
        assertEquals("A\nBC\nD", row.getSelectedInnerText());
    }

    @Test
    void anEllipsisIdenticalToTheSourceStillHasNoSelectableCharacters() {
        Document document = TestDocumentFactory.createDocument();
        Element block = document.createElement("div");
        block.setAttribute("style", "white-space:pre;line-clamp:1;overflow:hidden;text-overflow:ellipsis;user-select:text");
        block.setTextContent("...\nb");
        document.body.appendChild(block);
        commit(document);
        double width = Text.measureLine(Text.of(block), "...");
        block.getStyle().setProperty("width", Math.ceil(width) + "px");
        commit(document);
        var line = TextFlowGeometry.of(block).lines().get(0);
        assertEquals("...", line.fragments().get(0).paintContent());
        assertEquals(0, line.fragments().get(0).selectableLength());
        Position point = nearStart(block, line);
        assertFalse(TextSelection.isPositionOverSelectableText(block, point.x, point.y));
        block.selectAllInnerText();
        assertEquals("...\nb", block.getSelectedInnerText());
    }

    @Test
    void autoHeightEndsAtTheSecondActualLineButKeyboardSelectionReachesTheThird() {
        Document document = TestDocumentFactory.createDocument();
        RichText rich = (RichText) document.createHTML("<div contenteditable style='width:300px;font-size:12px;"
                + "line-height:18px;line-clamp:2'>a<span style='display:inline;font-size:24px;"
                + "line-height:36px'>B</span><br>c<br>d</div>");
        document.body.appendChild(rich);
        commit(document);

        var lines = TextFlowGeometry.of(rich).lines();
        assertEquals(3, lines.size());
        assertTrue(lines.get(0).height() >= 36);
        assertEquals(18, lines.get(1).height(), .001);
        assertEquals(lines.get(1).y() + lines.get(1).height(), Size.of(rich).height(), .001);
        assertEquals(List.of("a", "B", "c", ""), painted(rich));
        Position hidden = nearStart(rich, lines.get(2));
        assertFalse(TextSelection.isPositionOverSelectableText(rich, hidden.x, hidden.y));

        var selection = document.getRichTextSelection();
        selection.setCollapsed(rich, 0);
        selection.moveDown(true);
        selection.moveDown(true);
        selection.moveToEnd(true);
        assertEquals("aB\nc\nd", selection.getSelectedText());
    }

    @Test
    void resizingAndEditingAnInlineRecomputesAndRestoresTheClamp() {
        Document document = TestDocumentFactory.createDocument();
        Element block = document.createHTML("<div style='width:500px;line-height:20px;line-clamp:2;"
                + "word-break:break-all'><span style='display:inline'>abcdefghijklmnop</span></div>");
        document.body.appendChild(block);
        commit(document);
        var span = block.children.get(0);
        String full = span.getTextContent();
        assertEquals(List.of(full), painted(block));
        double width = TextFlowGeometry.of(block).lines().get(0).width();

        block.getStyle().setProperty("width", Math.ceil(width / 4) + "px");
        commit(document);
        var narrow = painted(block);
        assertTrue(narrow.size() > 2);
        assertEquals(2, narrow.stream().filter(part -> !part.isEmpty()).count());
        assertEquals(40, Size.of(block).height(), .001);
        assertEquals(narrow, painted(span));

        span.setTextContent("a");
        commit(document);
        assertEquals(List.of("a"), painted(block));
        assertEquals(20, Size.of(block).height(), .001);
        span.setTextContent(full);
        commit(document);
        assertEquals(narrow, painted(block));
        assertEquals(narrow, painted(span));
        block.getStyle().setProperty("width", "500px");
        commit(document);
        assertEquals(List.of(full), painted(block));
        assertEquals(20, Size.of(block).height(), .001);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void scrollingRevealsUnclampedLinesOnlyInsideTheScrollport(boolean ancestorClips) {
        Document document = TestDocumentFactory.createDocument();
        Element text = document.createElement("div");
        text.setTextContent("A\nB\nC");
        Element scroller = ancestorClips ? document.createElement("div") : text;
        if (ancestorClips) scroller.appendChild(text);
        scroller.setAttribute("style", "margin-top:40px;width:160px;height:20px;overflow:hidden;"
                + "white-space:pre;line-height:20px;user-select:text");
        document.body.appendChild(scroller);
        commit(document);

        var flow = TextFlowGeometry.of(text);
        assertEquals(List.of("A", "B", "C"), painted(text));
        assertEquals(60, scroller.scrollHeight, .001);
        Position first = nearStart(text, flow.lines().get(0));
        Position second = nearStart(text, flow.lines().get(1));
        assertTrue(TextSelection.isPositionOverSelectableText(text, first.x, first.y));
        assertFalse(TextSelection.isPositionOverSelectableText(text, second.x, second.y));

        scroller.scrollTo(0, 20);
        for (int i = 0; i < 256 && scroller.scrollTop < 20; i++) document.prepareRender();
        assertEquals(20, scroller.scrollTop, .001);
        assertSame(flow, TextFlowGeometry.of(text));
        assertFalse(TextSelection.isPositionOverSelectableText(text, first.x, first.y - 20));
        assertTrue(TextSelection.isPositionOverSelectableText(text, second.x, second.y - 20));
        assertEquals(2, TextSelection.resolveUnitOffset(text, second.x, second.y - 20).offset());
        text.selectAllInnerText();
        assertEquals("A\nB\nC", text.getSelectedInnerText());
    }

    private static void commit(Document document) {
        document.tickFrame();
        document.hitTest(Position.ZERO);
    }

    private static List<String> painted(Element element) {
        return TextFlowGeometry.of(element).lines().stream().flatMap(line -> line.fragments().stream())
                .map(TextFlowGeometry.Fragment::paintContent).toList();
    }

    private static Position nearStart(Element element, TextFlowGeometry.Line line) {
        var fragment = line.fragments().get(0);
        Position origin = Rect.of(element).getContentPosition();
        return new Position(origin.x + fragment.x() + fragment.advances().xAt(1) / 4,
                origin.y + fragment.y() + fragment.height() / 2);
    }
}
