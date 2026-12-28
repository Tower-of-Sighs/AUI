package com.sighs.apricityui.webapi;

import com.sighs.apricitylayout.api.content.InlineContent.WrappedText;
import com.sighs.apricityui.dom.TextNode;
import com.sighs.apricityui.behavior.SelectionUnits;
import com.sighs.apricityui.behavior.TextSelection;
import com.sighs.apricityui.behavior.richtext.RichTextNavigation;
import com.sighs.apricityui.element.RichText;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Box;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricityui.parser.HTML;
import com.sighs.apricityui.render.AABB;
import com.sighs.apricityui.render.Base;
import com.sighs.apricityui.render.Graph;
import com.sighs.apricityui.render.Rect;
import com.sighs.apricityui.render.RenderNode;
import com.sighs.apricityui.spi.AuiRenderService;
import com.sighs.apricityui.spi.AuiClientService;
import com.sighs.apricityui.spi.AuiServices;
import com.sighs.apricityui.spi.MeshBuilder;
import com.sighs.apricityui.style.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 文本选择的“渲染边界”回归：行数截断（line-clamp）与单行省略（text-overflow:ellipsis）
 * 只影响绘制，不影响选区。覆盖最后两个文本选择修复：
 * <ul>
 *   <li>选中文本保留原始字体颜色（不再强制白色）；高亮背景仍取 selection-color（默认 #0078D7）；</li>
 *   <li>选择高亮与逐行分段跟随“实际渲染的行”（line-clamp 截断 / 文本溢出省略），
 *       高亮矩形只覆盖可见行、止于真实文本（不含合成的 "..."）。</li>
 * </ul>
 * 选区提取类用例只断言公开状态（{@link Element#selectAllInnerText()}、
 * {@link Element#hasInnerTextSelection()}、{@link Element#getSelectedInnerText()}、
 * {@link Element#canSelectInnerText()}），与绘制实现无关。
 * <p>
 * 绘制类用例复用 {@code ProgressBarBackgroundPaintTest} 的手法：安装一个记录
 * {@link AuiRenderService} 的代理，经公开的 {@link Element#drawContentOnly} 触发
 * 元素内容绘制，再 {@link Graph#endBatch()}。高亮矩形经 {@code Graph.drawFillRect}
 * 以 selection-color 的 position-color 顶点进入 mesh，因此高亮的“颜色与几何”
 * 可以无头断言（选中文字的“字形颜色”烘焙在栅格纹理里，见 {@link #newPoseStack()} 上方说明）。
 * <p>
 * 注意：几何类断言面向修复后的行为编写；实现合入前直接运行，clamp/ellipsis 几何用例
 * 会因旧实现按“全部换行行”绘制高亮而失败 —— 这正是它们要回归的缺陷。
 */
class TextSelectionRenderEdgeTest {

    /** 足够长的文本：在 200px 宽盒内必然换行成 3 行以上，且单行省略用例在 100px 宽盒内必然被截断。 */
    private static final String LONG_TEXT =
            "alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi omicron pi rho sigma tau";

    @Test
    void blockContainerDoesNotPaintFlattenedDescendantTextAtItsOwnOrigin() throws Exception {
        Document document = TestDocumentFactory.createDocument();
        Element tree = new Element(document, "div");
        Element firstRow = new Element(document, "div");
        Element secondRow = new Element(document, "div");
        Element firstLabel = new Element(document, "span");
        Element secondLabel = new Element(document, "span");
        firstRow.setAttribute("style", "display: flex;");
        secondRow.setAttribute("style", "display: flex;");
        firstLabel.setTextContent("CACHE");
        secondLabel.setTextContent("OVERLAYS");
        firstRow.appendChild(firstLabel);
        secondRow.appendChild(secondLabel);
        tree.appendChild(firstRow);
        tree.appendChild(secondRow);
        document.body.appendChild(tree);

        assertEquals("CACHEOVERLAYS", SelectionUnits.flattenedSelectableText(tree),
                "the selection model must still expose the descendant text");
        assertEquals("", leafPaintContent(tree),
                "a block container must leave descendant text to its child boxes");
    }

    @Test
    void leafPaintStillUsesDirectTextNodes() throws Exception {
        Document document = TestDocumentFactory.createDocument();
        Element label = new Element(document, "span");
        label.appendChild(new TextNode(document, "CACHE"));
        document.body.appendChild(label);

        assertEquals("CACHE", leafPaintContent(label));
    }

    @Test
    void flexLeafTextIsPaintedExactlyOnce() {
        assertFlexLeafPaint("inline-flex", false, "Pure CSS");
        assertFlexLeafPaint("flex", true, "O");
    }

    @Test
    void togglingInlineLayersMovesOnlyThePaintResponsibility() {
        Element block = nestedParagraph("", "");
        Element outer = block.children.get(0);
        Element inner = outer.children.get(0);
        Position origin = Rect.of(block).getContentPosition();
        var fragments = textFragments(block);
        var all = fragments.stream().map(f -> PaintedText.at(origin, f)).toList();
        var nested = fragments.stream().filter(f -> f.owner() == inner).map(f -> PaintedText.at(origin, f)).toList();
        var siblings = fragments.stream().filter(f -> f.owner() == block).map(f -> PaintedText.at(origin, f)).toList();
        assertTrue(nested.size() > 1);
        assertEquals(2, siblings.size());
        assertEquals(all, paintedText(block));

        outer.getStyle().setProperty("opacity", "0.6");
        block.document.hitTest(Position.ZERO);
        assertEquals(siblings, paintedText(block));
        assertEquals(nested, paintedText(outer));
        assertEquals(List.of(), paintedText(inner));

        inner.getStyle().setProperty("background-color", "red");
        block.document.hitTest(Position.ZERO);
        var paint = block.document.getPaintList();
        int push = paint.indexOf(new RenderNode.FilterPushNode(outer));
        int body = paint.indexOf(new RenderNode.ElementPhaseNode(inner, Base.RenderPhase.BODY));
        int pop = paint.indexOf(new RenderNode.FilterPopNode(outer));
        assertTrue(push >= 0 && push < body && body < pop, "nested text and background share the opacity layer");
        assertEquals(siblings, paintedText(block));
        assertEquals(List.of(), paintedText(outer));
        assertEquals(nested, paintedText(inner));

        outer.getStyle().removeProperty("opacity");
        inner.getStyle().removeProperty("background-color");
        block.document.hitTest(Position.ZERO);
        assertEquals(all, paintedText(block));
        assertEquals(List.of(), paintedText(outer));
        assertEquals(List.of(), paintedText(inner));
    }

    @Test
    void nestedSelectionKeepsItsOwnColorWhenThePainterChanges() {
        Element block = nestedParagraph("", "selection-color:#112233;");
        Element outer = block.children.get(0);
        Element inner = outer.children.get(0);
        inner.selectAllInnerText();
        int height = selectionHighlightHeight(block);
        assertTrue(height > 0);
        outer.getStyle().setProperty("background-color", "red");
        block.document.hitTest(Position.ZERO);
        assertEquals(height, selectionHighlightHeight(outer));
    }

    @Test
    void wrappedBackgroundsEdgesShadowsAndSelectionFollowEachLine() throws ReflectiveOperationException {
        Element block = nestedParagraph("background-color:#ff0000; padding:2px 3px; box-shadow:2px 0 0 #ff00ff;"
                + "border-left:1px solid #00ff00; border-right:1px solid #00ff00;", "background-color:#0000ff;");
        Element outer = block.children.get(0);
        Element inner = outer.children.get(0);
        inner.selectAllInnerText();
        assertEquals("abc def ghi jkl", block.getSelectedInnerText());
        Position origin = Rect.of(block).getContentPosition();
        var runs = textFragments(block).stream().filter(f -> f.owner() == inner).toList();
        assertTrue(runs.size() > 1);
        List<Pixels> text = new ArrayList<>(), background = new ArrayList<>(), shadow = new ArrayList<>(), edges = new ArrayList<>();
        for (var run : runs) {
            int x = Math.round((float) (origin.x + run.x()));
            int y = Math.round((float) (origin.y + run.y()));
            int right = Math.round((float) (origin.x + run.x() + run.width()));
            int bottom = Math.round((float) (origin.y + run.y() + run.height()));
            text.add(new Pixels(x, y, right, bottom));
            boolean first = run == runs.get(0), last = run == runs.get(runs.size() - 1);
            int leftEdge = first ? x - 3 : x;
            int rightEdge = last ? right + 3 : right;
            background.add(new Pixels(leftEdge, y - 2, rightEdge, bottom + 2));
            if (first) edges.add(new Pixels(leftEdge - 1, y - 2, leftEdge, bottom + 2));
            if (last) edges.add(new Pixels(rightEdge, y - 2, rightEdge + 1, bottom + 2));
            int shadowX = last ? rightEdge + 1 : rightEdge;
            shadow.add(new Pixels(shadowX, y - 2, shadowX + 2, bottom + 2));
        }

        Object pose = newPoseStack();
        Method draw = Element.class.getMethod("drawPhase", pose.getClass(), Base.RenderPhase.class);
        Recording recording = installRecording();
        try {
            for (var element : List.of(block, outer, inner)) {
                draw.invoke(element, pose, Base.RenderPhase.SHADOW);
                draw.invoke(element, pose, Base.RenderPhase.BODY);
                draw.invoke(element, pose, Base.RenderPhase.BORDER);
            }
            Graph.endBatch();
            assertEquals(text, recording.rectangles(0, 120, 215), "selection");
            assertEquals(text, recording.rectangles(0, 0, 255), "inner background");
            assertEquals(background, recording.rectangles(255, 0, 0), "outer background");
            assertEquals(edges, recording.rectangles(0, 255, 0), "only first and last edges");
            assertEquals(shadow, recording.rectangles(255, 0, 255), "shadow");
        } finally {
            Graph.endBatch();
            AuiServices.setRender(recording.previous());
        }
    }

    private static Element nestedParagraph(String outer, String inner) {
        Document document = TestDocumentFactory.createDocument();
        Element block = HTML.createElement(document, "<div style='width:72px;padding:4px;font-size:12px;line-height:16px'>"
                + "aa <span style='display:inline;" + outer + "'><span style='display:inline;" + inner
                + "'>abc def ghi jkl</span></span>z</div>");
        document.body.appendChild(block);
        document.hitTest(Position.ZERO);
        return block;
    }

    private static List<TextFlowGeometry.Fragment> textFragments(Element block) {
        return TextFlowGeometry.of(block).lines().stream().flatMap(line -> line.fragments().stream())
                .filter(f -> !f.atomic() && !f.paintContent().isEmpty()).toList();
    }

    // ------------------------------------------------------------------
    // 选区提取：截断/省略只影响绘制，selectAllInnerText 返回底层全文
    // ------------------------------------------------------------------

    @Test
    void selectAllInnerTextOnLineClampedElementReturnsTheFullUnderlyingText() {
        Document document = TestDocumentFactory.createDocument();
        Element div = unit(document, "line-clamp: 2; width: 200px;", LONG_TEXT);

        // 前置条件：line-clamp 确实被样式解析（引擎的语法是 line-clamp，非 -webkit- 前缀）。
        assertEquals("2", div.getComputedStyle().lineClamp);

        assertTrue(div.canSelectInnerText());
        div.selectAllInnerText();

        // 选区建立在底层文本上，而不是可见的截断行。
        assertTrue(div.hasInnerTextSelection());
        assertEquals(LONG_TEXT, div.getSelectedInnerText());
    }

    @Test
    void selectAllInnerTextOnEllipsizedElementReturnsTheFullUnderlyingText() {
        Document document = TestDocumentFactory.createDocument();
        Element div = unit(document,
                "white-space: nowrap; overflow: hidden; text-overflow: ellipsis; width: 100px;", LONG_TEXT);

        // 前置条件：ellipsis 三个相关样式都已生效。
        assertEquals("ellipsis", div.getComputedStyle().textOverflow);
        assertEquals("hidden", div.getComputedStyle().overflow);

        assertTrue(div.canSelectInnerText());
        div.selectAllInnerText();

        // 可见行被省略号截短，但选区仍然覆盖完整文本。
        assertTrue(div.hasInnerTextSelection());
        assertEquals(LONG_TEXT, div.getSelectedInnerText());
    }

    @Test
    void selectAllInnerTextOnClampedAndEllipsizedElementReturnsTheFullUnderlyingText() {
        Document document = TestDocumentFactory.createDocument();
        Element div = unit(document,
                "line-clamp: 2; overflow: hidden; text-overflow: ellipsis; width: 200px;", LONG_TEXT);

        assertEquals("2", div.getComputedStyle().lineClamp);
        assertEquals("ellipsis", div.getComputedStyle().textOverflow);

        assertTrue(div.canSelectInnerText());
        div.selectAllInnerText();

        assertTrue(div.hasInnerTextSelection());
        assertEquals(LONG_TEXT, div.getSelectedInnerText());
    }

    @Test
    void selectionFlagsStillHoldOnClampedAndEllipsizedElements() {
        Document document = TestDocumentFactory.createDocument();
        Element clamped = unit(document, "line-clamp: 2; width: 200px;", LONG_TEXT);
        Element ellipsized = unit(document,
                "white-space: nowrap; overflow: hidden; text-overflow: ellipsis; width: 100px;", LONG_TEXT);

        // 截断/省略元素仍然是可以选择、可以清空选区的普通文本单元。
        assertTrue(clamped.canSelectInnerText());
        assertTrue(ellipsized.canSelectInnerText());
        assertFalse(clamped.hasInnerTextSelection());
        assertFalse(ellipsized.hasInnerTextSelection());

        // 逐个选中：文档级选区是唯一的，后一次 selectAll 替换前一次，未选中的单元不报选区。
        clamped.selectAllInnerText();
        assertTrue(clamped.hasInnerTextSelection());
        assertFalse(ellipsized.hasInnerTextSelection());
        assertEquals(LONG_TEXT, clamped.getSelectedInnerText());

        ellipsized.selectAllInnerText();
        assertTrue(ellipsized.hasInnerTextSelection());
        assertFalse(clamped.hasInnerTextSelection());
        assertEquals(LONG_TEXT, ellipsized.getSelectedInnerText());

        // 清空非锚点单元是 no-op；清空锚点单元清掉整个文档级选区。
        clamped.clearTextSelection();
        assertTrue(ellipsized.hasInnerTextSelection());
        ellipsized.clearTextSelection();
        assertFalse(clamped.hasInnerTextSelection());
        assertFalse(ellipsized.hasInnerTextSelection());
    }

    // ------------------------------------------------------------------
    // 绘制：高亮跟随渲染行（需要修复 12 落地）
    // ------------------------------------------------------------------

    @Test
    void aTrailingImageSharesTheLineWithOneMarkerOnlyWhileBothFit() throws ReflectiveOperationException {
        Document document = TestDocumentFactory.createDocument();
        RichText rich = (RichText) document.createHTML("<div contenteditable style='width:240px;height:90px;"
                + "line-height:22px;line-clamp:1;overflow:hidden;text-overflow:ellipsis'>abc"
                + "<img src='a.png' style='width:35px;height:16px'><br>"
                + "<span style='display:inline;background:red'><img src='b.png' style='width:35px;height:16px'></span>z</div>");
        document.body.appendChild(rich);
        document.tickFrame();
        document.hitTest(Position.ZERO);
        Element first = rich.children.get(0);
        Element second = rich.children.get(2).children.get(0);
        var lines = TextFlowGeometry.of(rich).lines();
        assertEquals(2, lines.size());
        assertEquals("abc\uFFFC\n\uFFFCz", SelectionUnits.flattenedSelectableText(rich));
        assertEquals(List.of("abc", "..."), paintedText(rich).stream().map(PaintedText::content).toList());
        assertEquals(Rect.of(first).layout().borderBox().right(), paintedText(rich).get(1).x(), .001);
        assertImageVisibility(document, rich, first, true);
        assertImageVisibility(document, rich, second, false);
        assertFalse(RichTextNavigation.caretPosition(rich, 7).visible());
        assertEquals(7, RichTextNavigation.linesOf(rich).get(1).endNorm());
        assertTrue(hasObjectFrame(rich, 3));
        assertFalse(hasObjectFrame(rich, 5));

        rich.getStyle().setProperty("width", Math.ceil(lines.get(0).width()) + "px");
        document.hitTest(Position.ZERO);
        assertEquals(List.of("abc..."), paintedText(rich).stream().map(PaintedText::content).toList());
        assertImageVisibility(document, rich, first, false);
        assertFalse(hasObjectFrame(rich, 3));
        assertFalse(RichTextNavigation.caretPosition(rich, 4).visible());
        rich.getStyle().removeProperty("line-clamp");
        document.hitTest(Position.ZERO);
        assertImageVisibility(document, rich, first, true);
        assertImageVisibility(document, rich, second, true);
        assertTrue(hasObjectFrame(rich, 5));
        assertTrue(RichTextNavigation.caretPosition(rich, 7).visible());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ltr", "rtl"})
    void decoratedInlineStopsBeforeTheMarkerWhenItsLastImageDoesNotFit(String direction) {
        Document document = TestDocumentFactory.createDocument();
        RichText rich = (RichText) document.createHTML("<div contenteditable style='width:240px;height:90px;"
                + "direction:" + direction + ";line-height:22px;line-clamp:1;overflow:hidden;text-overflow:ellipsis'>"
                + "<span style='display:inline;background:red'>a<img src='a.png' style='width:35px;height:16px'>"
                + "<img src='b.png' style='width:35px;height:16px'></span><br>z</div>");
        document.body.appendChild(rich);
        document.tickFrame();
        document.hitTest(Position.ZERO);
        Element span = rich.children.get(0);
        double width = TextFlowGeometry.of(rich).lines().get(0).width();
        rich.getStyle().setProperty("width", Math.ceil(width) + "px");
        document.hitTest(Position.ZERO);

        Element first = span.children.get(0);
        Element second = span.children.get(1);
        assertImageVisibility(document, rich, first, true);
        assertImageVisibility(document, rich, second, false);
        assertEquals(List.of("..."), paintedText(rich).stream().map(PaintedText::content).toList());
        assertEquals(List.of("a"), paintedText(span).stream().map(PaintedText::content).toList());
        double markerX = paintedText(rich).get(0).x();
        var image = Rect.of(first).layout().borderBox();
        var background = Rect.of(span).inlineFragments().get(0).layout().borderBox();
        assertEquals(width, Rect.of(span).layout().borderBox().width(), .001);
        assertEquals(width - 35, background.width(), .001);
        if (direction.equals("rtl")) {
            assertEquals(image.x(), markerX + Text.measureLine(Text.of(rich), "..."), .001);
            assertEquals(image.x(), background.x(), .001);
        } else {
            assertEquals(image.right(), markerX, .001);
            assertEquals(image.right(), background.right(), .001);
        }
        assertNotEquals(span, document.hitTest(new Position(markerX + 1, background.y() + 2)));
    }

    @Test
    void hiddenInlineBlockKeepsItsEditingOffsetsWithoutDrawingACaretOrAnObjectFrame() throws ReflectiveOperationException {
        Document document = TestDocumentFactory.createDocument();
        RichText rich = (RichText) document.createHTML("<div contenteditable style='height:90px;line-clamp:1'>a<br>"
                + "<div style='display:inline-block;width:100px'>b<img src='b.png' style='width:35px;height:16px'></div></div>");
        document.body.appendChild(rich);
        document.tickFrame();
        document.hitTest(Position.ZERO);
        Element unit = rich.children.get(1);
        assertEquals("b\uFFFC", SelectionUnits.flattenedSelectableText(unit));
        assertEquals(2, RichTextNavigation.lineEndOffset(unit, 0));
        assertFalse(RichTextNavigation.caretPosition(unit, 0).visible());
        assertFalse(hasObjectFrame(rich, unit, 1));
        assertImageVisibility(document, rich, unit.children.get(0), false);
        rich.getStyle().removeProperty("line-clamp");
        document.hitTest(Position.ZERO);
        assertTrue(RichTextNavigation.caretPosition(unit, 0).visible());
        assertTrue(hasObjectFrame(rich, unit, 1));
    }

    private static void assertImageVisibility(Document document, RichText rich, Element image, boolean visible) {
        Rect rect = Rect.of(image);
        var box = rect.layout().borderBox();
        assertEquals(35, box.width(), .001);
        Position center = new Position(box.x() + box.width() / 2, box.y() + box.height() / 2);
        assertEquals(visible, image == document.hitTest(center));
        assertEquals(!visible, RenderNode.isFullyCulled(rect, new AABB(0, 0, 400, 400), null));
        var hit = TextSelection.atomicObjectAt(rich, center.x, center.y);
        if (visible) assertEquals(image, hit);
        else assertNull(hit);
    }

    private static boolean hasObjectFrame(RichText rich, int start) throws ReflectiveOperationException {
        return hasObjectFrame(rich, rich, start);
    }

    private static boolean hasObjectFrame(RichText rich, Element unit, int start) throws ReflectiveOperationException {
        rich.document.getRichTextSelection().setRange(unit, start, unit, start + 1);
        var foreground = (RenderNode.ElementForegroundNode) rich.createForegroundRenderNodes().get(0);
        Recording recording = installRecording();
        try {
            Object painter = foreground.getClass().getMethod("painter").invoke(foreground);
            java.util.function.Consumer.class.getMethod("accept", Object.class).invoke(painter, newPoseStack());
            Graph.endBatch();
            return !recording.verticesOfColor(30, 144, 255).isEmpty();
        } finally {
            AuiServices.setRender(recording.previous());
        }
    }

    @Test
    void selectionHighlightOnLineClampedElementOnlyCoversTheVisibleLines() {
        Document document = TestDocumentFactory.createDocument();
        Element div = unit(document, "line-clamp: 2; width: 200px;", LONG_TEXT);
        div.selectAllInnerText();
        // 先完成布局（使用默认服务），再安装录制代理只捕获绘制。
        document.tickFrame();

        Recording recording = installRecording();
        try {
            // 前置条件：文本确实被截断（渲染行少于底层换行行），且 line-clamp:2 起效。
            double contentWidth = Box.of(div).innerSize().width();
            double contentHeight = Box.of(div).innerSize().height();
            WrappedText wrapped = Text.wrap(div);
            var rendered = TextFlowGeometry.of(div).lines().stream()
                    .flatMap(line -> line.fragments().stream()).map(TextFlowGeometry.Fragment::paintContent)
                    .filter(content -> !content.isEmpty()).toList();
            assertTrue(wrapped.lines().size() > 2,
                    "precondition: text must wrap beyond 2 lines, got " + wrapped.lines().size());
            assertTrue(rendered.size() < wrapped.lines().size(),
                    "precondition: the rendered lines must be truncated by line-clamp, got "
                            + rendered.size() + " of " + wrapped.lines().size());
            assertTrue(rendered.size() <= 2,
                    "precondition: line-clamp:2 must leave at most 2 rendered lines, got " + rendered.size());

            drawContent(div);

            // 高亮矩形只覆盖可见的两行：所有 selection-color 顶点都必须落在内容盒内。
            List<int[]> highlight = recording.verticesOfColor(0, 120, 215); // #0078D7
            assertFalse(highlight.isEmpty(), "selection highlight must emit selection-color vertices");
            Position contentPos = Rect.of(div).getContentPosition();
            for (int[] v : highlight) {
                assertTrue(v[4] >= contentPos.x - 1 && v[4] <= contentPos.x + contentWidth + 1,
                        "highlight x=" + v[4] + " must stay inside content box ["
                                + contentPos.x + ", " + (contentPos.x + contentWidth) + "]");
                assertTrue(v[5] >= contentPos.y - 1 && v[5] <= contentPos.y + contentHeight + 1,
                        "highlight y=" + v[5] + " must stay inside content box ["
                                + contentPos.y + ", " + (contentPos.y + contentHeight) + "]");
            }
            // 行带数量不超过可见行 + 1（相邻两行共享一条边）；旧实现按全部换行行绘制会多出至少一条。
            long distinctY = highlight.stream().map(v -> v[5]).distinct().count();
            assertTrue(distinctY <= rendered.size() + 1,
                    "highlight must span only the visible lines, distinct y bands=" + distinctY);
        } finally {
            AuiServices.setRender(recording.previous());
        }
    }

    @Test
    void selectionHighlightOnEllipsizedElementStopsAtTheVisibleText() {
        Document document = TestDocumentFactory.createDocument();
        Element div = unit(document,
                "white-space: nowrap; overflow: hidden; text-overflow: ellipsis; width: 100px;", LONG_TEXT);
        div.selectAllInnerText();
        // 先完成布局（使用默认服务），再安装录制代理只捕获绘制。
        document.tickFrame();

        Recording recording = installRecording();
        try {
            // 前置条件：渲染行确实被省略号截短，且以合成的 "..." 结尾。
            double contentWidth = Box.of(div).innerSize().width();
            double contentHeight = Box.of(div).innerSize().height();
            WrappedText wrapped = Text.wrap(div);
            var rendered = TextFlowGeometry.of(div).lines().stream()
                    .flatMap(line -> line.fragments().stream()).map(TextFlowGeometry.Fragment::paintContent)
                    .filter(content -> !content.isEmpty()).toList();
            assertEquals(1, wrapped.lines().size(), "precondition: nowrap must keep a single wrapped line");
            assertEquals(1, rendered.size());
            assertNotEquals(wrapped.lines().get(0), rendered.get(0),
                    "precondition: the rendered line must be shortened by the ellipsis");
            assertTrue(rendered.get(0).endsWith("..."),
                    "precondition: the rendered line must carry the synthetic ellipsis, got \"" + rendered.get(0) + "\"");

            drawContent(div);

            // 高亮止于真实文本（不含合成的 "..."）：所有 selection-color 顶点都必须在内容盒内。
            List<int[]> highlight = recording.verticesOfColor(0, 120, 215); // #0078D7
            assertFalse(highlight.isEmpty(), "selection highlight must emit selection-color vertices");
            Position contentPos = Rect.of(div).getContentPosition();
            for (int[] v : highlight) {
                assertTrue(v[4] >= contentPos.x - 1 && v[4] <= contentPos.x + contentWidth + 1,
                        "highlight x=" + v[4] + " must stop at the visible text inside content box ["
                                + contentPos.x + ", " + (contentPos.x + contentWidth) + "]");
                assertTrue(v[5] >= contentPos.y - 1 && v[5] <= contentPos.y + contentHeight + 1,
                        "highlight y=" + v[5] + " must stay inside content box ["
                                + contentPos.y + ", " + (contentPos.y + contentHeight) + "]");
            }
        } finally {
            AuiServices.setRender(recording.previous());
        }
    }

    // ------------------------------------------------------------------
    // 绘制：高亮背景来自 selection-color（默认 #0078D7）
    // ------------------------------------------------------------------

    @Test
    void selectionHighlightBackgroundUsesTheSelectionColor() {
        // 默认 selection-color：#0078D7。
        assertHighlightColor("width: 200px; height: 24px;", 0, 120, 215);
        // 自定义 selection-color：高亮背景跟随配置，而不是硬编码。
        assertHighlightColor("width: 200px; height: 24px; selection-color: #112233;", 17, 34, 51);
    }

    @Test
    void narrowingTheBoxRewrapsTheSameLogicalSelection() {
        Document document = TestDocumentFactory.createDocument();
        String content = "zero one two three four five six seven eight nine ten";
        String selected = "three four five six seven";
        int start = content.indexOf(selected);
        Element div = unit(document, "width: 640px; line-height: 20px; selection-color: #112233;", content);
        document.hitTest(new Position(0, 0));
        var selection = document.getDocumentSelection();
        selection.collapse(div, start);
        selection.extendTo(div, start + selected.length());
        assertEquals(selected, div.getSelectedInnerText());
        int wideHeight = selectionHighlightHeight(div);

        div.getStyle().setProperty("width", "100px");
        document.hitTest(new Position(0, 0));
        assertEquals(selected, div.getSelectedInnerText());
        assertEquals(start, selection.getAnchorOffset());
        assertTrue(selectionHighlightHeight(div) > wideHeight, "same offsets now paint on multiple lines");
    }

    private static int selectionHighlightHeight(Element element) {
        Recording recording = installRecording();
        try {
            drawContent(element);
            var vertices = recording.verticesOfColor(17, 34, 51);
            assertFalse(vertices.isEmpty());
            var heights = vertices.stream().mapToInt(vertex -> vertex[5]).summaryStatistics();
            return heights.getMax() - heights.getMin();
        } finally {
            AuiServices.setRender(recording.previous());
        }
    }

    private static void assertHighlightColor(String style, int r, int g, int b) {
        Document document = TestDocumentFactory.createDocument();
        Element div = unit(document, style, LONG_TEXT);
        div.selectAllInnerText();
        // 先完成布局（使用默认服务），再安装录制代理只捕获绘制。
        document.tickFrame();

        Recording recording = installRecording();
        try {
            drawContent(div);

            List<int[]> highlight = recording.verticesOfColor(r, g, b);
            assertFalse(highlight.isEmpty(),
                    "selection highlight must be drawn with selection-color #"
                            + String.format("%02X%02X%02X", r, g, b));
        } finally {
            AuiServices.setRender(recording.previous());
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /** 一个带文本子节点的普通流 div（宽高由样式决定）。 */
    private static Element unit(Document document, String style, String text) {
        Element div = new Element(document, "div");
        div.setAttribute("style", style);
        div.appendChild(new TextNode(document, text));
        document.body.appendChild(div);
        return div;
    }

    private static String leafPaintContent(Element element) {
        return TextFlowGeometry.of(element).lines().stream()
                .flatMap(line -> line.fragments().stream())
                .filter(fragment -> !fragment.atomic())
                .map(TextFlowGeometry.Fragment::content)
                .collect(Collectors.joining());
    }

    private static void assertFlexLeafPaint(String display, boolean legacyInnerText, String expected) {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width: 300px; height: 200px;");
        Element element = new Element(document, "span");
        // 宽度必须容得下整段文本（"Pure CSS" 自然宽 ≈122.7px），否则按浏览器标准
        // 直接文本会在容器内容宽处软换行、分两次绘制——本测试断言的是"不重复绘制"，
        // 不是"不换行"。
        element.setAttribute("style", "display: " + display + "; align-items: center; width: 160px; height: 32px;");
        if (legacyInnerText) element.innerText = expected;
        else element.appendChild(new TextNode(document, expected));
        document.body.appendChild(element);

        assertEquals(List.of(expected), paintedText(element).stream().map(PaintedText::content).toList(),
                "a direct-text " + display + " element must paint its text once");
    }

    private record PaintedText(String content, float x, float y) {
        static PaintedText at(Position origin, TextFlowGeometry.Fragment fragment) {
            return new PaintedText(fragment.paintContent(), (float) (origin.x + fragment.x()), (float) (origin.y + fragment.y()));
        }
    }

    private static List<PaintedText> paintedText(Element element) {
        List<PaintedText> painted = new ArrayList<>();
        AuiClientService previous = AuiServices.client();
        AuiClientService recording = (AuiClientService) Proxy.newProxyInstance(
                AuiClientService.class.getClassLoader(),
                new Class<?>[]{AuiClientService.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("drawDefaultFont")) {
                        Position p = (Position) args[3];
                        painted.add(new PaintedText((String) args[2], (float) p.x, (float) p.y));
                        return null;
                    }
                    return method.invoke(previous, args);
                });
        AuiServices.setClient(recording);
        try {
            drawContent(element);
        } finally {
            AuiServices.setClient(previous);
        }

        return painted;
    }

    /**
     * 反射构造 {@code com.mojang.blaze3d.vertex.PoseStack}：Minecraft/JOML 类型只在
     * 测试运行期 classpath 上（同 ProgressBarBackgroundPaintTest 的约定），编译期不引用。
     * <p>
     * 选中文字的“字形颜色”烘焙在 FontDrawer 的栅格纹理里（setImagePixel 写入带色调的
     * ARGB，之后经纹理批次绘制），不会以 position-color 顶点形式出现；无头环境无法断言
     * “选中文字不强制白色”，该点只能由游戏内集成测试/人工验证（见报告）。
     */
    private static Object newPoseStack() {
        try {
            return Class.forName("com.mojang.blaze3d.vertex.PoseStack").getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** 经公开的 drawContentOnly 触发元素内容绘制（含选择高亮），并冲刷 Graph 批次。 */
    private static void drawContent(Element element) {
        try {
            Class<?> poseStackClass = Class.forName("com.mojang.blaze3d.vertex.PoseStack");
            Method drawContentOnly = Element.class.getMethod("drawContentOnly", poseStackClass);
            drawContentOnly.invoke(element, newPoseStack());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        Graph.endBatch();
    }

    /** 安装记录 position-color 顶点的 AuiRenderService 代理，返回可查询的录制器。 */
    private static Recording installRecording() {
        Recording recording = new Recording();
        AuiServices.setRender(recording.proxy());
        return recording;
    }

    private static Object newMatrix4f() {
        try {
            return Class.forName("org.joml.Matrix4f").getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private record Pixels(int left, int top, int right, int bottom) {}

    /** 记录 emitVertex 的颜色/坐标，供高亮几何与颜色断言查询（同 ProgressBarBackgroundPaintTest）。 */
    private static final class Recording {
        private final Map<Object, List<int[]>> meshVertices = new IdentityHashMap<>();
        private final AuiRenderService previous = AuiServices.render();

        AuiRenderService proxy() {
            return (AuiRenderService) Proxy.newProxyInstance(
                    AuiRenderService.class.getClassLoader(),
                    new Class<?>[]{AuiRenderService.class},
                    (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "beginMesh": {
                                Object token = new Object();
                                meshVertices.put(token, new ArrayList<>());
                                return MeshBuilder.of(token);
                            }
                            case "emitVertex": {
                                Object mesh = args[0];
                                float x = (float) args[2];
                                float y = (float) args[3];
                                int r = (int) args[5];
                                int g = (int) args[6];
                                int b = (int) args[7];
                                int a = (int) args[8];
                                List<int[]> verts = meshVertices.get(mesh);
                                if (verts != null) verts.add(new int[]{r, g, b, a, Math.round(x), Math.round(y)});
                                return null;
                            }
                            case "getProjectionMatrix":
                                return newMatrix4f();
                            case "getGLVersionString":
                                return "";
                            case "isOnRenderThread":
                                return true;
                            case "recordRenderCall":
                                ((Runnable) args[0]).run();
                                return null;
                            default:
                                Class<?> rt = method.getReturnType();
                                if (rt == boolean.class) return false;
                                if (rt == int.class) return 0;
                                if (rt == float.class) return 0f;
                                return null;
                        }
                    });
        }

        AuiRenderService previous() {
            return previous;
        }

        // Graph.addRect 按两个三角形提交直角矩形。按纵坐标排序消除不同批次的遍历顺序差异。
        List<Pixels> rectangles(int r, int g, int b) {
            var vertices = verticesOfColor(r, g, b);
            assertEquals(0, vertices.size() % 6);
            List<Pixels> result = new ArrayList<>();
            for (int i = 0; i < vertices.size(); i += 6) {
                int[] start = vertices.get(i), end = vertices.get(i + 2);
                result.add(new Pixels(start[4], start[5], end[4], end[5]));
            }
            result.sort(Comparator.comparingInt(Pixels::top));
            return result;
        }

        List<int[]> verticesOfColor(int r, int g, int b) {
            List<int[]> result = new ArrayList<>();
            for (List<int[]> verts : meshVertices.values()) {
                for (int[] v : verts) {
                    if (v[0] == r && v[1] == g && v[2] == b && v[3] > 0) {
                        result.add(v);
                    }
                }
            }
            return result;
        }
    }
}
