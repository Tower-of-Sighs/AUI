package com.sighs.apricityui.element;

import com.sighs.apricityui.layout.Box;
import com.sighs.apricityui.layout.ScrollLayout;
import com.sighs.apricityui.style.Text;
import com.sighs.apricityui.webapi.TestDocumentFactory;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ControlTextLayoutTest {
    @Test
    void multilineCaretUsesTheSamePaddedScrollportAndMirroredGutterAsPainting() {
        var document = TestDocumentFactory.createDocument();
        var area = new TextArea(document);
        area.setAttribute("style", "box-sizing:content-box;width:120px;height:40px;padding:5px 7px;"
                + "line-height:20px;overflow:auto;scrollbar-gutter:stable both-edges;");
        document.body.appendChild(area);
        String value = "first\nsecond\nthird\n";
        area.setValue(value);
        document.tickFrame();
        var metrics = ScrollLayout.metrics(area);
        assertEquals(8, metrics.gutter().left(), 0.001);
        assertEquals(118, area.getClientWidth(), 0.001);
        assertEquals(50, area.getClientHeight(), 0.001);
        assertEquals(90, area.scrollHeight, 0.001);
        area.setSelectionRange(value.length(), value.length());
        assertEquals(40, area.getScrollTop(), 0.001);
        var box = Box.of(area);
        double left = box.getBorderLeft() + 7 + 8;
        area.locateCursor(left, box.getBorderTop() + 5 + 10);
        assertEquals(value.indexOf("third"), area.getCursor());
        area.setSelectionRange(0, 0);
        assertEquals(0, area.getScrollTop(), 0.001);
    }

    @Test
    void singleLineCaretStopsBeforeTheEndPaddingAndResetsAfterAnEdit() {
        var document = TestDocumentFactory.createDocument();
        var input = new Input(document);
        input.setAttribute("style", "box-sizing:content-box;width:24px;padding:3px 9px;overflow:hidden;");
        document.body.appendChild(input);
        input.setValue("abcdefghijklmnopqrstuvwxyz");
        document.tickFrame();
        double width = input.controlTextLayout().wrapped().width();
        assertTrue(width > 24);
        assertEquals(width + 18, input.scrollWidth, 0.001);
        input.moveCursorToEnd(false);
        assertEquals(width - 24, input.getScrollLeft(), 0.001);
        input.setValue("i");
        input.moveCursorToEnd(false);
        assertEquals(0, input.getScrollLeft(), 0.001);
        input.insertText("abcdefghijklmnop");
        assertEquals(input.controlTextLayout().wrapped().width() - 24, input.getScrollLeft(), 0.001);
        assertTrue(input.undo());
        assertEquals(0, input.getScrollLeft(), 0.001);
    }

    @Test
    void softWrapKeepsTheClickedAndNavigatedLineAtSharedOffsets() {
        var document = TestDocumentFactory.createDocument();
        var area = new TextArea(document);
        area.setAttribute("style", "width: 60px; height: 200px; line-height: 20px; word-break: break-all;");
        area.setValue("abcdefghijklmnopqrstuvwxyz");
        document.body.appendChild(area);
        var layout = area.controlTextLayout();
        int[] starts = layout.wrapped().starts();
        assertTrue(starts.length >= 3);
        assertEquals(layout.wrapped().lines().get(0).length(), starts[1]);
        var box = Box.of(area);
        double left = box.getBorderLeft() + box.getPaddingLeft();
        double top = box.getBorderTop() + box.getPaddingTop();
        area.locateCursor(left, top + 30);
        assertEquals(starts[1], area.getCursor());
        area.moveCursorToHome(false);
        assertEquals(starts[1], area.getCursor());
        area.moveCursorToEnd(false);
        assertEquals(starts[2], area.getCursor());
        area.moveCursorToHome(false);
        assertEquals(starts[1], area.getCursor());
        area.moveCursorByLine(1, false);
        assertEquals(starts[2], area.getCursor());
        area.moveCursorByLine(-1, false);
        assertEquals(starts[1], area.getCursor());
        area.moveCursorToEnd(true);
        assertEquals(layout.wrapped().lines().get(1), area.getSelectedText());
        area.locateCursor(left + 60, top + 10);
        assertEquals(starts[1], area.getCursor());
        area.moveCursorToHome(false);
        assertEquals(0, area.getCursor());
    }

    @Test
    void singleLinePreservesSpacesForLayoutScrollingAndCaretStops() {
        var document = TestDocumentFactory.createDocument();
        var input = new Input(document);
        input.setAttribute("style", "width: 24px; white-space: normal; overflow-wrap: anywhere;");
        String value = "  a  b ";
        input.setValue(value);
        document.body.appendChild(input);

        var layout = input.controlTextLayout();
        assertEquals(List.of(value), layout.wrapped().lines());
        assertArrayEquals(new int[]{0}, layout.wrapped().starts());
        assertEquals(layout.wrapped().lines(), Text.wrap(input).lines());
        double width = Text.measureLine(Text.of(input), value);
        assertEquals(width, input.measureControlScrollContent().width(), 0.001);
        assertEquals(width, layout.xAt(0, value.length()), 0.001);
        for (int offset = 1; offset <= value.length(); offset++) {
            assertTrue(layout.xAt(0, offset) > layout.xAt(0, offset - 1));
            assertEquals(offset, layout.advances().get(0).offsetAt(layout.xAt(0, offset)));
        }
        assertSame(layout, input.controlTextLayout());
    }

    @Test
    void singleLineDropsHardBreaksWithoutCollapsingAdjacentSpaces() {
        var document = TestDocumentFactory.createDocument();
        var input = new Input(document);
        document.body.appendChild(input);
        input.setAttribute("value", "a \r\n b");
        assertEquals(List.of("a  b"), Text.wrap(input).lines());
        input.setValue("a\rb\nc");
        assertEquals("abc", input.getValue());
        assertEquals(List.of("abc"), input.controlTextLayout().wrapped().lines());

        input.setType("hidden");
        input.setValue("a\rb\nc");
        assertEquals("a\rb\nc", input.getValue());
    }

    @Test
    void multilineHitTestingSelectionAndDeletionKeepSurrogatePairsIntact() {
        var document = TestDocumentFactory.createDocument();
        var editable = new ContentEditable(document, "div");
        editable.setAttribute("contenteditable", "plaintext-only");
        for (AbstractText control : List.of(editable, new TextArea(document))) {
            control.setAttribute("style", "width: 240px; height: 80px; text-align: center; line-height: 20px;");
            control.setValue("A\n😀Z");
            document.body.appendChild(control);
            var layout = control.controlTextLayout();
            assertArrayEquals(new int[]{0, 2}, layout.wrapped().starts());
            var box = Box.of(control);
            double x = box.getBorderLeft() + box.getPaddingLeft() + layout.align(1);
            double y = box.getBorderTop() + box.getPaddingTop() + 30;
            control.locateCursor(x + layout.xAt(1, 2) * 0.25, y);
            assertEquals(2, control.getCursor());
            control.locateCursor(x + layout.xAt(1, 2) * 0.75, y);
            assertEquals(4, control.getCursor());
            control.moveCursor(-1, true);
            assertEquals("😀", control.getSelectedText());
            control.moveCursor(1);
            assertEquals(4, control.getCursor());
            assertTrue(control.deleteBackward());
            assertEquals("A\nZ", control.getValue());
        }
    }

    @Test
    void paintFragmentsAndPlaceholderLeaveLayoutInputIntact() {
        var document = TestDocumentFactory.createDocument();
        var area = new TextArea(document);
        area.setAttribute("style", "width: 300px; text-indent: 4px;");
        area.setValue("first\nsecond\n");
        document.body.appendChild(area);
        var layout = area.controlTextLayout();
        assertEquals(List.of("first", "second", ""), layout.wrapped().lines());
        assertArrayEquals(new int[]{0, 6, 13}, layout.wrapped().starts());
        Text paint = AbstractText.controlTextRun(Text.of(area), layout.content());
        assertEquals(4, paint.textIndent, 0.001);
        paint.content = "ond";
        assertEquals(area.getValue(), Text.of(area).content);
        assertEquals(layout.wrapped().lines(), Text.wrap(area).lines());

        var input = new Input(document);
        document.body.appendChild(input);
        input.setAttribute("placeholder", "hint");
        Text placeholder = AbstractText.controlTextRun(Text.of(input), input.getPlaceholder());
        assertEquals("hint", placeholder.content);
        assertEquals(List.of(""), Text.wrap(input).lines());
        assertEquals(0, input.measureControlScrollContent().width(), 0.001);
    }
}
