package com.sighs.apricityui.layout;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.parser.HTML;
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
        document.commitImmediateScroll(inner, 0, 12);
        assertEquals(y, marker.getLayout().getCommittedRectIfValid().position.y, .001);
        assertEquals(y, Position.forRender(marker).y, .001);
        outer.scrollTop = 7;
        document.commitImmediateScroll(outer, 0, 7);
        assertEquals(y - 7, marker.getLayout().getCommittedRectIfValid().position.y, .001);
        assertEquals(y - 7, Position.forRender(marker).y, .001);
    }
}
