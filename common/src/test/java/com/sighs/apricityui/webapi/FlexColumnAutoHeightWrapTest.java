package com.sighs.apricityui.webapi;

import com.sighs.apricityui.layout.AuiLayoutBridge;
import com.sighs.apricitylayout.api.content.InlineContent.WrappedText;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;

import com.sighs.apricityui.layout.Layout;
import com.sighs.apricityui.layout.LayoutCommit;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.style.Text;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlexColumnAutoHeightWrapTest {

    private static final String CJK_MULTILINE_DESC =
            "这是一段需要在固定宽度弹性列模态框内自动折行显示的中文详细说明文本，确保多行换行后父容器固有高度不会少算最后一行。";

    @Test
    void autoHeightFlexColumnModalMatchesExactWrappedHeightAndChildPositionsOnDisplayToggle() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 640px; height: 480px; margin: 0; padding: 0;");

        Element modal = new Element(document, "div");
        modal.setAttribute("style",
                "position: fixed; left: 100px; top: 80px; width: 220px; padding: 12px; box-sizing: border-box; "
                        + "display: flex; flex-direction: column; gap: 8px;");
        document.body.appendChild(modal);

        Element title = new Element(document, "div");
        title.setAttribute("style", "font-size: 16px; line-height: 20px;");
        title.setTextContent("模态标题");
        modal.appendChild(title);

        Element desc = new Element(document, "p");
        desc.setAttribute("style", "margin: 0; font-size: 14px; line-height: 18px;");
        desc.setTextContent(CJK_MULTILINE_DESC);
        modal.appendChild(desc);

        Element hiddenNotice = new Element(document, "div");
        hiddenNotice.setAttribute("style", "display: none; font-size: 14px; line-height: 18px;");
        hiddenNotice.setTextContent(CJK_MULTILINE_DESC);
        modal.appendChild(hiddenNotice);

        document.commitPendingStyleRecalcForRender();
        document.commitRenderState();
        LayoutCommit.commit(document);

        Text descText = Text.of(desc);
        WrappedText wrapped = AuiLayoutBridge.glyphs(null, descText).wrap(196.0d);
        assertTrue(wrapped.lines().size() >= 2,
                "Precondition: CJK description must wrap into multiple lines, got " + wrapped.lines().size());

        double expectedTitleH = 20.0d;
        double expectedDescH = wrapped.lines().size() * 18.0d;
        double expectedModalBefore = 24.0d + expectedTitleH + 8.0d + expectedDescH;

        assertEquals(expectedTitleH, Size.of(title).height(), 0.5d);
        assertEquals(expectedDescH, Size.of(desc).height(), 0.5d);
        assertEquals(expectedModalBefore, Size.of(modal).height(), 0.5d);
        assertEquals(12.0d + expectedTitleH + 8.0d, Position.getOffset(desc).y, 0.5d);

        hiddenNotice.setAttribute("style", "display: block; font-size: 14px; line-height: 18px;");
        document.commitPendingStyleRecalcForRender();
        document.commitRenderState();
        LayoutCommit.commit(document);

        double expectedModalAfter = expectedModalBefore + 8.0d + expectedDescH;
        assertEquals(expectedDescH, Size.of(hiddenNotice).height(), 0.5d);
        assertEquals(expectedModalAfter, Size.of(modal).height(), 0.5d);
        assertEquals(12.0d + expectedTitleH + 8.0d + expectedDescH + 8.0d,
                Position.getOffset(hiddenNotice).y, 0.5d);
    }

    @Test
    void directTextInConstrainedColumnMatchesWrappedLayoutAndPreservesNowrapAndUnconstrainedNatural() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 640px; height: 480px; margin: 0; padding: 0;");

        Element column = new Element(document, "div");
        column.setAttribute("style",
                "display: flex; flex-direction: column; width: 120px; padding: 10px; box-sizing: border-box; "
                        + "font-size: 14px; line-height: 18px;");
        column.setTextContent(CJK_MULTILINE_DESC);
        document.body.appendChild(column);

        Element nowrapColumn = new Element(document, "div");
        nowrapColumn.setAttribute("style",
                "display: flex; flex-direction: column; width: 120px; padding: 10px; box-sizing: border-box; "
                        + "white-space: nowrap; font-size: 14px; line-height: 18px;");
        nowrapColumn.setTextContent(CJK_MULTILINE_DESC);
        document.body.appendChild(nowrapColumn);

        Element inlineColumn = new Element(document, "div");
        inlineColumn.setAttribute("style",
                "display: inline-flex; flex-direction: column; font-size: 14px; line-height: 18px;");
        inlineColumn.setTextContent(CJK_MULTILINE_DESC);
        document.body.appendChild(inlineColumn);

        document.commitPendingStyleRecalcForRender();
        document.commitRenderState();

        Layout.DirectTextLayout wrappedLayout = Layout.computeDirectTextLayouts(column).get(0);
        assertTrue(wrappedLayout.lines().size() >= 4,
                "Direct text in 100px inner column must wrap across multiple lines, got " + wrappedLayout.lines().size());
        double expectedColumnHeight = 20.0d + wrappedLayout.lines().size() * 18.0d;
        assertEquals(expectedColumnHeight, Size.of(column).height(), 0.5d);

        Layout.DirectTextLayout nowrapLayout = Layout.computeDirectTextLayouts(nowrapColumn).get(0);
        assertEquals(1, nowrapLayout.lines().size());
        assertEquals(38.0d, Size.of(nowrapColumn).height(), 0.5d);

        Size naturalInline = Size.natural(inlineColumn);
        assertTrue(naturalInline.width() > 200.0d,
                "Unconstrained natural width of inline-flex column must stay single-line max-content");
        assertEquals(18.0d, naturalInline.height(), 0.5d);
    }

    @Test
    void autoHeightColumnWithFlexWrapAndWrapReverseMeasuresWrappedChildren() {
        for (String wrapMode : new String[]{"wrap", "wrap-reverse"}) {
            Document document = TestDocumentFactory.createDocument();
            document.body.setAttribute("style", "width: 640px; height: 480px; margin: 0; padding: 0;");

            Element container = new Element(document, "div");
            container.setAttribute("style",
                    "display: flex; flex-direction: column; flex-wrap: " + wrapMode
                            + "; width: 200px; padding: 10px; box-sizing: border-box; gap: 6px;");
            document.body.appendChild(container);

            Element desc = new Element(document, "p");
            desc.setAttribute("style", "margin: 0; font-size: 14px; line-height: 18px;");
            desc.setTextContent(CJK_MULTILINE_DESC);
            container.appendChild(desc);

            Element footer = new Element(document, "div");
            footer.setAttribute("style", "height: 24px;");
            container.appendChild(footer);

            document.commitPendingStyleRecalcForRender();
            document.commitRenderState();

            WrappedText wrapped = AuiLayoutBridge.glyphs(null, Text.of(desc)).wrap(180.0d);
            double expectedDescH = wrapped.lines().size() * 18.0d;
            double expectedContainerH = 20.0d + expectedDescH + 6.0d + 24.0d;

            assertEquals(expectedDescH, Size.of(desc).height(), 0.5d, "wrapMode=" + wrapMode);
            assertEquals(expectedContainerH, Size.of(container).height(), 0.5d, "wrapMode=" + wrapMode);
            assertEquals(10.0d + expectedDescH + 6.0d, Position.getOffset(footer).y, 0.5d, "wrapMode=" + wrapMode);
        }
    }

    @Test
    void childWithExplicitWidthAndIdenticalMaxWidthProduceIdenticalHeightAndSiblingPosition() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 640px; height: 480px; margin: 0; padding: 0;");

        Element containerWidth = new Element(document, "div");
        containerWidth.setAttribute("style",
                "display: flex; flex-direction: column; width: 220px; gap: 8px;");
        document.body.appendChild(containerWidth);

        Element childWidth = new Element(document, "p");
        childWidth.setAttribute("style", "margin: 0; width: 98px; font-size: 14px; line-height: 18px;");
        childWidth.setTextContent(CJK_MULTILINE_DESC);
        containerWidth.appendChild(childWidth);

        Element siblingAfterWidth = new Element(document, "div");
        siblingAfterWidth.setAttribute("style", "height: 20px;");
        containerWidth.appendChild(siblingAfterWidth);

        Element containerMaxWidth = new Element(document, "div");
        containerMaxWidth.setAttribute("style",
                "display: flex; flex-direction: column; width: 220px; gap: 8px;");
        document.body.appendChild(containerMaxWidth);

        Element childMaxWidth = new Element(document, "p");
        childMaxWidth.setAttribute("style", "margin: 0; max-width: 98px; font-size: 14px; line-height: 18px;");
        childMaxWidth.setTextContent(CJK_MULTILINE_DESC);
        containerMaxWidth.appendChild(childMaxWidth);

        Element siblingAfterMaxWidth = new Element(document, "div");
        siblingAfterMaxWidth.setAttribute("style", "height: 20px;");
        containerMaxWidth.appendChild(siblingAfterMaxWidth);

        document.commitPendingStyleRecalcForRender();
        document.commitRenderState();

        double expectedChildH = AuiLayoutBridge.glyphs(null, Text.of(childWidth)).wrap(98.0d).lines().size() * 18.0d;
        double expectedContainerH = expectedChildH + 8.0d + 20.0d;
        double expectedSiblingY = expectedChildH + 8.0d;

        assertEquals(98.0d, Size.of(childWidth).width(), 0.5d);
        assertEquals(98.0d, Size.of(childMaxWidth).width(), 0.5d);
        assertEquals(expectedChildH, Size.of(childWidth).height(), 0.5d);
        assertEquals(expectedChildH, Size.of(childMaxWidth).height(), 0.5d);
        assertEquals(expectedContainerH, Size.of(containerWidth).height(), 0.5d);
        assertEquals(expectedContainerH, Size.of(containerMaxWidth).height(), 0.5d);
        assertEquals(expectedSiblingY, Position.getOffset(siblingAfterWidth).y, 0.5d);
        assertEquals(expectedSiblingY, Position.getOffset(siblingAfterMaxWidth).y, 0.5d);
    }

    @Test
    void maxWidthAutoFlexColumnModalWrapsNestedPaddedChildWithHorizontalMarginAccurately() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 640px; height: 480px; margin: 0; padding: 0;");

        Element modal = new Element(document, "div");
        modal.setAttribute("style",
                "position: fixed; left: 40px; top: 40px; max-width: 220px; padding: 10px; box-sizing: border-box; "
                        + "display: flex; flex-direction: column; gap: 6px;");
        document.body.appendChild(modal);

        Element bodyWrap = new Element(document, "div");
        bodyWrap.setAttribute("style", "padding: 0 10px;");
        modal.appendChild(bodyWrap);

        Element desc = new Element(document, "p");
        desc.setAttribute("style", "margin: 0 12px; font-size: 14px; line-height: 18px;");
        desc.setTextContent(CJK_MULTILINE_DESC);
        bodyWrap.appendChild(desc);

        Element footer = new Element(document, "div");
        footer.setAttribute("style", "height: 16px;");
        modal.appendChild(footer);

        document.commitPendingStyleRecalcForRender();
        document.commitRenderState();
        LayoutCommit.commit(document);

        // modal content width = 220 - 20 = 200; bodyWrap content = 200 - 20 = 180; desc content = 180 - 24 = 156.
        double expectedDescH = AuiLayoutBridge.glyphs(null, Text.of(desc)).wrap(156.0d).lines().size() * 18.0d;
        double expectedModalH = 20.0d + expectedDescH + 6.0d + 16.0d;

        assertEquals(220.0d, Size.of(modal).width(), 0.5d);
        assertEquals(expectedDescH, Size.of(desc).height(), 0.5d);
        assertEquals(expectedModalH, Size.of(modal).height(), 0.5d);
        assertEquals(10.0d + expectedDescH + 6.0d, Position.getOffset(footer).y, 0.5d);
    }
}
