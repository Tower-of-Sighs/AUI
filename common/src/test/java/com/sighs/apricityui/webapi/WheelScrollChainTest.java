package com.sighs.apricityui.webapi;

import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.parser.HTML;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WheelScrollChainTest {
    private Document document;
    private Element inner;
    private Element outer;
    private Element child;

    private void open(String childStyle) {
        String path = "test://wheel-chain/" + childStyle.hashCode();
        HTML.putTemple(path, """
                <html><head><style>
                html,body{margin:0;overflow:hidden}
                #outer,#inner{overflow:auto;scrollbar-width:none}
                #outer{width:200px;height:150px}
                #inner{width:100px;height:100px}
                #child{%s}
                </style></head><body>
                <div id="outer"><div id="inner"><div id="child"></div></div>
                <div style="height:350px;width:500px"></div></div>
                </body></html>
                """.formatted(childStyle));
        document = new Document(path, false);
        document.refresh();
        document.tickFrame();
        inner = document.getElementById("inner");
        outer = document.getElementById("outer");
        child = document.getElementById("child");
    }

    @AfterEach
    void cleanup() {
        if (document != null) document.remove();
    }

    private boolean wheel(double delta, boolean shift) {
        MouseEvent event = new MouseEvent("wheel", new Position(10, 10), -1, false);
        event.scrollDelta = event.deltaY = delta;
        event.shiftKey = shift;
        event.cancelable = true;
        return MouseEvent.dispatchToTarget(event, document, child);
    }

    @Test
    void hitTestAfterSettlingAtTheBottomRoutesTheNextWheelToTheParent() {
        open("height:300px");
        Position point = new Position(20, 20);
        Position screen = document.documentToScreenPosition(point);
        assertSame(child, document.hitTest(point));
        MouseEvent first = new MouseEvent("wheel", screen, -1, false);
        first.scrollDelta = 200 * document.getViewportScaleY();
        assertTrue(MouseEvent.tiggerEvent(first, document));
        for (int i = 0; i < 300 && inner.getScrollTop() != 200; i++) document.prepareRender();
        assertEquals(200, inner.getScrollTop(), 0.01);
        assertSame(child, document.hitTest(point));
        MouseEvent next = new MouseEvent("wheel", screen, -1, false);
        next.scrollDelta = 50 * document.getViewportScaleY();
        assertTrue(MouseEvent.tiggerEvent(next, document));
        assertEquals(200, inner.getTargetScrollTop());
        assertEquals(50, outer.getTargetScrollTop(), 0.001);
    }

    @Test
    void shiftFallsBackOnlyWhenTheRouteHasNoHorizontalRange() {
        open("height:300px");
        outer.getStyle().setProperty("overflow-x", "hidden");
        assertTrue(wheel(250, true));
        assertEquals(200, inner.getTargetScrollTop());
        assertEquals(50, outer.getTargetScrollTop());
        assertEquals(0, outer.getTargetScrollLeft());
    }

    @Test
    void marginsThatExactlyFitDoNotTrapEitherAxis() {
        open("height:80px;margin-top:20px;width:75px;margin-left:25px");
        assertEquals(100, inner.scrollHeight);
        assertEquals(100, inner.scrollWidth);
        assertFalse(inner.hasVerticalScrollRange());
        assertFalse(inner.hasHorizontalScrollRange());
        assertTrue(wheel(50, false));
        assertTrue(wheel(50, true));
        assertEquals(50, outer.getTargetScrollTop());
        assertEquals(50, outer.getTargetScrollLeft());
    }

    @Test
    void onlyTheRemainderChainsAndReversalUsesThePendingTarget() {
        open("height:300px");
        List<String> changes = new ArrayList<>();
        inner.addEventListener("scroll", event -> changes.add("inner"));
        outer.addEventListener("scroll", event -> changes.add("outer"));
        assertTrue(wheel(190, false));
        assertEquals(List.of("inner"), changes);
        changes.clear();
        assertTrue(wheel(50, false));
        assertEquals(200, inner.getTargetScrollTop());
        assertEquals(40, outer.getTargetScrollTop());
        assertEquals(List.of("inner", "outer"), changes);
        changes.clear();
        assertTrue(wheel(50, false));
        assertEquals(90, outer.getTargetScrollTop());
        assertEquals(List.of("outer"), changes);
        assertTrue(wheel(-15, false));
        assertEquals(185, inner.getTargetScrollTop());
        assertEquals(90, outer.getTargetScrollTop());
        assertTrue(wheel(-200, false));
        assertEquals(0, inner.getTargetScrollTop());
        assertEquals(75, outer.getTargetScrollTop());
        assertTrue(wheel(-50, false));
        assertEquals(25, outer.getTargetScrollTop());
        for (int i = 0; i < 300; i++) document.stepScrollRender();
        assertEquals(0, inner.getScrollTop(), 0.01);
        assertEquals(25, outer.getScrollTop(), 0.01);
    }

    @Test
    void shiftWheelChainsHorizontallyWithoutLeakingToVerticalScroll() {
        open("width:140px;height:300px");
        assertTrue(wheel(55, true));
        assertEquals(40, inner.getTargetScrollLeft());
        assertEquals(15, outer.getTargetScrollLeft());
        assertTrue(wheel(500, true));
        assertEquals(300, outer.getTargetScrollLeft());
        assertFalse(wheel(30, true));
        assertEquals(0, inner.getTargetScrollTop());
        assertEquals(0, outer.getTargetScrollTop());
        assertTrue(wheel(-45, true));
        assertEquals(0, inner.getTargetScrollLeft());
        assertEquals(295, outer.getTargetScrollLeft());
    }

    @Test
    void exhaustedChainDoesNotBounceOrEatTheNextWheel() {
        open("height:300px");
        assertFalse(wheel(-50, false));
        assertEquals(0, inner.getTargetScrollTop());
        assertEquals(0, outer.getTargetScrollTop());
        assertTrue(wheel(600, false));
        assertEquals(200, inner.getTargetScrollTop());
        assertEquals(300, outer.getTargetScrollTop());
        assertFalse(wheel(50, false));
        assertTrue(wheel(-10, false));
        assertEquals(190, inner.getTargetScrollTop());
        assertEquals(300, outer.getTargetScrollTop());
    }

    @Test
    void canceledWheelDoesNotMoveAnyContainer() {
        open("height:300px");
        child.addEventListener("wheel", event -> event.preventDefault());
        wheel(250, false);
        assertEquals(0, inner.getTargetScrollTop());
        assertEquals(0, outer.getTargetScrollTop());
    }
}
