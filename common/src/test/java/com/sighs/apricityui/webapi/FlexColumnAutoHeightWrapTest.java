package com.sighs.apricityui.webapi;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.LayoutCommit;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.style.Text;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class FlexColumnAutoHeightWrapTest {

    private static final String CJK_MULTILINE_DESC =
            "这是一段需要在固定宽度弹性列模态框内自动折行显示的中文详细说明文本，确保多行换行后父容器固有高度不会少算最后一行。";

    @Test
    void autoHeightFlexColumnModalIncludesFullWrappedCjkTextHeightAndDisplayNoneToggle() {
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
        Text.WrappedText wrapped = Text.wrap(desc, descText);
        assertTrue(wrapped.lines().size() >= 2,
                "Precondition: CJK description must wrap into multiple lines, got " + wrapped.lines().size());

        double descHeight = Size.of(desc).height();
        double titleHeight = Size.of(title).height();
        double modalHeightBefore = Size.of(modal).height();
        double expectedMinBefore = 24.0d + titleHeight + 8.0d + descHeight;
        assertTrue(modalHeightBefore + 0.5d >= expectedMinBefore,
                "Flex column auto height (" + modalHeightBefore
                        + ") must include full wrapped CJK height (expected >= " + expectedMinBefore + ")");

        hiddenNotice.setAttribute("style", "display: block; font-size: 14px; line-height: 18px;");
        document.commitPendingStyleRecalcForRender();
        document.commitRenderState();

        double noticeHeight = Size.of(hiddenNotice).height();
        assertTrue(noticeHeight >= 2 * 18.0d - 0.5d,
                "Newly visible notice must measure multi-line wrapped height, got " + noticeHeight);
        double modalHeightAfter = Size.of(modal).height();
        double expectedMinAfter = expectedMinBefore + 8.0d + noticeHeight;
        assertTrue(modalHeightAfter + 0.5d >= expectedMinAfter,
                "Modal height after display:none->block (" + modalHeightAfter
                        + ") must include newly visible wrapped child + gap (expected >= " + expectedMinAfter + ")");
    }

    @Test
    void maxWidthAutoFlexColumnModalWrapsChildWithHorizontalMarginAndNestedPaddingAccurately() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 640px; height: 480px; margin: 0; padding: 0;");

        Element modal = new Element(document, "div");
        modal.setAttribute("style",
                "position: fixed; left: 40px; top: 40px; max-width: 220px; padding: 10px; box-sizing: border-box; "
                        + "display: flex; flex-direction: column;");
        document.body.appendChild(modal);

        Element bodyWrap = new Element(document, "div");
        bodyWrap.setAttribute("style", "padding: 0 10px;");
        modal.appendChild(bodyWrap);

        Element desc = new Element(document, "p");
        desc.setAttribute("style", "margin: 0 12px; font-size: 14px; line-height: 18px;");
        desc.setTextContent(CJK_MULTILINE_DESC);
        bodyWrap.appendChild(desc);

        document.commitPendingStyleRecalcForRender();
        document.commitRenderState();
        LayoutCommit.commit(document);

        double descHeight = Size.of(desc).height();
        double modalHeight = Size.of(modal).height();
        assertTrue(descHeight >= 3 * 18.0d - 0.5d,
                "Nested child with horizontal margin inside max-width modal must wrap properly, got height " + descHeight);
        assertTrue(modalHeight + 0.5d >= descHeight + 20.0d,
                "max-width flex-column modal height (" + modalHeight
                        + ") must cover full wrapped child height + padding (" + (descHeight + 20.0d) + ")");
    }
}
