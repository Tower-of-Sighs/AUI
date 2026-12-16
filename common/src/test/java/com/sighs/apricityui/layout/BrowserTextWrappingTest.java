package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.style.Text;
import com.sighs.apricityui.webapi.TestDocumentFactory;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class BrowserTextWrappingTest {
    private static final String HTML = """
            <div style="width:40px;font-family:Courier New,monospace;font-size:16px;line-height:20px">
                <div id="normal">aaaaaaaaaa</div>
                <div id="break-word" style="overflow-wrap:break-word">aaaaaaaaaa</div>
                <div id="word-wrap" style="word-wrap:break-word">aaaaaaaaaa</div>
                <div id="anywhere" style="overflow-wrap:anywhere">aaaaaaaaaa</div>
                <div id="break-all" style="word-break:break-all">aaaaaaaaaa</div>
                <div id="nowrap" style="overflow-wrap:anywhere;white-space:nowrap">aaaaaaaaaa</div>
                <div style="width:32px" id="cjk-box">
                    <div id="cjk">你好世界</div>
                    <div id="keep-all" style="word-break:keep-all">你好世界</div>
                    <div id="closing-mark">你好，世界</div>
                    <div id="opening-mark">你好（世界</div>
                </div>
            </div>
            """;

    private static Document layout() {
        Document document = TestDocumentFactory.createDocument();
        document.body.appendChild(document.createHTML(HTML));
        document.commitPendingStyleRecalcForRender();
        // Edge used 16px per ideograph. Keep two glyphs per line with the local fallback font too.
        double pair = Text.measureLine(Text.of(document.getElementById("cjk")), "你好");
        document.getElementById("cjk-box").setInlineStyleProperty("width", (pair + 0.01) + "px");
        document.commitPendingStyleRecalcForRender();
        document.commitRenderState();
        LayoutCommit.commit(document);
        return document;
    }

    // Edge 155.0.4283.62. Range.getBoundingClientRect() identifies the first character
    // on each line. Express min-content in glyphs because Edge and Java use different fonts.
    @Test
    void lineStartsAndMinimumWidthsMatchEdge() {
        Document document = layout();
        check(document, "normal", false, 10);
        check(document, "break-word", true, 10);
        check(document, "word-wrap", true, 10);
        check(document, "anywhere", true, 1);
        check(document, "break-all", true, 1);
        check(document, "nowrap", false, 10);
    }

    @Test
    void cjkBreaksAndPunctuationMatchEdge() {
        Document document = layout();
        checkCjk(document, "cjk", "你", new int[]{0, 2}, "你好", "世界");
        checkCjk(document, "keep-all", "你好世界", new int[]{0}, "你好世界");
        checkCjk(document, "closing-mark", "好，", new int[]{0, 1, 3}, "你", "好，", "世界");
        checkCjk(document, "opening-mark", "（世", new int[]{0, 2, 4}, "你好", "（世", "界");
    }

    private static void checkCjk(Document document, String id, String minimum, int[] starts, String... lines) {
        Element element = document.getElementById(id);
        var result = AuiLayoutBridge.tree(element).getWrappedText(AuiLayoutBridge.node(element));
        assertEquals(List.of(lines), result.lines(), id);
        assertArrayEquals(starts, result.starts(), id);
        assertEquals(20 * lines.length, Size.of(element).height(), 0.01, id);
        assertEquals(Text.measureLine(Text.of(element), minimum), Size.minContent(element).width(), 0.01, id);
    }

    private static void check(Document document, String id, boolean wraps, int minimumGlyphs) {
        Element element = document.getElementById(id);
        var result = AuiLayoutBridge.tree(element).getWrappedText(AuiLayoutBridge.node(element));
        assertEquals(wraps ? List.of("aaaa", "aaaa", "aa") : List.of("aaaaaaaaaa"), result.lines(), id);
        assertArrayEquals(wraps ? new int[]{0, 4, 8} : new int[]{0}, result.starts(), id);
        assertEquals(wraps ? 60 : 20, Size.of(element).height(), 0.01, id);
        assertEquals(!wraps, result.width() > Size.of(element).width(), id);
        double advance = Text.measureLine(Text.of(element), "a");
        assertEquals(minimumGlyphs * advance, Size.minContent(element).width(), 0.01, id);
    }

    @Test
    void standaloneAndBoundTreesAgreeWithTheSameFontAndWidth() {
        Element element = layout().getElementById("anywhere");
        Text text = Text.of(element);
        var bound = AuiLayoutBridge.tree(element).getWrappedText(AuiLayoutBridge.node(element));
        LayoutTree<String> tree = new LayoutTree<>();
        var root = tree.createNode(text.content);
        tree.setInlineContentProvider(root, value -> new TestGlyphs(text, value));
        tree.compute(root, LayoutConstraints.width(Size.of(element).width()), LayoutEnvironment.of(800, 600));
        var standalone = tree.getWrappedText(root);
        assertEquals(bound.lines(), standalone.lines());
        assertArrayEquals(bound.starts(), standalone.starts());
        assertEquals(bound.width(), standalone.width(), 0.01);
        assertEquals(Size.of(element).height(), tree.getLayout(root).contentBox().height(), 0.01);
        assertEquals(Size.minContent(element).width(), tree.minContent(root).width(), 0.01);
    }

    private static final class TestGlyphs extends InlineContent {
        private final Text font;

        TestGlyphs(Text font, String value) {
            super(value, font.lineHeight, WhiteSpace.NORMAL);
            this.font = font;
            overflowWrap = OverflowWrap.ANYWHERE;
        }

        @Override public double width(String line) { return Text.measureLine(font, line); }
        @Override public double baseline() { return Text.baselineOffset(font); }
        @Override public InlineContent run(String value) { return new TestGlyphs(font, value); }
    }
}
