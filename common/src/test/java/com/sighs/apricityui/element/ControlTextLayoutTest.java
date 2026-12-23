package com.sighs.apricityui.element;

import com.sighs.apricityui.layout.Box;
import com.sighs.apricityui.layout.ScrollLayout;
import com.sighs.apricityui.style.Text;
import com.sighs.apricityui.webapi.TestDocumentFactory;
import org.junit.jupiter.api.Test;

import java.util.List;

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
        double width = input.controlTextLayout().fragment(0).bounds().width();
        assertTrue(width > 24);
        assertEquals(width + 18, input.scrollWidth, 0.001);
        input.moveCursorToEnd(false);
        assertEquals(width - 24, input.getScrollLeft(), 0.001);
        input.setValue("i");
        input.moveCursorToEnd(false);
        assertEquals(0, input.getScrollLeft(), 0.001);
        input.insertText("abcdefghijklmnop");
        assertEquals(input.controlTextLayout().fragment(0).bounds().width() - 24, input.getScrollLeft(), 0.001);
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
        assertTrue(layout.lineCount() >= 3);
        int second = layout.fragment(1).start();
        int third = layout.fragment(2).start();
        assertEquals(layout.fragment(0).content().length(), second);
        var box = Box.of(area);
        double left = box.getBorderLeft() + box.getPaddingLeft();
        double top = box.getBorderTop() + box.getPaddingTop();
        area.locateCursor(left, top + 30);
        assertEquals(second, area.getCursor());
        area.moveCursorToHome(false);
        assertEquals(second, area.getCursor());
        area.moveCursorToEnd(false);
        assertEquals(third, area.getCursor());
        area.moveCursorToHome(false);
        assertEquals(second, area.getCursor());
        area.moveCursorByLine(1, false);
        assertEquals(third, area.getCursor());
        area.moveCursorByLine(-1, false);
        assertEquals(second, area.getCursor());
        area.moveCursorToEnd(true);
        assertEquals(layout.fragment(1).content(), area.getSelectedText());
        area.locateCursor(left + 60, top + 10);
        assertEquals(second, area.getCursor());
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
        assertEquals(1, layout.lineCount());
        assertEquals(value, layout.fragment(0).content());
        assertEquals(0, layout.fragment(0).start());
        assertEquals(value.length(), layout.fragment(0).end());
        double width = Text.measureLine(Text.of(input), value);
        assertEquals(width, input.measureControlScrollContent().width(), 0.001);
        assertEquals(width, layout.caretX(0, value.length()), 0.001);
        for (int offset = 1; offset <= value.length(); offset++) {
            assertTrue(layout.caretX(0, offset) > layout.caretX(0, offset - 1));
            assertEquals(offset, layout.offsetAt(0, layout.caretX(0, offset)));
        }
        assertSame(layout, input.controlTextLayout());
    }

    @Test
    void singleLineDropsHardBreaksWithoutCollapsingAdjacentSpaces() {
        var document = TestDocumentFactory.createDocument();
        var input = new Input(document);
        document.body.appendChild(input);
        input.setAttribute("value", "a \r\n b");
        assertEquals("a  b", input.controlTextLayout().fragment(0).content());
        input.setValue("a\rb\nc");
        assertEquals("abc", input.getValue());
        assertEquals("abc", input.controlTextLayout().fragment(0).content());

        input.setType("hidden");
        input.setValue("a\rb\nc");
        assertEquals("a\rb\nc", input.getValue());
    }

    @Test
    void passwordHitTestingUsesTheCenteredMaskWithoutChangingTheValue() {
        var document = TestDocumentFactory.createDocument();
        var input = new Input(document);
        input.setType("password");
        input.setAttribute("style", "box-sizing:content-box;width:180px;height:40px;"
                + "line-height:20px;text-align:center;padding:3px 7px;");
        input.setValue("WiWi");
        document.body.appendChild(input);
        document.tickFrame();

        var layout = input.controlTextLayout();
        var fragment = layout.fragment(0);
        assertEquals("****", fragment.content());
        assertEquals((180 - fragment.bounds().width()) / 2, fragment.bounds().x(), 0.001);
        assertEquals(10, fragment.bounds().y(), 0.001);
        assertEquals(20, fragment.bounds().height(), 0.001);
        var box = Box.of(input);
        input.locateCursor(box.offset("left") + layout.caretX(0, 2), box.offset("top") + 20);
        assertEquals(2, input.getCursor());
        input.moveCursorToEnd(true);
        assertEquals("Wi", input.getSelectedText());
        assertEquals("WiWi", input.getValue());
    }

    @Test
    void wrappedPlaceholderKeepsTheEmptyValueOnOneLine() {
        var document = TestDocumentFactory.createDocument();
        var area = new TextArea(document);
        area.setAttribute("style", "width:60px;height:40px;line-height:20px;word-break:break-all;");
        area.setAttribute("placeholder", "abcdefghijklmnopqrstuvwxyz");
        document.body.appendChild(area);
        document.tickFrame();

        var value = area.controlTextLayout();
        var hint = area.placeholderLayout();
        assertTrue(hint.lineCount() >= 3);
        assertEquals(20, hint.fragment(1).bounds().y(), 0.001);
        assertSame(value, area.controlTextLayout());
        assertEquals(1, value.lineCount());
        assertEquals(20, area.measureControlScrollContent().height(), 0.001);
        var box = Box.of(area);
        area.locateCursor(box.offset("left") + 30, box.offset("top") + 30);
        assertEquals(0, area.getCursor());
        assertEquals(0, area.getScrollTop(), 0.001);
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
            assertEquals(2, layout.lineCount());
            assertEquals(0, layout.fragment(0).start());
            assertEquals(2, layout.fragment(1).start());
            var box = Box.of(control);
            double x = box.getBorderLeft() + box.getPaddingLeft() + layout.fragment(1).bounds().x();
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
        assertEquals(3, layout.lineCount());
        assertEquals("first", layout.fragment(0).content());
        assertEquals("second", layout.fragment(1).content());
        assertEquals("", layout.fragment(2).content());
        assertEquals(0, layout.fragment(0).start());
        assertEquals(6, layout.fragment(1).start());
        assertEquals(13, layout.fragment(2).start());
        assertEquals(4, layout.fragment(0).bounds().x(), 0.001);
        assertEquals(0, layout.fragment(1).bounds().x(), 0.001);
        Text paint = AbstractText.controlTextRun(Text.of(area), layout.content());
        assertEquals(4, paint.textIndent, 0.001);
        paint.content = "ond";
        assertEquals(area.getValue(), Text.of(area).content);
        assertSame(layout, area.controlTextLayout());

        var input = new Input(document);
        document.body.appendChild(input);
        input.setAttribute("placeholder", "hint");
        var empty = input.controlTextLayout();
        var placeholder = input.placeholderLayout();
        assertEquals("hint", placeholder.fragment(0).content());
        assertSame(placeholder, input.placeholderLayout());
        assertSame(empty, input.controlTextLayout());
        assertEquals("", empty.fragment(0).content());
        assertEquals("", Text.of(input).content);
        assertEquals(0, input.measureControlScrollContent().width(), 0.001);
    }
}
