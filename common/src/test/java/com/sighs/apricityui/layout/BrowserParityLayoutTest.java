package com.sighs.apricityui.layout;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.parser.HTML;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Regression checks for layout behavior matched against Chromium geometry.
 */
class BrowserParityLayoutTest {
    private static final int VIEWPORT_WIDTH = 800;
    private static final int VIEWPORT_HEIGHT = 600;
    private static final String NEGATIVE_MARGIN_NORMAL_FLOW_FIXTURE = """
            <html><head><style>
            body { margin: 0; }
            .case { display: flow-root; width: 100px; height: 60px; }
            .item { width: 40px; height: 20px; }
            #both-negative-first { margin-bottom: -12px; }
            #both-negative-second { margin-top: -8px; }
            #mixed-first { margin-bottom: 8px; }
            #mixed-second { margin-top: -12px; }
            #positive-first { margin-bottom: 8px; }
            #positive-second { margin-top: 12px; }
            .horizontal { display: flow-root; width: 100px; height: 60px; }
            #fixed-negative { width: 80px; height: 10px; margin-left: -10px; margin-right: -20px; }
            #auto-negative { height: 10px; margin-left: -10px; margin-right: -20px; }
            </style></head><body>
            <div class="case" id="both-negative-case">
              <div class="item" id="both-negative-first"></div>
              <div class="item" id="both-negative-second"></div>
            </div>
            <div class="case" id="mixed-case">
              <div class="item" id="mixed-first"></div>
              <div class="item" id="mixed-second"></div>
            </div>
            <div class="case" id="positive-case">
              <div class="item" id="positive-first"></div>
              <div class="item" id="positive-second"></div>
            </div>
            <div class="horizontal">
              <div id="fixed-negative"></div>
              <div id="auto-negative"></div>
            </div>
            </body></html>
            """;
    private static final String NEGATIVE_MARGIN_FLEX_GRID_FIXTURE = """
            <html><head><style>
            body { margin: 0; }
            .flex { display: flex; width: 100px; height: 20px; }
            #flex-negative-a { flex: 0 0 40px; height: 10px; margin-left: -10px; margin-right: -10px; }
            #flex-negative-b { flex: 0 0 40px; height: 10px; }
            .grid { display: grid; grid-template-columns: 50px; grid-template-rows: 30px;
                    width: 50px; height: 30px; }
            #grid-negative { margin: 0 -5px; }
            </style></head><body>
            <div class="flex"><div id="flex-negative-a"></div><div id="flex-negative-b"></div></div>
            <div class="grid"><div id="grid-negative"></div></div>
            </body></html>
            """;

    @BeforeEach
    void useFixedViewport() {
        Size.setViewportOverride(VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
    }

    @AfterEach
    void clearFixedViewport() {
        Size.clearViewportOverride();
    }

    /**
     * 换行容器的行是独立的格式化上下文：剩余空间只在自己那一行里分配。
     */
    @Test
    void wrappedRowDistributesMainSizePerLine() {
        Document document = layout("flex-row-wrap-order");

        // 卡片内容宽 310：第一行 head(基础 28) + 8 间隔 + clock(70)，剩余 204 全给 head。
        assertEquals(232.0, width(document, "#head"), 0.01, "第一行的剩余空间必须给本行的 flex:1 1 auto 项");
        assertEquals(70.0, width(document, "#clock"), 0.01);
        assertEquals(18.0, height(document, "#head"), 0.01, "交叉轴拉伸取本行行高，不是容器内容高");
        assertEquals(310.0, width(document, "#meta"), 0.01, "flex:1 0 100% 独占一行，宽度是容器内容宽");
        assertEquals(36.0, y(document, "#meta"), 0.01);
        assertEquals(63.0, height(document, "#card"), 0.01, "10 + 18 + 5 + 14 + 10 + 6 边框");
    }

    /**
     * flex-basis 的百分比基准是 flex 容器的内容盒，不是容器的包含块（外层 700）。
     */
    @Test
    void flexBasisPercentResolvesAgainstFlexContainer() {
        Document document = layout("flex-basis-percent");

        assertEquals(300.0, width(document, "#b"), 0.01, "100% 按容器内容宽 300，不是外层 700");
        assertEquals(0.0, x(document, "#b"), 0.01, "40 + 300 超过行宽，独占一行");
        assertEquals(x(document, "#b"), x(document, "#c"), 0.01, "两项各占一行，行首 x 相同");
        assertEquals(16.0, y(document, "#b"), 0.01);
        assertEquals(32.0, y(document, "#c"), 0.01);
        assertEquals(48.0, height(document, "body > div.outer > div.box"), 0.01);
    }

    /**
     * 换行判定按外层 hypothetical main size（flex base 经 min/max 钳制），不是天然尺寸。
     */
    @Test
    void autoWidthRowContainerAssignsChildMainSize() {
        Document document = layout("nest-flex-auto-width-row");

        assertEquals(232.0, width(document, "#row"), 0.01);
        assertEquals(204.0, width(document, "#c"), 0.01, "容器宽度定型后子项必须拿到分配值");
        assertEquals(0.0, x(document, "#c") - 28, 0.01);
    }

    /**
     * CSSOM View §7.1/§7.2 的盒度量：client 是 padding box，offset 是 border box。
     */
    @Test
    void cssomBoxMetricsMatchBrowser() {
        Document document = layout("box-metrics");
        Element pad = document.querySelector("#pad");

        assertEquals(200.0, pad.getOffsetWidth(), 0.01);
        assertEquals(100.0, pad.getOffsetHeight(), 0.01);
        assertEquals(194.0, pad.getClientWidth(), 0.01, "200 - 2*3 边框");
        assertEquals(94.0, pad.getClientHeight(), 0.01);
    }

    /**
     * CSSOM View §7.1.1：getBoundingClientRect 返回变换后的视觉盒。
     */
    @Test
    void boundingClientRectIncludesAncestorTransform() {
        Document document = layout("transform-scale-centering");
        Element world = document.querySelector("#world");
        Element canvas = document.querySelector("#canvas");

        // 画布内容盒原点 + translate(20,20)；800x400 被 scale(0.5) 缩到 400x200。
        assertEquals(canvas.getBoundingClientRect().x + 3 + 20, world.getBoundingClientRect().x, 0.01);
        assertEquals(canvas.getBoundingClientRect().y + 3 + 20, world.getBoundingClientRect().y, 0.01);
        assertEquals(400.0, world.getBoundingClientRect().width, 0.01);
        assertEquals(200.0, world.getBoundingClientRect().height, 0.01);
        assertEquals(800.0, world.getOffsetWidth(), 0.01, "offsetWidth 是布局尺寸，不受 transform 影响");
    }

    /**
     * 两行容器里项拉伸到自己那一行的交叉轴尺寸，不是容器内容高。
     */
    @Test
    void wrappedItemStretchesToItsOwnLine() {
        Document document = layout("pseudo-tree-lines");

        // 根节点：卡片行 24 高，子分支另起一行。
        Element root = document.querySelector(".tree-chart > .tree-branch > .tree-node");
        Element leaf = root.querySelector(".leaf");
        assertEquals(24.0, height(document, ".tree-chart > .tree-branch > .tree-node > .leaf"), 0.01);
        assertEquals(24.0, leaf.getOffsetHeight(), 0.01, "根节点行的项不该被撑到整树高");
    }

    @Test
    void negativeMarginsAffectNormalFlowPositionsAndBlockWidth() {
        Document document = layout("negative-margin-normal-flow", NEGATIVE_MARGIN_NORMAL_FLOW_FIXTURE);

        assertEquals(8.0, y(document, "#both-negative-second") - y(document, "#both-negative-case"), 0.01,
                "两个负垂直 margin 折叠为较大的负值");
        assertEquals(16.0, y(document, "#mixed-second") - y(document, "#mixed-case"), 0.01,
                "正负垂直 margin 折叠后相加");
        assertEquals(32.0, y(document, "#positive-second") - y(document, "#positive-case"), 0.01,
                "正 margin 仍折叠为较大的正值");

        assertEquals(-10.0, x(document, "#fixed-negative"), 0.01);
        assertEquals(80.0, width(document, "#fixed-negative"), 0.01);
        assertEquals(-10.0, x(document, "#auto-negative"), 0.01);
        assertEquals(130.0, width(document, "#auto-negative"), 0.01,
                "auto 宽度块应吸收负左右 margin，而不是把 margin 钳成零");
    }

    @Test
    void negativeMarginsAffectFlexAndGridItemGeometry() {
        Document document = layout("negative-margin-flex-grid", NEGATIVE_MARGIN_FLEX_GRID_FIXTURE);

        assertEquals(-10.0, x(document, "#flex-negative-a"), 0.01,
                "Flex 项边框盒从负左 margin 处开始");
        assertEquals(20.0, x(document, "#flex-negative-b"), 0.01,
                "Flex 后续项目位置计入前项的有符号外边距");
        assertEquals(-5.0, x(document, "#grid-negative"), 0.01,
                "Grid 项边框盒从负左 margin 处开始");
        assertEquals(60.0, width(document, "#grid-negative"), 0.01,
                "Grid stretch 尺寸应减去有符号 margin，负 margin 会扩大边框盒");
    }

    private static Document layout(String caseName) {
        return layout(caseName, BrowserParityLayoutFixtures.source(caseName));
    }

    private static Document layout(String caseName, String source) {
        String path = "test://browser-parity/" + caseName;
        HTML.putTemple(path, source);
        Document document = new Document(path, false);
        document.refresh();
        return document;
    }

    private static double width(Document document, String selector) {
        return document.querySelector(selector).getBoundingClientRect().width;
    }

    private static double height(Document document, String selector) {
        return document.querySelector(selector).getBoundingClientRect().height;
    }

    private static double x(Document document, String selector) {
        return document.querySelector(selector).getBoundingClientRect().x;
    }

    private static double y(Document document, String selector) {
        return document.querySelector(selector).getBoundingClientRect().y;
    }
}
