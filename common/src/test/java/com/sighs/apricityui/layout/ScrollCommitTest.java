package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.geometry.LayoutResult;
import com.sighs.apricitylayout.api.geometry.Rect;
import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.parser.HTML;
import com.sighs.apricityui.render.RenderBatchStats;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

class ScrollCommitTest {
    private Document document;

    private void open(String name, String body) {
        Size.setViewportOverride(640, 480);
        String path = "test://scroll-commit/" + name;
        HTML.putTemple(path, "<html><body style='margin:0'>" + body + "</body></html>");
        document = new Document(path, false);
        document.refresh();
    }

    @AfterEach
    void cleanup() {
        if (document != null) document.remove();
        Size.clearViewportOverride();
    }

    @Test
    void visibleAndClipIgnoreProgrammaticScrollingWhileHiddenAllowsIt() {
        open("programmatic", """
                <div id="visible" style="overflow:visible;width:100px;height:60px"><div style="width:180px;height:160px"></div></div>
                <div id="clip" style="overflow:clip;width:100px;height:60px"><div style="width:180px;height:160px"></div></div>
                <div id="hidden" style="overflow:hidden;width:100px;height:60px"><div style="width:180px;height:160px"></div></div>
                """);
        document.tickFrame();
        for (String id : new String[]{"visible", "clip"}) {
            Element element = document.getElementById(id);
            element.scrollTo(40, 50);
            assertEquals(0, element.getTargetScrollLeft());
            assertEquals(0, element.getTargetScrollTop());
            assertFalse(document.stepScrollRender());
            assertEquals(0, element.getScrollLeft());
            assertEquals(0, element.getScrollTop());
        }
        Element hidden = document.getElementById("hidden");
        hidden.scrollTo(40, 50);
        assertTrue(document.stepScrollRender());
        assertTrue(hidden.getScrollLeft() > 0 && hidden.getScrollTop() > 0);
    }

    @ParameterizedTest
    @CsvSource({"20,160", "160,20", "160,240"})
    void changesBetweenSlicesReplaceTrialScrollMetrics(int before, int after) {
        open("slices-" + after, """
                <div id="scroller" style="overflow:auto;width:100px;height:60px">
                  <div id="child" style="height:%dpx"></div>
                </div>
                """.formatted(before));
        Element scroller = document.getElementById("scroller");
        Element child = document.getElementById("child");
        int count = 0;
        do {
            assertFalse(LayoutCommit.commitInitialSlice(document, 1));
            assertTrue(++count < 100);
        } while (document.getLayout().getInitialCommitSlice().textCursor == 0);
        child.setAttribute("style", "height:" + after + "px");
        document.commitRenderStateForMotion();
        while (!LayoutCommit.commitInitialSlice(document, 1)) assertTrue(++count < 200);
        var metrics = ScrollLayout.metrics(scroller);
        assertEquals(after > 60, metrics.vertical());
        assertEquals(Math.max(60, after), scroller.scrollHeight, .001);
        assertEquals(100 - metrics.verticalGutter(), child.getLayout().getCommittedRectIfValid().layout().borderBox().width(), .001);
    }

    @Test
    void resizingAnAbsoluteSiblingKeepsUnrelatedAutoScrollGeometry() {
        open("local", """
                <div id="scroller" style="overflow:auto;width:100px;height:60px">
                  <div id="child" style="height:160px"></div>
                </div>
                <div id="sibling" style="position:absolute;left:10px;width:20px"></div>
                """);
        document.tickFrame();
        Element scroller = document.getElementById("scroller");
        Element child = document.getElementById("child");
        Element sibling = document.getElementById("sibling");
        var metrics = ScrollLayout.metrics(scroller);
        assertTrue(metrics.verticalGutter() > 0);
        var childSize = Size.of(child);
        var childRect = child.getLayout().getCommittedRectIfValid();
        assertNotNull(childRect);

        sibling.getStyle().setProperty("width", "40px");
        document.commitStyleRecalc();
        document.commitRenderState();

        assertEquals(40, sibling.getLayout().getCommittedRectIfValid().layout().borderBox().width(), .001);
        assertSame(metrics, ScrollLayout.metrics(scroller));
        assertSame(childSize, Size.of(child));
        assertSame(childRect, child.getLayout().getCommittedRectIfValid());
    }

    @Test
    void absoluteDescendantsSkipStaticScrollersAndFollowTheirContainingBlock() {
        open("position", """
                <div id="outer" style="position:relative;overflow:hidden;width:150px;height:100px">
                  <div id="inner" style="overflow:hidden;height:60px">
                    <div style="height:200px"></div>
                    <div style="position:absolute;top:30px;width:20px;height:20px"><div id="marker"></div></div>
                  </div>
                  <div style="height:200px"></div>
                </div>
                """);
        document.tickFrame();
        Element marker = document.getElementById("marker");
        Element outer = document.getElementById("outer");
        Element inner = document.getElementById("inner");
        double y = marker.getLayout().getCommittedRectIfValid().position.y;
        inner.scrollTop = 12;
        document.commitImmediateScroll(inner);
        assertEquals(y, marker.getLayout().getCommittedRectIfValid().position.y, .001);
        assertEquals(y, Position.forRender(marker).y, .001);
        outer.scrollTop = 7;
        document.commitImmediateScroll(outer);
        assertEquals(y - 7, marker.getLayout().getCommittedRectIfValid().position.y, .001);
        assertEquals(y - 7, Position.forRender(marker).y, .001);
    }

    @Test
    void simultaneousScrollDoesNotTranslateAnAncestorTwiceWhenResolvingTransforms() {
        open("nested", """
                <div id="outer" style="position:relative;overflow:hidden;width:150px;height:100px">
                  <div id="wrapper" style="margin-left:-3px;margin-top:-2px;width:300px;height:220px">
                    <div id="inner" style="overflow:hidden;width:180px;height:120px;transform:scale(1.25)">
                      <div id="content" style="width:380px;height:280px;padding:4px;border:2px solid">text</div>
                      <div id="absolute" style="position:absolute;left:70px;top:50px;width:20px;height:20px"></div>
                      <div id="fixed" style="position:fixed;left:90px;top:60px;width:30px;height:30px">
                        <div id="child" style="height:10px"></div>
                      </div>
                    </div>
                  </div>
                </div>
                """);
        document.tickFrame();
        Element outer = document.getElementById("outer");
        Element inner = document.getElementById("inner");
        Element content = document.getElementById("content");
        var initial = content.getLayout().getCommittedRectIfValid();
        var start = initial.position;
        outer.scrollTo(33.25, 24.5);
        inner.scrollTo(12.75, 15.5);
        try (var probe = MeasurementScope.probeMeasurements()) {
            assertTrue(document.prepareRender());
            assertEquals(0, probe.count());
        }
        assertTrue(outer.scrollLeft > 0 && outer.scrollTop > 0 && inner.scrollLeft > 0 && inner.scrollTop > 0);
        assertSame(initial, content.getLayout().getCommittedRectIfValid());
        assertEquals(start.x - outer.scrollLeft - inner.scrollLeft, initial.position.x, .001);
        assertEquals(start.y - outer.scrollTop - inner.scrollTop, initial.position.y, .001);
        assertParity("wrapper", "inner", "content", "absolute", "fixed", "child");
    }

    @Test
    void inverseScalesStopCancellingWhenTheirOriginsMoveApart() {
        open("inverse", """
                <div id="outer" style="overflow:hidden;width:100px;height:60px;transform:scale(2);transform-origin:0 0">
                  <div id="inner" style="width:200px;height:180px;transform:scale(0.5);transform-origin:0 0"></div>
                </div>
                """);
        document.tickFrame();
        Element outer = document.getElementById("outer");
        var state = document.getElementById("inner").getLayout();
        assertEquals(0, state.getCommittedWorldTransformIfValid().m31(), .001);
        outer.scrollTop = 10;
        document.commitImmediateScroll(outer);
        double fast = state.getCommittedWorldTransformIfValid().m31();
        assertParity("inner");
        assertEquals(-10, state.getCommittedWorldTransformIfValid().m31(), .001);
        assertEquals(-10, fast, .001);
    }

    @Test
    void viewportScrollDoesNotChangeTheStaticAnchorOfFixedContentOnRelayout() {
        open("viewport", """
                <div style="height:20px"></div>
                <div style="width:900px;height:800px;margin-left:8px">
                  <div id="fixed" style="position:fixed;width:30px;height:10px"></div>
                  <div id="absolute" style="position:absolute;left:28px;top:30px;width:30px;height:10px"></div>
                </div>
                """);
        document.tickFrame();
        Element viewport = document.documentElement;
        viewport.scrollLeft = 4.5;
        viewport.scrollTop = 10.25;
        document.commitImmediateScroll(viewport);
        var fixed = document.getElementById("fixed").getLayout().getCommittedRectIfValid().position;
        var absolute = document.getElementById("absolute").getLayout().getCommittedRectIfValid().position;
        assertEquals(8, fixed.x, .001);
        assertEquals(20, fixed.y, .001);
        assertEquals(23.5, absolute.x, .001);
        assertEquals(19.75, absolute.y, .001);
        assertParity("fixed", "absolute");
    }

    @Test
    void stickyAndItsTextFollowTheHeaderThroughPinReleaseAndReturn() {
        open("sticky", """
                <div id="port" style="overflow:hidden;width:100px;height:80px">
                  <div style="width:220px;height:160px">
                    <div style="height:25px"></div>
                    <div id="header" style="position:sticky;top:10px;left:10%;width:30px;height:20px;margin-left:20px">
                      <div id="label" style="font-size:10px;line-height:12px">abc</div>
                    </div>
                  </div>
                  <div style="height:180px"></div>
                </div>
                """);
        document.tickFrame();
        Element port = document.getElementById("port");
        Element label = document.getElementById("label");
        // Same sticky thresholds as FloatStickyBrowserGeometryTest, with a text descendant.
        for (int[] frame : new int[][]{{60, 60, 10, 10}, {120, 155, 10, -15}, {0, 0, 20, 25}}) {
            var rect = label.getLayout().getCommittedRectIfValid();
            var flow = TextFlowGeometry.of(label);
            port.scrollLeft = port.targetScrollLeft = frame[0];
            port.scrollTop = port.targetScrollTop = frame[1];
            try (var probe = MeasurementScope.probeMeasurements()) {
                document.commitImmediateScroll(port);
                assertSame(rect, label.getLayout().getCommittedRectIfValid());
                assertSame(flow, TextFlowGeometry.of(label));
                assertEquals(0, probe.count());
            }
            assertEquals(frame[2], rect.position.x, .001);
            assertEquals(frame[3], rect.position.y, .001);
            assertParity("header", "label");
        }
    }

    private void assertParity(String... ids) {
        LayoutResult[] fast = new LayoutResult[ids.length];
        for (int i = 0; i < ids.length; i++) {
            Element element = document.getElementById(ids[i]);
            var rect = element.getLayout().getCommittedRectIfValid();
            assertNotNull(rect, ids[i]);
            fast[i] = rect.layout();
            Position origin = Position.forRender(element);
            assertEquals(origin.x, rect.position.x, .001, ids[i] + " x");
            assertEquals(origin.y, rect.position.y, .001, ids[i] + " y");
            assertBox(ids[i], AuiLayoutBridge.resolve(element).borderBox(), fast[i].borderBox());
        }
        // Drop local offsets too. A full commit alone can reuse the fast path's valid geometry.
        document.documentElement.getLayout().invalidateLayoutSubtree();
        LayoutCommit.commitNow(document, RenderBatchStats.FullCommitReason.EXPLICIT);
        for (int i = 0; i < ids.length; i++) {
            var full = document.getElementById(ids[i]).getLayout().getCommittedRectIfValid().layout();
            assertBox(ids[i], full.borderBox(), fast[i].borderBox());
            assertBox(ids[i], full.paddingBox(), fast[i].paddingBox());
            assertBox(ids[i], full.clientBox(), fast[i].clientBox());
            assertBox(ids[i], full.contentBox(), fast[i].contentBox());
            assertEquals(full.baseline(), fast[i].baseline(), .001, ids[i]);
        }
    }

    private static void assertBox(String id, Rect expected, Rect actual) {
        assertArrayEquals(new double[]{expected.x(), expected.y(), expected.width(), expected.height()},
                new double[]{actual.x(), actual.y(), actual.width(), actual.height()}, .001, id);
    }
}
