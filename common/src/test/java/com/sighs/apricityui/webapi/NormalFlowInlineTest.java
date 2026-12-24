package com.sighs.apricityui.webapi;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.dom.TextNode;
import com.sighs.apricityui.layout.Layout;
import com.sighs.apricityui.layout.NormalFlow;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricityui.parser.CSS;
import com.sighs.apricityui.parser.HTML;
import com.sighs.apricityui.style.Text;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NormalFlowInlineTest {
    @Test
    void rtlCenteredFlexItemsMatchTheInlineBlockReference() {
        Document document = TestDocumentFactory.createDocument();
        for (String layout : List.of("display:flex;justify-content:center", "display:block;text-align:center")) {
            Element row = HTML.createElement(document, "<div style='width:200px;direction:rtl;" + layout + "'>"
                    + "<span style='display:inline-block;width:10px;height:20px'></span>"
                    + "<span style='display:inline-block;width:50px;height:20px'></span></div>");
            document.body.appendChild(row);
            assertEquals(120, Position.getOffset(row.children.get(0)).x, .001, layout);
            assertEquals(70, Position.getOffset(row.children.get(1)).x, .001, layout);
        }
    }

    @Test
    void paintOnlyChangesKeepTheSameLinesBaselinesAndSuffix() {
        var plain = paragraphGeometry("");
        for (String paint : List.of("background-color: red", "opacity: .6", "box-shadow: 1px 2px 3px black",
                "background-image: linear-gradient(red, blue)", "filter: blur(1px)", "z-index: 2")) {
            assertEquals(plain, paragraphGeometry(paint), paint);
        }
    }

    private static List<Object> paragraphGeometry(String paint) {
        Document document = TestDocumentFactory.createDocument();
        Element parent = HTML.createElement(document, "<div style='width:72px;font-size:12px;line-height:16px'>"
                + "aa <span style='display:inline;" + paint + "'>abc def ghi jkl</span>"
                + "<span style='display:inline'>z</span></div>");
        document.body.appendChild(parent);
        var offset = Position.getOffset(parent.children.get(1));
        var lines = TextFlowGeometry.of(parent).lines();
        assertTrue(lines.size() > 1);
        return List.of(offset.x, offset.y, lines.stream().map(line -> List.of(
                line.x(), line.y(), line.width(), line.height(), line.baseline(),
                line.fragments().stream().map(f -> List.of(f.content(), f.x(), f.y(), f.width(), f.height(),
                        f.baseline(), f.start(), f.end(), f.atomic())).toList())).toList());
    }

    @Test
    void selectionUsesTheRunOffsetsAcrossRepeatedTextAndAnEmptyLine() {
        Document document = TestDocumentFactory.createDocument();
        Element parent = new Element(document, "div");
        document.body.appendChild(parent);
        Element span = new Element(document, "span");
        span.setAttribute("style", "display: inline; white-space: pre-wrap;");
        span.appendChild(new TextNode(document, "ab\n\nab"));
        parent.appendChild(span);
        var fragments = textFragments(parent);
        assertEquals(List.of("ab", "", "ab"), fragments.stream().map(TextFlowGeometry.Fragment::content).toList());
        assertEquals(List.of(0, 3, 4), fragments.stream().map(TextFlowGeometry.Fragment::start).toList());
        assertEquals(List.of(3, 4, 6), fragments.stream().map(TextFlowGeometry.Fragment::end).toList());
    }

    @Test
    void inlineElementTextWrapsAcrossLinesInsideNormalFlow() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");

        Element parent = new Element(document, "div");
        parent.setAttribute("style", "width: 36px;");
        document.body.appendChild(parent);

        Element span = new Element(document, "span");
        span.setAttribute("style", "display: inline;");
        span.appendChild(new TextNode(document, "abcd"));
        parent.appendChild(span);

        Element tail = new Element(document, "span");
        tail.setAttribute("style", "display: inline;");
        tail.appendChild(new TextNode(document, "z"));
        parent.appendChild(tail);

        assertTrue(Position.getOffset(tail).y > 0);
    }

    @Test
    void mixedInlineDescendantsAdvanceFollowingInlineSiblingAfterWrappedText() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");

        Element parent = new Element(document, "div");
        parent.setAttribute("style", "width: 36px;");
        document.body.appendChild(parent);

        parent.appendChild(new TextNode(document, "ab"));

        Element span = new Element(document, "span");
        span.setAttribute("style", "display: inline;");
        span.appendChild(new TextNode(document, "cd"));
        parent.appendChild(span);

        Element tail = new Element(document, "span");
        tail.setAttribute("style", "display: inline;");
        tail.appendChild(new TextNode(document, "ef"));
        parent.appendChild(tail);

        Position tailOffset = Position.getOffset(tail);
        assertTrue(tailOffset.y > 0);
        assertTrue(tailOffset.x >= 0);
    }

    @Test
    void nestedInlineDescendantsWrapRecursivelyAcrossLines() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");

        Element parent = new Element(document, "div");
        parent.setAttribute("style", "width: 36px;");
        document.body.appendChild(parent);

        Element outer = new Element(document, "span");
        outer.setAttribute("style", "display: inline;");
        Element inner = new Element(document, "span");
        inner.setAttribute("style", "display: inline; font-weight: bold;");
        inner.appendChild(new TextNode(document, "abcd"));
        outer.appendChild(inner);
        parent.appendChild(outer);

        Element tail = new Element(document, "span");
        tail.setAttribute("style", "display: inline;");
        tail.appendChild(new TextNode(document, "yz"));
        parent.appendChild(tail);

        assertTrue(Position.getOffset(tail).y > 0);
    }

    @Test
    void nestedStyleOnlyInlineWrappersArePaintedOnlyByTheirBlockAncestor() throws Exception {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");
        Path globalStyle = Path.of("../../common/src/main/resources/assets/apricityui/apricity/global.css");
        CSS.readCSS(Files.readString(globalStyle), document.CSSCache, globalStyle.toString());
        document.rebuildSelectorIndex();

        Element paragraph = new Element(document, "p");
        document.body.appendChild(paragraph);

        Element underline = new Element(document, "u");
        Element strong = new Element(document, "strong");
        strong.appendChild(new TextNode(document, "Ctrl/B"));
        underline.appendChild(strong);
        paragraph.appendChild(underline);

        List<TextFlowGeometry.Fragment> runs = textFragments(paragraph);
        assertEquals(1, runs.size());
        assertEquals("Ctrl/B", runs.get(0).text().content);
        assertEquals(strong, runs.get(0).owner());
        assertTrue(runs.get(0).text().isBold());
        assertTrue(runs.get(0).text().isUnderlined());
        assertTrue(NormalFlow.isInlineTextPaintedByAncestor(underline),
                "the outer underline wrapper must not repaint its nested text run");
        assertTrue(NormalFlow.isInlineTextPaintedByAncestor(strong),
                "the innermost style wrapper must not repaint its text run");
    }

    @Test
    void fragmentedInlineTextRunsUseOwningDescendantStyle() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");

        Element parent = new Element(document, "div");
        parent.setAttribute("style", "width: 72px; color: #ffffff;");
        document.body.appendChild(parent);

        Element outer = new Element(document, "span");
        outer.setAttribute("style", "display: inline; color: #ffdca5;");
        outer.appendChild(new TextNode(document, "outer "));
        Element inner = new Element(document, "span");
        inner.setAttribute("style", "display: inline; color: #a8e7ff; background-color: rgba(26, 76, 105, 0.52);");
        inner.appendChild(new TextNode(document, "nested-inline-fragment-should-wrap-across-lines"));
        outer.appendChild(inner);
        parent.appendChild(outer);

        boolean sawOuter = false;
        for (TextFlowGeometry.Fragment run : textFragments(parent)) {
            if (run.owner() == outer) {
                sawOuter = true;
                assertEquals(Text.getFontColor(outer), run.text().color.getValue());
            }
        }

        assertTrue(sawOuter, () -> TextFlowGeometry.of(parent).lines().toString());
        List<TextFlowGeometry.Fragment> innerRuns = textFragments(inner);
        assertFalse(innerRuns.isEmpty());
        for (var run : innerRuns) {
            assertSame(inner, run.owner());
            assertEquals(Text.getFontColor(inner), run.text().color.getValue());
        }
        assertTrue(TextFlowGeometry.of(inner).lines().size() > 1, innerRuns::toString);
        assertFalse(NormalFlow.isInlineTextPaintedByAncestor(inner));
    }

    @Test
    void inlineInnerTextElementsFragmentLikeTextNodeChildren() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");

        Element parent = new Element(document, "div");
        parent.setAttribute("style", "width: 72px;");
        document.body.appendChild(parent);

        Element prefix = new Element(document, "span");
        prefix.setAttribute("style", "display: inline; background-color: rgba(132, 83, 24, 0.72);");
        prefix.innerText = "prefix";
        Element outer = new Element(document, "span");
        outer.setAttribute("style", "display: inline;");
        outer.innerText = "outer";
        Element inner = new Element(document, "span");
        inner.setAttribute("style", "display: inline;");
        inner.innerText = "nested-inline-fragment-should-wrap-across-lines";
        outer.appendChild(inner);
        Element tail = new Element(document, "span");
        tail.setAttribute("style", "display: inline; background-color: rgba(33, 93, 125, 0.76);");
        tail.innerText = "tail";
        parent.appendChild(prefix);
        parent.appendChild(outer);
        parent.appendChild(tail);

        assertFalse(NormalFlow.isInlineTextPaintedByAncestor(prefix));
        assertFalse(NormalFlow.isInlineTextPaintedByAncestor(tail));
        assertTrue(Position.getOffset(tail).y > 0);
        assertTrue(Size.of(tail).width() < 72);
        for (Element label : List.of(prefix, tail)) {
            // These were previously atomic and the loop saw neither label. An unbreakable
            // word may exceed 72px, but decorating it must not change its measured width.
            var runs = textFragments(parent).stream().filter(run -> run.owner() == label).toList();
            assertEquals(1, runs.size());
            var run = runs.get(0);
            assertEquals(label.innerText, run.content());
            assertEquals(Text.measureLine(run.text(), run.content()), run.width(), .001);
            assertEquals(run.width(), Size.of(label).width(), .001);
            assertSame(run.advances(), textFragments(label).get(0).advances());
        }
    }

    @Test
    void inlineWrapperSharesTheParentLineWhileItsInlineBlockStaysAtomic() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");

        Element parent = new Element(document, "div");
        parent.setAttribute("style", "width: 36px;");
        document.body.appendChild(parent);

        Element outer = new Element(document, "span");
        outer.setAttribute("style", "display: inline;");
        Element atomicChild = new Element(document, "span");
        atomicChild.setAttribute("style", "display: inline-block; vertical-align: top; width: 40px; height: 10px;");
        outer.appendChild(atomicChild);
        parent.appendChild(outer);

        Element tail = new Element(document, "span");
        tail.setAttribute("style", "display: inline-block; vertical-align: top; width: 4px; height: 10px;");
        parent.appendChild(tail);

        var lines = TextFlowGeometry.of(parent).lines();
        assertEquals(2, lines.size());
        assertTrue(NormalFlow.isFragmentedInline(outer));
        var child = lines.get(0).fragments().get(0);
        assertTrue(child.atomic());
        assertSame(atomicChild, child.owner());
        assertEquals(40, child.width(), .001);
        var object = lines.get(1).fragments().get(0);
        assertTrue(object.atomic());
        assertEquals(tail, object.owner());
        assertEquals(Position.getOffset(tail).y, object.y(), .001);
        assertEquals(0, Position.getOffset(outer).x);
        assertTrue(Position.getOffset(tail).y > 10,
                "the atomic inline child must force the following item onto a later line");
    }

    @Test
    void positionedInlineTextPaintsInItsOwnStackingLayer() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");

        Element parent = new Element(document, "button");
        parent.setAttribute("style", "display: block; width: 120px;");
        document.body.appendChild(parent);

        Element label = new Element(document, "span");
        label.setAttribute("style", "display: inline; position: relative; z-index: 1;");
        label.appendChild(new TextNode(document, "COPY"));
        parent.appendChild(label);

        assertFalse(NormalFlow.isInlineTextPaintedByAncestor(label));
        assertEquals(0, textFragments(parent).stream()
                .filter(run -> run.owner() == label)
                .count());
        assertEquals(1, textFragments(label).stream()
                .filter(run -> run.owner() == label)
                .count());
        assertTrue(Size.box(label).width() > 0);
    }

    @Test
    void nowrapKeepsMultipleInlineFragmentsOnOneLine() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");

        Element content = new Element(document, "span");
        content.setAttribute("style", "display: block; width: 72px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;");
        document.body.appendChild(content);

        Element tag = new Element(document, "span");
        tag.appendChild(new TextNode(document, "<div"));
        Element name = new Element(document, "span");
        name.appendChild(new TextNode(document, " class="));
        Element value = new Element(document, "span");
        value.appendChild(new TextNode(document, "\"cursor-layer cursor-normal\">"));
        content.appendChild(tag);
        content.appendChild(name);
        content.appendChild(value);

        assertEquals(0, Position.getOffset(tag).y);
        assertEquals(0, Position.getOffset(name).y);
        assertEquals(0, Position.getOffset(value).y);
        assertEquals(1, TextFlowGeometry.of(content).lines().size());
    }

    @Test
    void blockSiblingStartsAfterWrappedInlineContentHeight() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");

        Element parent = new Element(document, "div");
        parent.setAttribute("style", "width: 36px;");
        document.body.appendChild(parent);

        Element span = new Element(document, "span");
        span.setAttribute("style", "display: inline;");
        span.appendChild(new TextNode(document, "abcd"));
        parent.appendChild(span);

        Element block = new Element(document, "div");
        block.setAttribute("style", "width: 10px; height: 8px;");
        parent.appendChild(block);

        assertTrue(Position.getOffset(block).y > 0);
        assertTrue(Layout.computeContentSize(parent).height() >= Position.getOffset(block).y + Size.box(block).height());
    }

    @Test
    void whitespaceTextBetweenInlineBlocksCollapsesToOneSpaceGap() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");

        // 对照组：无空白节点，两个 inline-block 紧贴。
        Element tight = new Element(document, "div");
        tight.setAttribute("style", "width: 200px;");
        document.body.appendChild(tight);
        Element tightA = inlineBlock(document);
        Element tightB = inlineBlock(document);
        tight.appendChild(tightA);
        tight.appendChild(tightB);

        // 实验组：中间夹换行+缩进的纯空白文本节点，浏览器折叠成一个空格。
        Element gapped = new Element(document, "div");
        gapped.setAttribute("style", "width: 200px;");
        document.body.appendChild(gapped);
        Element gapA = inlineBlock(document);
        gapped.appendChild(gapA);
        gapped.appendChild(new TextNode(document, "\n    "));
        Element gapB = inlineBlock(document);
        gapped.appendChild(gapB);
        gapped.appendChild(new TextNode(document, "\n"));

        double tightX = Position.getOffset(tightB).x;
        double gapX = Position.getOffset(gapB).x;
        assertTrue(gapX > tightX,
                "whitespace between inline-level boxes must collapse to a rendered space");

        // 中间的空白产生一个空格 run；容器尾部的换行被边界规则移除，不产生 run。
        List<TextFlowGeometry.Fragment> runs = textFragments(gapped);
        assertEquals(1, runs.size());
        assertEquals(" ", runs.get(0).text().content);
    }

    @Test
    void boundaryWhitespaceTextNodesRenderNothing() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");

        // 容器首尾的纯空白被移除：首个 inline-block 仍在行首，且不产生任何文本 run。
        Element parent = new Element(document, "div");
        parent.setAttribute("style", "width: 200px;");
        document.body.appendChild(parent);
        parent.appendChild(new TextNode(document, "\n  "));
        Element first = inlineBlock(document);
        parent.appendChild(first);
        parent.appendChild(new TextNode(document, "\n  "));
        assertEquals(0, Position.getOffset(first).x);
        assertTrue(textFragments(parent).isEmpty());

        // 块级兄弟之间的空白不会挤出新行。
        Element blocks = new Element(document, "div");
        blocks.setAttribute("style", "width: 200px;");
        document.body.appendChild(blocks);
        Element tightBlocks = new Element(document, "div");
        tightBlocks.setAttribute("style", "width: 200px;");
        document.body.appendChild(tightBlocks);

        Element b1 = block(document);
        blocks.appendChild(b1);
        blocks.appendChild(new TextNode(document, "\n    "));
        Element b2 = block(document);
        blocks.appendChild(b2);

        Element c1 = block(document);
        tightBlocks.appendChild(c1);
        Element c2 = block(document);
        tightBlocks.appendChild(c2);

        assertEquals(Position.getOffset(c2).y - Position.getOffset(c1).y,
                Position.getOffset(b2).y - Position.getOffset(b1).y,
                "whitespace between block-level boxes must not create a line");
    }

    @Test
    void leadingSpaceAtLineStartIsRemoved() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");

        Element parent = new Element(document, "div");
        parent.setAttribute("style", "width: 200px;");
        document.body.appendChild(parent);
        parent.appendChild(new TextNode(document, "\n   hello"));

        List<TextFlowGeometry.Fragment> runs = textFragments(parent);
        assertEquals(1, runs.size());
        assertEquals("hello", runs.get(0).text().content);
        assertEquals(0, runs.get(0).x());
    }

    @Test
    void parsedWhitespaceBetweenInlineBlocksProducesSpaceGap() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");

        // 走真实解析管线（tokenizer + buildDocument）：标签间的换行缩进
        // 必须像浏览器一样折叠成一个渲染空格。
        Element footer = HTML.createElement(document,
                "<div style=\"width: 200px;\">\n"
                        + "  <span style=\"display: inline-block; vertical-align: top; width: 10px; height: 6px;\"></span>\n"
                        + "  <span style=\"display: inline-block; vertical-align: top; width: 10px; height: 6px;\"></span>\n"
                        + "</div>");
        document.body.appendChild(footer);

        // DOM 里保留空白文本节点（与浏览器一致）。
        assertTrue(footer.childNodes.stream().anyMatch(node -> node instanceof TextNode),
                "parser must keep whitespace-only text nodes");

        Element second = footer.children.get(1);
        assertTrue(Position.getOffset(second).x > 10,
                "whitespace between inline-blocks must collapse to a rendered space");
    }

    private static List<TextFlowGeometry.Fragment> textFragments(Element element) {
        return TextFlowGeometry.of(element).lines().stream()
                .flatMap(line -> line.fragments().stream())
                .filter(fragment -> !fragment.atomic())
                .toList();
    }

    private static Element inlineBlock(Document document) {
        Element element = new Element(document, "span");
        element.setAttribute("style", "display: inline-block; vertical-align: top; width: 10px; height: 6px;");
        return element;
    }

    private static Element block(Document document) {
        Element element = new Element(document, "div");
        element.setAttribute("style", "width: 10px; height: 10px;");
        return element;
    }
}
