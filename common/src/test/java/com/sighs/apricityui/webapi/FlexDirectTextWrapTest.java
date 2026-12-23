package com.sighs.apricityui.webapi;

import com.sighs.apricityui.behavior.TextSelection;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.render.Rect;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricityui.style.Text;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * flex 容器匿名文本项（直接文本）软换行的回归测试。
 * 浏览器行为：窄 row 和 column 容器里的直接文本按容器内容宽折行；
 * white-space: nowrap、无约束自然测量（max-content）都不折行。
 */
class FlexDirectTextWrapTest {

    private static final String LONG_TEXT =
            "alpha beta gamma delta epsilon zeta eta theta iota kappa lambda";

    @Test
    void directTextSoftWrapsAtRowContainerContentWidth() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 400px; height: 400px;");

        Element parent = flexRow(document, "width: 120px; height: 200px;");
        parent.innerText = LONG_TEXT;

        var layout = TextFlowGeometry.of(parent);
        Text text = layout.lines().get(0).fragments().get(0).text();

        double naturalWidth = Text.measureLine(text, text.content);
        assertTrue(naturalWidth > 120, "前置条件：文本自然宽度必须超过容器宽");

        // 折行：多行、行宽不超过容器内容宽、总高 = 行数 × lineHeight。
        assertTrue(layout.lines().size() > 1, "窄容器中的直接文本必须软换行");
        assertTrue(layout.lines().stream().allMatch(line -> line.width() <= 120.01), "折行后宽度不能超过容器内容宽");
        assertEquals(layout.lines().size() * text.lineHeight, height(layout), 0.01);
    }

    @Test
    void clampedDirectTextKeepsAllLinesForSelection() {
        for (String display : List.of("flex", "grid")) {
            Document document = TestDocumentFactory.createDocument();
            Element parent = document.createElement("div");
            parent.setAttribute("style", "display:" + display + ";width:120px;line-height:20px;line-clamp:2");
            parent.setTextContent(LONG_TEXT);
            document.body.appendChild(parent);
            var flow = TextFlowGeometry.of(parent);
            assertTrue(flow.lines().size() > 2, display);
            assertEquals(40, Size.of(parent).height(), 0.01, display);
            assertEquals(40, flow.lines().get(2).y(), 0.01, display);
            parent.selectAllInnerText();
            assertEquals(LONG_TEXT, parent.getSelectedInnerText(), display);
        }
    }

    @Test
    void autoHeightRowContainerGrowsToWrappedTextHeight() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 400px; height: 400px;");

        Element parent = flexRow(document, "width: 120px;");
        parent.innerText = LONG_TEXT;

        var layout = TextFlowGeometry.of(parent);
        assertTrue(layout.lines().size() > 1, "前置条件：文本必须折行");

        // 定宽 auto 高容器：内容高必须按折行后的文本高计算（不能按单行）。
        assertEquals(height(layout), Size.of(parent).height(), 0.5,
                "auto 高容器的内容高必须等于折行后文本高度");
    }

    @Test
    void nowrapWhiteSpaceKeepsDirectTextOnOneLine() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 400px; height: 400px;");

        Element parent = flexRow(document, "white-space: nowrap; width: 120px; height: 200px;");
        parent.innerText = LONG_TEXT;

        var layout = TextFlowGeometry.of(parent);
        assertEquals(1, layout.lines().size(), "white-space: nowrap 不允许软换行");
        var fragment = layout.lines().get(0).fragments().get(0);
        assertEquals(Text.measureLine(fragment.text(), LONG_TEXT), fragment.width(), 0.01);
    }

    @Test
    void columnDirectionSoftWrapsDirectTextAtContainerWidth() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 400px; height: 400px;");

        Element parent = new Element(document, "div");
        parent.setAttribute("style", "display: flex; flex-direction: column; align-items: flex-start; width: 120px;");
        document.body.appendChild(parent);
        parent.innerText = LONG_TEXT;

        // column 交叉轴为宽，受限容器宽度内的匿名文本按容器内容宽折行，并与容器自动高度一致。
        var layout = TextFlowGeometry.of(parent);
        assertTrue(layout.lines().size() > 1, "受限宽度的 column 容器直接文本必须软换行");
        assertTrue(layout.lines().stream().allMatch(line -> line.width() <= 120.01), "折行后宽度不能超过容器内容宽");
        assertEquals(layout.lines().size() * layout.lines().get(0).height(), height(layout), 0.01);
        assertEquals(height(layout), Size.of(parent).height(), 0.01);
    }

    @Test
    void columnNowrapKeepsDirectTextOnOneLine() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 400px; height: 400px;");

        Element parent = new Element(document, "div");
        parent.setAttribute("style", "display: flex; flex-direction: column; white-space: nowrap; width: 120px;");
        document.body.appendChild(parent);
        parent.innerText = LONG_TEXT;

        var layout = TextFlowGeometry.of(parent);
        assertEquals(1, layout.lines().size(), "column 下 white-space: nowrap 仍不得软换行");
        assertEquals(layout.lines().get(0).height(), Size.of(parent).height(), 0.01);
    }

    @Test
    void unconstrainedNaturalMeasurementStaysMaxContent() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 400px; height: 400px;");

        // inline-flex 无宽度声明：固有宽度 = max-content = 不折行的单行宽。
        // （有约束的自然测量才允许折行，否则文本与容器宽度会互相循环依赖。）
        Element parent = new Element(document, "div");
        parent.setAttribute("style", "display: inline-flex;");
        document.body.appendChild(parent);
        parent.innerText = LONG_TEXT;

        Size natural = Size.natural(parent);
        assertTrue(natural.width() > 120,
                "无约束自然测量必须保持 max-content 单行宽度，实际: " + natural.width());
    }

    @Test
    void hitTestingFollowsWrappedLines() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 400px; height: 400px;");

        Element parent = flexRow(document, "width: 120px; height: 200px;");
        parent.innerText = LONG_TEXT;

        var layout = TextFlowGeometry.of(parent);
        assertTrue(layout.lines().size() > 1, "前置条件：文本必须折行");
        Position origin = Rect.of(parent).getContentPosition();
        var second = layout.lines().get(1).fragments().get(0);
        var last = layout.lines().get(layout.lines().size() - 1);
        double x = origin.x + second.x() + 2;
        assertTrue(TextSelection.isPositionOverSelectableText(parent,
                x, origin.y + second.y() + second.height() / 2));
        assertFalse(TextSelection.isPositionOverSelectableText(parent,
                x, origin.y + last.y() + last.height() + 1));
    }

    private static double height(TextFlowGeometry layout) {
        var lines = layout.lines();
        var last = lines.get(lines.size() - 1);
        return last.y() + last.height() - lines.get(0).y();
    }

    private static Element flexRow(Document document, String extraStyle) {
        Element parent = new Element(document, "div");
        parent.setAttribute("style", "display: flex; align-items: flex-start; " + extraStyle);
        document.body.appendChild(parent);
        return parent;
    }
}
