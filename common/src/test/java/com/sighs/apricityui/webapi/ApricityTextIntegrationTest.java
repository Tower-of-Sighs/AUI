package com.sighs.apricityui.webapi;

import com.sighs.apricityui.behavior.richtext.RichTextNavigation;
import com.sighs.apricitytext.api.Caret;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.WrapStyle;
import com.sighs.apricityui.behavior.SelectionUnits;
import com.sighs.apricityui.behavior.richtext.RichTextEditing;
import com.sighs.apricityui.element.Input;
import com.sighs.apricityui.element.RichText;
import com.sighs.apricityui.element.TextArea;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricityui.resource.Font;
import com.sighs.apricityui.style.AuiTextLayout;
import com.sighs.apricityui.style.Text;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ApricityTextIntegrationTest {
    private final Document document = TestDocumentFactory.createDocument();

    private <E extends Element> E attach(E element, String style) {
        document.body.setAttribute("style", "width:800px;height:600px;");
        element.setAttribute("style", "padding:0;border:0;font-size:16px;line-height:20px;" + style);
        document.body.appendChild(element);
        return element;
    }

    private LayoutResult layout(Element element) {
        return Text.layout(element, Text.of(element));
    }

    @Test
    @SuppressWarnings("deprecation")
    void compatibilityEntryPointsUseTheSameGeometryAfterFontAndWidthChanges() {
        Element p = attach(document.createElement("div"), "width:36px;overflow-wrap:break-word;");
        p.innerText = "ab👩‍💻cd12345678";
        var face = Text.of(p);
        var before = Text.wrap(p, face);
        assertSame(layout(p), before.result());
        assertEquals(before.lines(), AuiTextLayout.renderedLines(before.result()));
        var wider = Text.wrap(face, 250);
        assertSame(before.result().prepared(), wider.result().prepared());
        assertSame(before.result(), Text.wrapCached(p, face).result());
        assertEquals(before.result().prepared().minimum().width(), Text.minContentWidth(face), .01);
        face.fontSize *= 2;
        var changed = Text.wrap(face, 250);
        assertNotSame(wider.result().prepared(), changed.result().prepared());
        assertTrue(changed.result().prepared().natural().width() > wider.result().prepared().natural().width());
        Font.prepareReload();
        assertNotSame(changed.result().prepared(), Text.wrap(face, 250).result().prepared());
    }

    @Test
    void authorControlsLongWordsIncludingAliasAndNowrap() {
        Element p = attach(document.createElement("p"), "width:15px;");
        p.innerText = "abcdefghij";
        assertEquals(1, layout(p).lines().size());
        p.setAttribute("style", "width:15px; overflow-wrap:normal; word-wrap:break-word;");
        var wrapped = layout(p);
        assertTrue(wrapped.lines().size() > 1);
        p.setAttribute("style", "width:15px; word-wrap:normal; overflow-wrap:anywhere;");
        var anywhere = layout(p);
        assertTrue(anywhere.prepared().minimum().width() < wrapped.prepared().minimum().width());
        p.setAttribute("style", "width:15px; word-wrap:anywhere; white-space:nowrap;");
        assertEquals(1, layout(p).lines().size());
    }

    @Test
    void inlineStyleAndBackgroundDoNotBreakAnIdentifier() {
        Element p = attach(document.createElement("p"), "width:36px;");
        p.appendChild(document.createTextNode("aa "));
        Element span = document.createElement("span");
        span.appendChild(document.createTextNode("1234"));
        p.appendChild(span);
        p.appendChild(document.createTextNode("5678"));
        var before = TextFlowGeometry.of(p).runs().get(0).result();
        assertEquals(List.of("aa", "12345678"), AuiTextLayout.renderedLines(before));
        span.setAttribute("style", "background:red;opacity:.5;color:blue;");
        var after = TextFlowGeometry.of(p).runs().get(0).result();
        assertSame(before, after);
        assertEquals("aa 12345678", SelectionUnits.flattenedSelectableText(p));
    }

    @Test
    void repeatedWordsAndCollapsedSpaceKeepSourceOffsets() {
        Element p = attach(document.createElement("p"), "width:20px;");
        p.appendChild(document.createTextNode("abc   abc  abc"));
        var lines = TextFlowGeometry.of(p).leaf();
        assertEquals(List.of(0, 4, 8), lines.stream().map(TextFlowGeometry.LeafLine::start).toList());
        assertEquals("abc  abc", SelectionUnits.rawRangeForNormalizedRange(p, 4, 11));
    }

    @Test
    void maskedEditingNeverExposesTheSecretToAT() {
        var input = attach(new Input(document), "width:80px;");
        input.setAttribute("type", "password");
        String emoji = "👩🏽‍💻";
        String value = "a" + emoji + "b";
        input.setValue(value);
        input.setSelectionRange(1, 1);
        var masked = input.controlLayout();
        assertEquals("*".repeat(value.length()), masked.prepared().paragraph().text());
        assertEquals(masked.prepared().paragraph().text(), Text.of(input).content);
        assertFalse(masked.prepared().boundaries().edits().contains(2));
        assertEquals(masked.caretRect(new Caret(1 + emoji.length())), masked.caretRect(new Caret(2)));
        input.moveCursor(1);
        assertEquals(value.length() - 1, input.getCursor());
        assertTrue(input.deleteBackward());
        assertEquals("ab", input.getValue());
        assertTrue(input.undo());
        assertEquals(value, input.getValue());
    }

    @Test
    void editLimitsAndDeletionRespectWholeCharacters() {
        var input = attach(new Input(document), "width:100px;");
        input.setAttribute("maxlength", "2");
        input.insertText("a😀");
        assertEquals("a", input.getValue());
        input.setValue("e\u0301🇨🇳");
        input.setSelectionRange(0, 0);
        assertTrue(input.deleteForward());
        assertEquals("🇨🇳", input.getValue());
        input.setRangeText("x", 1, 3, "end");
        assertEquals("x", input.getValue());
    }

    @Test
    void multilineHintIsSeparateAndSoftWrapRetainsAffinity() {
        var input = attach(new Area(document), "width:30px;height:60px;");
        input.setAttribute("placeholder", "first\nsecond");
        assertTrue(input.placeholderLayout().lines().size() >= 2);
        assertEquals(1, input.controlLayout().lines().size());
        input.setValue("abcdefghij\n");
        var layout = input.controlLayout();
        assertTrue(layout.lines().size() >= 3);
        var first = layout.lines().get(0);
        assertEquals(first.visibleEnd(), first.nextStart());
        input.click(first.width(), first.height() * .5);
        assertEquals(first.visibleEnd(), input.getCursor());
        assertEquals(Caret.Affinity.UPSTREAM, input.position().affinity());
        input.moveCursorToHome(false);
        assertEquals(0, input.getCursor());
        assertEquals(input.getValue().length(), layout.lines().get(layout.lines().size() - 1).start());
        input.setAttribute("style", "width:30px;overflow-wrap:normal;");
        assertEquals(2, input.controlLayout().lines().size());
    }

    private static final class Area extends TextArea {
        Area(Document document) { super(document); }
        void click(double x, double y) { locateCursor(x, y); }
        Caret position() { return caret(); }
    }

    @Test
    void richTextDeletionCrossesStyleBoundaries() {
        RichText rich = (RichText) document.createHTML("<div contenteditable>a<b>👩</b>‍💻b</div>");
        attach(rich, "width:100px;");
        var selection = document.getRichTextSelection();
        selection.setCollapsed(rich, 1);
        selection.moveRight(false);
        assertEquals(6, selection.getAnchorOffset());
        assertTrue(RichTextEditing.deleteBackward(rich));
        assertEquals("ab", SelectionUnits.flattenedSelectableText(rich));
    }

    @Test
    void scrollSelectionResizeAndFontReloadUseCurrentGeometry() {
        var area = attach(new TextArea(document), "width:40px;height:40px;");
        area.setValue("abcdefghij".repeat(12));
        var before = area.controlLayout();
        area.setSelectionRange(2, 90);
        area.measureControlScrollContent();
        assertSame(before, area.controlLayout());
        var selected = area.getSelectedText();
        area.setAttribute("style", "width:100px;height:40px;");
        var wider = area.controlLayout();
        assertTrue(wider.lines().size() < before.lines().size());
        assertEquals(selected, area.getSelectedText());
        Font.prepareReload();
        var reload = area.controlLayout();
        assertNotSame(wider.prepared(), reload.prepared());
        assertEquals(Font.getMetricsRevision(), reload.prepared().fontRevision());
        assertEquals(WrapStyle.OverflowWrap.BREAK_WORD, AuiTextLayout.wrap(Text.of(area)).overflowWrap());
    }

    @Test
    void richTextUsesTheClickedLineAndKeepsTheLastCaretAtTheEnd() {
        RichText rich = (RichText) document.createHTML("<div contenteditable>abcd<b>efghij</b></div>");
        attach(rich, "width:30px;");
        var lines = RichTextNavigation.linesOf(rich);
        assertTrue(lines.size() > 1);
        assertEquals(lines.get(0).endNorm(), lines.get(1).startNorm());
        var selection = document.getRichTextSelection();
        selection.setCollapsed(rich, lines.get(1).startNorm());
        selection.moveToHome(false);
        assertEquals(lines.get(1).startNorm(), selection.getAnchorOffset());
        selection.moveUp(false);
        assertEquals(0, selection.getAnchorOffset());
        selection.moveToEnd(false);
        assertEquals(lines.get(0).endNorm(), selection.getAnchorOffset());
        assertEquals(Caret.Affinity.UPSTREAM, selection.affinity());
        selection.setCollapsed(rich, 10);
        selection.moveRight(false);
        assertEquals(10, selection.getAnchorOffset());
    }

    // The client WPT runner can consume the same fixture with the active game font.
    private static final String CLIENT_CASE = """
            <div style="width:160px;font-size:16px;line-height:20px">
              <div id="plain" style="width:36px">abcdefghij</div>
              <div id="wrap" style="width:36px;overflow-wrap:break-word">abcdefghij</div>
              <div id="one" style="width:36px">aa 12345678</div>
              <div id="two" style="width:36px">aa <span style="color:red;opacity:.5;background-color:blue">1234</span>5678</div>
              <div id="clamp" style="width:36px;overflow-wrap:anywhere;line-clamp:2;overflow:hidden;text-overflow:ellipsis">abcdefghijabcdefghij</div>
            </div>
            """;

    @Test
    void paragraphHeightDependsOnBreakPolicyAndClampButNotPaint() {
        Element parent = document.createHTML(CLIENT_CASE);
        document.body.appendChild(parent);
        double plain = parent.querySelector("#plain").getBoundingClientRect().height;
        assertEquals(20, plain, .01);
        assertTrue(parent.querySelector("#wrap").getBoundingClientRect().height > plain);
        assertEquals(parent.querySelector("#one").getBoundingClientRect().height,
                parent.querySelector("#two").getBoundingClientRect().height, .01);
        assertEquals(40, parent.querySelector("#clamp").getBoundingClientRect().height, .01);
    }

    @Test
    void directItemsAreReflowedAtTheirFinalWidths() {
        for (String display : List.of("flex", "grid")) {
            var element = attach(document.createElement("div"),
                    "display:" + display + ";width:36px;grid-template-columns:36px;overflow-wrap:anywhere;");
            element.appendChild(document.createTextNode("abcdefghij"));
            var geometry = TextFlowGeometry.of(element);
            assertTrue(geometry.directLines().size() > 1, display);
            assertTrue(geometry.directLines().stream().allMatch(line -> line.width() <= 36.01), display);
        }
    }
}
