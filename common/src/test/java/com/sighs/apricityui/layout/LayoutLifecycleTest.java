package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.measure.MeasurementScope;

import com.sighs.apricityui.dev.perf.PageOpenTiming;
import com.sighs.apricityui.dom.TextNode;
import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.parser.HTML;
import com.sighs.apricityui.render.Rect;
import com.sighs.apricityui.render.RectFrameCache;
import com.sighs.apricityui.render.RenderBatchStats;
import com.sighs.apricityui.render.TransformFrameCache;
import com.sighs.apricityui.style.Style;
import com.sighs.apricityui.style.StyleFrameCache;
import com.sighs.apricityui.style.Transition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LayoutLifecycleTest {
    private final List<Document> documents = new ArrayList<>();
    private static final String SOURCE = """
            <html><head><style>
              body { margin:0; width:320px; }
              #row { display:flex; width:240px; align-items:flex-start; }
              #grid { display:grid; flex:none; width:120px;
                      grid-template-columns:40px 80px; grid-auto-rows:20px; }
              table { width:120px; border-spacing:0; flex:none; }
              td { padding:0; } td div { height:20px; }
              #tail { height:10px; }
              #scroller { overflow:scroll; width:100px; height:40px; }
              #content { height:200px; }
            </style></head><body>
              <div id="row"><div id="grid"><div id="a"></div><div id="b"></div></div>
                <table><tr><td><div></div></td><td><div></div></td></tr></table></div>
              <div id="tail"></div>
              <div id="scroller"><div id="content"></div></div>
            </body></html>
            """;

    @AfterEach
    void cleanup() {
        documents.forEach(Document::remove);
    }

    @Test
    @SuppressWarnings("deprecation")
    void legacyElementMethodsKeepTheirSignaturesAndRefreshScrollMetrics() throws Exception {
        var commit = Element.class.getMethod("commitScrollMetricsFromLayout");
        var recompute = Element.class.getMethod("recomputeStyleSelf");
        assertEquals(void.class, commit.getReturnType());
        assertEquals(boolean.class, recompute.getReturnType());
        assertTrue(commit.isAnnotationPresent(Deprecated.class));
        assertTrue(recompute.isAnnotationPresent(Deprecated.class));

        Document document = create("legacy-element");
        Element scroller = document.getElementById("scroller");
        Element content = document.getElementById("content");
        scroller.commitScrollMetricsFromLayout();
        assertEquals(200, scroller.scrollHeight, 0.001);
        content.getStyle().setProperty("height", "310px");
        scroller.commitScrollMetricsFromLayout();
        assertEquals(310, scroller.scrollHeight, 0.001);
        assertFalse(scroller.recomputeStyleSelf());

        Element grid = document.getElementById("grid");
        grid.commitScrollMetricsFromLayout();
        assertEquals(120, grid.scrollWidth, 0.001);
    }

    @Test
    void mixedLayoutsRefreshQueriesAndCommittedGeometryAfterStyleAndTreeChanges() {
        Document document = create("mixed");
        document.commitRenderState();
        Element grid = document.getElementById("grid");
        Element b = document.getElementById("b");
        Element tail = document.getElementById("tail");
        assertEquals(40, Position.getOffset(b).x, 0.001);
        assertEquals(20, Position.getOffset(tail).y, 0.001);

        grid.getStyle().setProperty("grid-template-columns", "60px 60px");
        document.flushPendingStyleUpdates();
        assertEquals(60, Position.getOffset(b).x, 0.001);
        assertEquals(60, Size.of(b).width(), 0.001);
        assertTrue(frame(document));
        assertEquals(60, b.getLayout().getCommittedRectIfValid().getBodyRectPosition().x, 0.001);

        Element extra = document.createElement("div");
        grid.appendChild(extra);
        assertEquals(40, Size.of(grid).height(), 0.001);
        assertTrue(frame(document));
        assertEquals(40, tail.getLayout().getCommittedRectIfValid().getBodyRectPosition().y, 0.001);
        grid.removeChild(extra);
        assertEquals(20, Size.of(grid).height(), 0.001);
        assertTrue(frame(document));
        assertEquals(20, tail.getLayout().getCommittedRectIfValid().getBodyRectPosition().y, 0.001);
    }

    @Test
    void textNodeMutationInvalidatesMeasuredAndCommittedContent() {
        Document document = create("text");
        Element text = document.createElement("div");
        text.setAttribute("style", "width:60px;font-size:16px;line-height:20px;overflow-wrap:anywhere");
        TextNode node = new TextNode(document, "one");
        text.appendChild(node);
        document.body.appendChild(text);
        document.commitRenderState();
        double before = Size.of(text).height();
        node.setData("one two three four five six seven eight nine ten");
        assertTrue(frame(document));
        assertTrue(Size.of(text).height() > before);
        assertEquals(Size.of(text).height(), text.getLayout().getCommittedRectIfValid().getBodyRectSize().height(), 0.001);
    }

    @Test
    void unchangedPaintAndTransformFramesKeepMeasurementAndAvoidFullCommits() {
        Document document = create("paths");
        document.commitRenderState();
        assertTrue(frame(document)); // Scrollbar gutters settle after the first metrics commit.
        Element element = document.getElementById("b");
        Size size = Size.of(element);
        Rect rect = element.getLayout().getCommittedRectIfValid();
        assertTrue(frame(document));
        assertEquals(0, RenderBatchStats.lastFullCommits());
        assertEquals(0, RenderBatchStats.lastTransformCommits());

        element.getStyle().setProperty("color", "red");
        assertTrue(frame(document));
        assertEquals(0, RenderBatchStats.lastFullCommits());
        assertSame(size, Size.of(element));

        element.getStyle().setProperty("transform", "translateX(10px)");
        assertTrue(frame(document));
        assertEquals(0, RenderBatchStats.lastFullCommits());
        assertEquals(1, RenderBatchStats.lastTransformCommits());
        assertSame(size, Size.of(element));
        assertEquals(10, element.getLayout().getCommittedWorldTransformIfValid().m30(), 0.001);
        Position after = element.getLayout().getCommittedRectIfValid().getBodyRectPosition();
        assertEquals(rect.getBodyRectPosition().x, after.x, 0.001);
        assertEquals(rect.getBodyRectPosition().y, after.y, 0.001);

        document.getElementById("grid").getStyle().setProperty("width", "140px");
        assertTrue(frame(document));
        assertEquals(1, RenderBatchStats.lastFullCommits());
    }

    @Test
    void scrollTranslationUpdatesGeometryWithoutFullLayout() {
        Document document = create("scroll");
        document.commitRenderState();
        assertTrue(frame(document));
        Element scroller = document.getElementById("scroller");
        Element content = document.getElementById("content");
        double before = content.getLayout().getCommittedRectIfValid().getBodyRectPosition().y;
        scroller.setScrollTop(15);
        try (var probe = MeasurementScope.probeMeasurements()) {
            assertTrue(frame(document));
            assertEquals(0, RenderBatchStats.lastFullCommits());
            Position after = content.getLayout().getCommittedRectIfValid().getBodyRectPosition();
            assertTrue(after.y < before);
            assertSame(content, document.hitTest(new Position(after.x + 1, before + 1)));
            assertEquals(0, probe.count());
        }
    }

    @Test
    void draggingScrollbarPublishesHitGeometryAndShrinkingContentSettlesOffset() {
        Document document = create("scroll-thumb");
        Element scroller = document.getElementById("scroller");
        Element content = document.getElementById("content");
        content.getStyle().setProperty("position", "relative");
        Element marker = document.createElement("div");
        marker.setAttribute("style", "position:absolute;bottom:0;left:0;width:20px;height:20px");
        content.appendChild(marker);
        document.hitTest(new Position(0, 0));
        assertTrue(frame(document), "initial thumb geometry");
        Rect rect = scroller.getLayout().getCommittedRectIfValid();
        Position origin = rect.getBodyRectPosition();
        double x = origin.x + rect.getBodyRectSize().width() - scroller.getVerticalScrollbarGutter() / 2;
        double y = origin.y + 4;
        Position hit = new Position(origin.x + 1, origin.y + ScrollLayout.metrics(scroller).port().height() - 5);
        assertSame(content, document.hitTest(hit));
        try (var probe = MeasurementScope.probeMeasurements()) {
            assertTrue(scroller.handleScrollbarMouseDown(new MouseEvent("mousedown", new Position(x, y), 0, false)), "press thumb");
            assertTrue(scroller.handleScrollbarMouseMove(new MouseEvent("mousemove", new Position(x, y + 100), 0, false)));
            assertTrue(scroller.handleScrollbarMouseUp(new MouseEvent("mouseup", new Position(x, y + 100), 0, false)));
            assertTrue(scroller.getScrollTop() > 100, "thumb jumped to end");
            assertSame(marker, document.hitTest(hit));
            assertNotSame(marker, document.hitTest(new Position(hit.x, hit.y + 6)), "gutter clips the last row");
            assertEquals(0, probe.count());
        }
        content.getStyle().setProperty("height", "10px");
        assertTrue(frame(document));
        assertEquals(0, Math.max(0, scroller.scrollHeight - ScrollLayout.metrics(scroller).port().height()));
        for (int i = 0; i < 512 && scroller.getScrollTop() != 0; i++) {
            assertTrue(frame(document));
        }
        assertEquals(0, scroller.getScrollTop());
    }

    @Test
    void draggingSelectionReusesCommittedCharacterPositions() {
        Document document = create("text-drag");
        Element text = document.createElement("div");
        text.setAttribute("style", "width:240px;font-size:16px;line-height:20px;user-select:text");
        text.setTextContent("one two three");
        document.body.appendChild(text);
        document.hitTest(new Position(0, 0));
        assertTrue(frame(document), "initial text geometry");
        TextFlowGeometry flow = TextFlowGeometry.of(text);
        var line = flow.lines().get(0).fragments().get(0);
        Position origin = text.getLayout().getCommittedRectIfValid().getContentPosition();
        Position start = new Position(origin.x + line.x() + 0.1, origin.y + line.y() + 3);
        Position end = new Position(origin.x + line.x() + line.advances().xAt(7), start.y);
        try (var probe = MeasurementScope.probeMeasurements()) {
            assertSame(text, document.hitTest(start));
            MouseEvent.tiggerEvent(new MouseEvent("mousedown", document.documentToScreenPosition(start), 0, false), document);
            MouseEvent.tiggerEvent(new MouseEvent("mousemove", document.documentToScreenPosition(end), 0, false), document);
            MouseEvent.tiggerEvent(new MouseEvent("mouseup", document.documentToScreenPosition(end), 0, false), document);
            assertEquals("one two", text.getSelectedInnerText());
            assertTrue(frame(document));
            assertSame(flow, TextFlowGeometry.of(text));
            assertEquals(0, probe.count());
        }
    }

    @Test
    void textColorAnimationKeepsCommittedLayoutAndRepaints() {
        Document document = create("text-color-animation");
        Element text = document.createElement("div");
        text.setAttribute("style", "width:200px;color:#000000;transition:color 1000ms linear -500ms");
        text.setTextContent("color only");
        document.body.appendChild(text);
        document.hitTest(new Position(0, 0));
        assertTrue(frame(document));
        Rect rect = text.getLayout().getCommittedRectIfValid();
        TextFlowGeometry flow = TextFlowGeometry.of(text);
        long visual = document.getVisualVersion();
        text.getStyle().setProperty("color", "#ffffff");
        try (var probe = MeasurementScope.probeMeasurements()) {
            assertTrue(frame(document, () ->
                    assertNotEquals(text.getRawComputedStyle().color, text.getComputedStyle().color, "sampled color")));
            assertTrue(document.getVisualVersion() > visual);
            assertSame(rect, text.getLayout().getCommittedRectIfValid());
            assertSame(flow, TextFlowGeometry.of(text));
            assertEquals(0, probe.count());
        }
    }

    @Test
    void transformAnimationMovesHitBoundsAndPublishesItsFinalFrame() throws InterruptedException {
        Document document = create("animated-hit");
        Element target = document.createElement("div");
        target.setAttribute("style", "width:20px;height:20px;transform:translateX(0px);"
                + "transition:transform 500ms linear -350ms");
        document.body.appendChild(target);
        document.hitTest(new Position(0, 0));
        assertTrue(frame(document));
        Rect rect = target.getLayout().getCommittedRectIfValid();
        Position initial = rect.getBodyRectPosition();
        assertSame(target, document.hitTest(new Position(initial.x + 5, initial.y + 5)));

        target.getStyle().setProperty("transform", "translateX(100px)");
        try (var probe = MeasurementScope.probeMeasurements()) {
            assertTrue(frame(document));
            assertSame(rect, target.getLayout().getCommittedRectIfValid());
            var moved = target.getBoundingClientRect();
            assertEquals(initial.x + 70, moved.x, 4);
            assertSame(target, document.hitTest(new Position(moved.x + 5, moved.y + 5)));
            assertNotSame(target, document.hitTest(new Position(initial.x + 5, initial.y + 5)));
            Thread.sleep(175);
            assertTrue(frame(document));
            var end = target.getBoundingClientRect();
            assertEquals(initial.x + 100, end.x, .001);
            assertSame(target, document.hitTest(new Position(end.x + 5, end.y + 5)));
            assertEquals(0, probe.count());
        }
    }

    @Test
    void renderLifecycleCompletesInitialSlicesAndReleasesFrameScopes() {
        String enabled = System.getProperty("apricityui.layout.sliceInitialCommit");
        String budget = System.getProperty("apricityui.layout.initialCommitSliceMs");
        try {
            System.setProperty("apricityui.layout.sliceInitialCommit", "true");
            System.setProperty("apricityui.layout.initialCommitSliceMs", "0.000001");
            Document document = create("sliced");
            int frames = 1;
            while (!frame(document)) assertTrue(++frames < 500);
            assertTrue(frames > 1);
            assertFalse(document.getLayout().needsInitialFullCommit());
            assertFalse(document.getLayout().isInitialCommitSlicing());
            assertFalse(MeasurementScope.isActive());
            assertNotNull(document.getElementById("b").getLayout().getCommittedRectIfValid());
            assertTrue(frame(document));
            assertEquals(0, RenderBatchStats.lastFullCommits());
        } finally {
            restore("apricityui.layout.sliceInitialCommit", enabled);
            restore("apricityui.layout.initialCommitSliceMs", budget);
        }
    }

    @Test
    void tickAndHitTestTransformCommitsAreTargetedAndNotRepeatedAtRender() {
        Document document = create("tick-transform");
        document.commitRenderState();
        assertTrue(frame(document));
        Element target = document.getElementById("b");
        Element unrelated = document.getElementById("tail");
        Rect unchanged = unrelated.getLayout().getCommittedRectIfValid();
        RenderBatchStats.beginFrame();
        try {
            target.getStyle().setProperty("transform", "translateX(17px)");
            document.commitStyleRecalc();
            document.commitRenderState();
            assertEquals(17, target.getLayout().getCommittedWorldTransformIfValid().m30(), .001);
            assertSame(unchanged, unrelated.getLayout().getCommittedRectIfValid());
            document.prepareRender();
        } finally {
            RenderBatchStats.endFrame();
        }
        assertEquals(0, RenderBatchStats.lastFullCommits());
        assertEquals(1, RenderBatchStats.lastTransformCommits());

        RenderBatchStats.beginFrame();
        try {
            target.getStyle().setProperty("transform", "translateX(29px)");
            document.commitStyleRecalc();
            document.hitTest(new Position(72, 5));
            assertEquals(29, target.getLayout().getCommittedWorldTransformIfValid().m30(), .001);
            document.prepareRender();
        } finally {
            RenderBatchStats.endFrame();
        }
        assertEquals(0, RenderBatchStats.lastFullCommits());
        assertEquals(1, RenderBatchStats.lastTransformCommits());
    }

    @Test
    void fullLayoutCountsIdentifyRelayoutAndHitTestSources() {
        Document document = create("reasons");
        document.commitRenderState();
        assertTrue(frame(document));
        long relayout = RenderBatchStats.fullCommitsForReason(RenderBatchStats.FullCommitReason.RELAYOUT);
        document.getElementById("grid").getStyle().setProperty("width", "140px");
        assertTrue(frame(document));
        assertEquals(relayout + 1, RenderBatchStats.fullCommitsForReason(RenderBatchStats.FullCommitReason.RELAYOUT));
        long hitTest = RenderBatchStats.fullCommitsForReason(RenderBatchStats.FullCommitReason.HIT_TEST);
        document.getElementById("grid").getStyle().setProperty("width", "160px");
        document.commitStyleRecalc();
        document.hitTest(new Position(10, 10));
        assertEquals(hitTest + 1, RenderBatchStats.fullCommitsForReason(RenderBatchStats.FullCommitReason.HIT_TEST));
        assertTrue(frame(document));
        assertEquals(0, RenderBatchStats.lastFullCommits());
    }

    @Test
    void pendingLayoutAndActiveMotionShareOneGeometryCommit() {
        Document document = create("coalesced-motion");
        document.commitRenderState();
        assertTrue(frame(document));
        Element grid = document.getElementById("grid");
        grid.getStyle().setProperty("width", "200px");
        document.commitStyleRecalc();
        Style end = grid.getRawComputedStyle().clone();
        end.transition = "width 1000ms linear -500ms";
        Style start = end.clone();
        start.width = "100px";
        Transition.create(grid, start, end);
        try {
            assertFalse(document.commitPendingStyleRecalcForRender(), "only queued geometry, not new styles, should remain");
            assertTrue(frame(document));
            assertEquals(1, RenderBatchStats.lastFullCommits(), "pending layout must not commit before motion and then again after it");
            assertEquals(150, grid.getLayout().getCommittedRectIfValid().getBodyRectSize().width(), 1);
        } finally {
            Style stopped = end.clone();
            stopped.transition = "none";
            Transition.create(grid, end, stopped);
        }
    }

    private Document create(String suffix) {
        String path = "test://layout-lifecycle/" + suffix;
        HTML.putTemple(path, SOURCE);
        Document document = new Document(path, false);
        documents.add(document);
        document.refresh();
        return document;
    }

    private static boolean frame(Document document) {
        return frame(document, () -> {});
    }

    private static boolean frame(Document document, Runnable inspectFrame) {
        RenderBatchStats.beginFrame();
        RectFrameCache.begin();
        TransformFrameCache.begin();
        MeasurementScope.begin();
        StyleFrameCache.begin();
        try {
            boolean ready = document.prepareRender();
            if (ready) inspectFrame.run();
            return ready;
        } finally {
            StyleFrameCache.end();
            MeasurementScope.end();
            TransformFrameCache.end();
            RectFrameCache.end();
            RenderBatchStats.endFrame();
        }
    }

    private static void restore(String property, String value) {
        if (value == null) System.clearProperty(property); else System.setProperty(property, value);
    }

    // ------------------------------------------------------------------
    // 开屏路径：首次全量几何提交交给渲染分片，避免 tick 单帧同步做完整页
    // ------------------------------------------------------------------

    @Test
    void openingEntryDefersInitialGeometryToRenderSlices() {
        Document document = createDeferred("deferred");
        assertTrue(document.isInitialCommitDeferred());
        document.commitRenderState();
        assertTrue(document.getLayout().needsInitialFullCommit(), "tick 不得同步完成首次全量提交");
        assertNull(document.getElementById("b").getLayout().getCommittedRectIfValid());

        boolean complete = false;
        for (int i = 0; i < 64 && !complete; i++) complete = frame(document);
        assertTrue(complete, "渲染帧必须把几何分片建完");
        assertFalse(document.getLayout().needsInitialFullCommit());
        assertNotNull(document.getElementById("b").getLayout().getCommittedRectIfValid());
    }

    @Test
    void passiveProbeDoesNotForceDeferredGeometryButRealHitTestDoes() {
        Document document = createDeferred("deferred-probe");
        document.commitRenderState();
        assertTrue(document.getLayout().needsInitialFullCommit());

        assertNull(document.hitTestIfComplete(new Position(5, 5)),
                "hover/光标探测在几何未就绪时返回空，而不是把整页同步建出来");
        assertTrue(document.getLayout().needsInitialFullCommit(), "被动探测不得触发展开几何");

        assertNotNull(document.hitTest(new Position(5, 5)), "真实输入必须按完整几何命中");
        assertFalse(document.getLayout().needsInitialFullCommit());
    }

    @Test
    void nonOpeningEntryKeepsSynchronousGeometryAfterTick() {
        String path = "test://layout-lifecycle/plain-create";
        HTML.putTemple(path, SOURCE);
        Document document = new Document(path, false);
        documents.add(document);
        document.refresh();
        assertFalse(document.isInitialCommitDeferred(), "普通创建入口保持原同步语义");
        document.commitRenderState();
        assertFalse(document.getLayout().needsInitialFullCommit());
        assertNotNull(document.getElementById("b").getLayout().getCommittedRectIfValid());
    }

    @Test
    void disabledSlicerKeepsSynchronousCommitForOpeningEntry() {
        String enabled = System.getProperty("apricityui.layout.sliceInitialCommit");
        try {
            System.setProperty("apricityui.layout.sliceInitialCommit", "false");
            Document document = createDeferred("deferred-no-slice");
            document.commitRenderState();
            assertFalse(document.getLayout().needsInitialFullCommit());
            assertNotNull(document.getElementById("b").getLayout().getCommittedRectIfValid());
        } finally {
            restore("apricityui.layout.sliceInitialCommit", enabled);
        }
    }

    private Document createDeferred(String suffix) {
        String path = "test://layout-lifecycle/" + suffix;
        HTML.putTemple(path, SOURCE);
        Document document = Document.create(path, (PageOpenTiming) null);
        assertNotNull(document);
        documents.add(document);
        return document;
    }

    // ------------------------------------------------------------------
    // motion 布局根：out-of-flow 只提交自己的子树，in-flow 才整页回退
    // ------------------------------------------------------------------

    @Test
    void outOfFlowMotionCommitsOnlyItsSubtree() {
        Document document = create("motion-subtree");
        Element absolute = document.createElement("div");
        absolute.setAttribute("style", "position:absolute;left:0;top:0;width:20px;height:20px");
        document.body.appendChild(absolute);
        document.commitRenderState();
        for (int i = 0; i < 64 && !frame(document); i++) {
            // 初始几何分片建完
        }
        Element unrelated = document.getElementById("b");
        assertNotNull(unrelated);
        Rect untouched = unrelated.getLayout().getCommittedRectIfValid();
        assertNotNull(untouched);

        Style start = absolute.getRawComputedStyle().clone();
        Style end = start.clone();
        end.left = "40px";
        end.transition = "left 1000ms linear -500ms";
        Transition.create(absolute, start, end);
        try {
            assertTrue(frame(document));
            assertEquals(0, RenderBatchStats.lastFullCommits(),
                    "绝对定位元素的位置动画不得整页重排");
            assertEquals(1, RenderBatchStats.lastSubtreeCommits(),
                    "只应重建该元素自己的子树");
            assertSame(untouched, unrelated.getLayout().getCommittedRectIfValid(),
                    "无关元素的已提交几何不应被重建");
        } finally {
            Style stopped = end.clone();
            stopped.transition = "none";
            Transition.create(absolute, end, stopped);
        }
    }

    @Test
    void outOfFlowStyleChangesCommitOnlyTheirSubtreeOnTickAndRender() {
        Document document = create("style-subtree");
        Element absolute = document.createElement("div");
        absolute.setAttribute("style", "position:absolute;left:0;top:0;width:20px;height:20px");
        document.body.appendChild(absolute);
        document.commitRenderState();
        assertTrue(frame(document));
        Element unrelated = document.getElementById("b");
        Rect untouched = unrelated.getLayout().getCommittedRectIfValid();
        absolute.getStyle().setProperty("width", "60px");
        assertTrue(frame(document));
        assertEquals(0, RenderBatchStats.lastFullCommits());
        assertEquals(1, RenderBatchStats.lastSubtreeCommits());
        assertEquals(60, absolute.getLayout().getCommittedRectIfValid().getBodyRectSize().width(), .001);
        assertSame(untouched, unrelated.getLayout().getCommittedRectIfValid());
        RenderBatchStats.beginFrame();
        try {
            absolute.getStyle().setProperty("width", "80px");
            document.commitStyleRecalc();
            document.commitRenderState();
        } finally {
            RenderBatchStats.endFrame();
        }
        assertEquals(0, RenderBatchStats.lastFullCommits());
        assertEquals(1, RenderBatchStats.lastSubtreeCommits());
        assertEquals(80, absolute.getLayout().getCommittedRectIfValid().getBodyRectSize().width(), .001);
        assertSame(untouched, unrelated.getLayout().getCommittedRectIfValid());
    }

    @Test
    void inFlowMotionStillFallsBackToWholeDocument() {
        Document document = create("motion-flow");
        document.commitRenderState();
        for (int i = 0; i < 64 && !frame(document); i++) {
            // 初始几何分片建完
        }
        Element grid = document.getElementById("grid");
        Style start = grid.getRawComputedStyle().clone();
        Style end = start.clone();
        end.width = "160px";
        end.transition = "width 1000ms linear -500ms";
        Transition.create(grid, start, end);
        try {
            assertTrue(frame(document));
            assertEquals(0, RenderBatchStats.lastSubtreeCommits(),
                    "in-flow 尺寸变化会影响祖先与兄弟，不能走子树提交");
            assertTrue(RenderBatchStats.lastFullCommits() >= 1);
        } finally {
            Style stopped = end.clone();
            stopped.transition = "none";
            Transition.create(grid, end, stopped);
        }
    }
}
