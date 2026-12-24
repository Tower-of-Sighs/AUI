package com.sighs.apricityui.event;

import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricityui.behavior.TextSelection;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricityui.parser.HTML;
import com.sighs.apricityui.render.CommittedGeometry;
import com.sighs.apricityui.render.Drawer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InlineFragmentHitTest {
    private static final String PATH = "test://inline-fragment-hit";
    private Document document;
    private Element paragraph, outer, inner;

    private void open(String layout, String decoration, String text) {
        Size.setViewportOverride(400, 400);
        HTML.putTemple(PATH, """
                <html><head><meta name="aui-viewport" content="mode=fixed,width=400,height=400"></head>
                <body style="margin:0"><div id="p" style="font-size:12px;line-height:20px;user-select:text;%s">aa \
                <span id="outer" style="display:inline;%s"><span id="inner" style="display:inline">%s</span></span>\
                <span id="tail" style="display:inline">z</span></div></body></html>
                """.formatted(layout, decoration, text));
        document = Document.create(PATH);
        document.tickFrame();
        document.hitTest(Position.ZERO);
        paragraph = document.getElementById("p");
        outer = document.getElementById("outer");
        inner = document.getElementById("inner");
    }

    @AfterEach
    void close() {
        Document.remove(PATH);
        Size.clearViewportOverride();
    }

    private List<TextFlowGeometry.Fragment> textOf(Element element) {
        return TextFlowGeometry.of(paragraph).lines().stream().flatMap(line -> line.fragments().stream())
                .filter(fragment -> !fragment.atomic() && fragment.owner() == element).toList();
    }

    private Position at(TextFlowGeometry.Fragment fragment, double x) {
        Position origin = CommittedGeometry.committedRect(paragraph).getContentPosition();
        return new Position(origin.x + fragment.x() + x, origin.y + fragment.y() + fragment.height() / 2);
    }

    @Test
    void nestedInlineCoversTextAndEdgeDecorationsButLeavesGapsClickableByTheParagraph() {
        open("width:160px;white-space:pre;", "background-color:red;border:2px solid blue;padding:0 4px;",
                "abc\nabcdefgh\nj");
        var lines = textOf(inner);
        assertEquals(3, lines.size());
        var first = lines.get(0);
        var last = lines.get(2);
        for (var line : lines) {
            var center = at(line, line.width() / 2);
            assertSame(inner, document.hitTest(center));
            assertTrue(MouseEvent.checkCursor(outer, center));
            assertTrue(MouseEvent.checkCursor(inner, center));
        }
        // The first and last rows include the corresponding horizontal padding and border.
        for (double distance : new double[]{2, 5}) {
            assertSame(outer, document.hitTest(at(first, -distance)));
            assertSame(outer, document.hitTest(at(last, last.width() + distance)));
        }
        var prefix = at(first, -10);
        var gap = at(last, last.width() + 30);
        try (var probe = MeasurementScope.probeMeasurements()) {
            document.markDirty(outer, Drawer.HITTEST);
            document.commitRenderStateForMotion();
            assertSame(inner, document.hitTest(at(last, 1)));
            for (var point : List.of(prefix, gap)) {
                assertSame(paragraph, document.hitTest(point));
                assertFalse(MouseEvent.checkCursor(outer, point));
                assertFalse(MouseEvent.checkCursor(inner, point));
            }
            assertEquals(0, probe.count());
        }
    }

    @Test
    void dragAcrossSoftWrapAndSiblingSurvivesAppearanceChanges() {
        open("width:72px;", "background-color:red;opacity:0.6;", "abc def ghi jkl");
        var lines = textOf(inner);
        assertTrue(lines.size() > 1);
        var first = lines.get(0);
        var tail = document.getElementById("tail");
        var suffix = textOf(tail).get(0);
        var start = at(first, first.advances().xAt(1));
        var end = at(suffix, suffix.width() - .1);
        assertSame(inner, document.hitTest(start));
        assertSame(tail, document.hitTest(end));
        mouse("mousedown", start);
        mouse("mousemove", end);
        mouse("mouseup", end);
        assertSame(paragraph, document.getDocumentSelection().getAnchorUnit());
        assertEquals("bc def ghi jklz", document.getDocumentSelectedText());
        assertEquals("bc def ghi jkl", inner.getSelectedInnerText());

        outer.setAttribute("style", "display:inline");
        document.commitStyleRecalc();
        document.commitRenderState();
        assertSame(inner, document.hitTest(start));
        assertSame(tail, document.hitTest(end));
        assertEquals("bc def ghi jklz", document.getDocumentSelectedText());
        assertEquals("bc def ghi jkl", outer.getSelectedInnerText());
    }

    private void mouse(String type, Position point) {
        MouseEvent.tiggerEvent(new MouseEvent(type, document.documentToScreenPosition(point), 0, false), document);
    }

    @Test
    void transformedInlineKeepsTheParagraphOffsetsOnEveryVisualRow() {
        // Move the second row over the paragraph's "aa " prefix. The hit element wins the tie.
        open("margin-top:60px;width:160px;white-space:pre;", "transform:translate(2px,-20px);", "ab\ncd");
        var lines = textOf(inner);
        assertEquals(2, lines.size());
        for (var line : lines) {
            var local = at(line, line.advances().xAt(1));
            var visual = new Position(local.x + 2, local.y - 20);
            assertNotSame(inner, document.hitTest(local));
            assertSame(inner, document.hitTest(visual));
            assertTrue(TextSelection.isPositionOverSelectableText(paragraph, visual.x, visual.y));
            var caret = TextSelection.resolveUnitOffset(inner, visual.x, visual.y);
            assertSame(paragraph, caret.unit());
            assertEquals("aa ".length() + line.start() + 1, caret.offset());
        }
    }

    @Test
    void scrollingTranslatesTheLineHitAreasAndClipsHiddenRows() {
        open("width:160px;height:20px;white-space:pre;overflow:hidden;transform:translate(60px,40px);",
                "background-color:red;", "abcdefgh\nj");
        var lines = textOf(inner);
        assertEquals(2, lines.size());
        var first = at(lines.get(0), 1);
        var last = at(lines.get(1), .1);
        var firstPoint = new Position(first.x + 60, first.y + 40);
        var lastPoint = new Position(last.x + 60, last.y + 40);
        assertSame(inner, document.hitTest(firstPoint));
        assertNotSame(inner, document.hitTest(lastPoint));
        var visible = new Position(lastPoint.x, lastPoint.y - 20);
        try (var probe = MeasurementScope.probeMeasurements()) {
            paragraph.scrollTop = 20;
            document.commitImmediateScroll(paragraph, 0, 20);
            assertSame(inner, document.hitTest(visible));
            assertTrue(MouseEvent.checkCursor(inner, visible));
            assertSame(paragraph, document.hitTest(firstPoint));
            assertFalse(MouseEvent.checkCursor(inner, firstPoint));
            assertEquals(0, probe.count());
        }
        var offset = TextSelection.resolveUnitOffset(inner, visible.x, visible.y);
        assertSame(paragraph, offset.unit());
        assertEquals("aa abcdefgh\n".length(), offset.offset());
    }
}
