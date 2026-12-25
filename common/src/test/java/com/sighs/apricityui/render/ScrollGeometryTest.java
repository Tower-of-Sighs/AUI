package com.sighs.apricityui.render;

import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricityui.behavior.ScrollModel;
import com.sighs.apricityui.behavior.TextSelection;
import com.sighs.apricityui.behavior.richtext.RichTextNavigation;
import com.sighs.apricityui.dom.TextNode;
import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.ScrollLayout;
import com.sighs.apricityui.parser.HTML;
import com.sighs.apricityui.style.Interaction;
import com.sighs.apricityui.webapi.TestDocumentFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ScrollGeometryTest {
    private static final double EPSILON = 0.001;

    @Test
    void stableGuttersOnlyReserveInlineSpaceAndFollowStyleChanges() {
        var document = TestDocumentFactory.createDocument();
        var scroller = new Element(document, "div");
        document.body.appendChild(scroller);
        String css = "width:100px;height:60px;padding:4px 10px;border:2px solid red;overflow:auto;";
        scroller.setAttribute("style", css + "scrollbar-gutter:stable;");
        document.tickFrame();
        assertEquals(112, scroller.getClientWidth(), EPSILON);
        assertEquals(68, scroller.getClientHeight(), EPSILON);
        assertEquals(112, scroller.scrollWidth, EPSILON);
        assertEquals(68, scroller.scrollHeight, EPSILON);
        assertEquals(0, scroller.getHorizontalScrollbarGutter(), EPSILON);
        assertFalse(ScrollLayout.metrics(scroller).vertical());

        scroller.setAttribute("style", css + "scrollbar-gutter:stable both-edges;");
        document.tickFrame();
        var rect = Rect.of(scroller);
        var clip = RenderNode.overflowClipBox(rect, scroller);
        assertEquals(104, scroller.getClientWidth(), EPSILON);
        assertEquals(104, clip.width(), EPSILON);
        assertEquals(rect.getBodyRectPosition().x + 8, clip.x(), EPSILON);
        assertEquals(clip.x() + 10, rect.getContentPosition().x, EPSILON);
        assertNull(ScrollModel.scrollbarBounds(scroller, rect, true));

        scroller.setAttribute("style", css + "scrollbar-gutter:stable both-edges;scrollbar-width:none;");
        document.tickFrame();
        assertEquals(120, scroller.getClientWidth(), EPSILON);
        assertEquals(120, scroller.scrollWidth, EPSILON);
    }

    @Test
    void twoTracksHaveIndependentThicknessAndExcludeTheMirroredGutter() {
        String path = "test://scroll/independent-track-thickness";
        HTML.putTemple(path, """
                <html><head><style>
                #scroller{width:100px;height:60px;overflow:scroll;scrollbar-gutter:stable both-edges}
                #scroller::-webkit-scrollbar{width:12px;height:6px}
                </style></head><body><div id="scroller"></div></body></html>
                """);
        var document = new Document(path, false);
        try {
            document.refresh();
            document.tickFrame();
            var scroller = document.getElementById("scroller");
            var rect = Rect.of(scroller);
            var horizontal = ScrollModel.scrollbarBounds(scroller, rect, false);
            var vertical = ScrollModel.scrollbarBounds(scroller, rect, true);
            assertNotNull(horizontal);
            assertNotNull(vertical);
            assertEquals(68, horizontal.width(), EPSILON);
            assertEquals(8, horizontal.height(), EPSILON);
            assertEquals(16, vertical.width(), EPSILON);
            assertEquals(52, vertical.height(), EPSILON);
            assertEquals(rect.getBodyRectPosition().x + 16, horizontal.x(), EPSILON);
            assertEquals(horizontal.x() + horizontal.width(), vertical.x(), EPSILON);
            assertEquals(vertical.y() + vertical.height(), horizontal.y(), EPSILON);
        } finally {
            document.remove();
        }
    }

    @Test
    void mirroredGutterOnlyHasATrackOnTheLeadingSideInRtl() {
        var document = TestDocumentFactory.createDocument();
        var scroller = new Element(document, "div");
        document.body.appendChild(scroller);
        scroller.setAttribute("style", "direction:rtl;width:100px;height:60px;overflow-y:scroll;"
                + "scrollbar-gutter:stable both-edges;");
        document.tickFrame();
        var rect = Rect.of(scroller);
        var bar = ScrollModel.scrollbarBounds(scroller, rect, true);
        assertNotNull(bar);
        assertEquals(rect.getBodyRectPosition().x, bar.x(), EPSILON);
        assertEquals(bar.x() + bar.width(), rect.layout().clientBox().x(), EPSILON);
    }

    @Test
    void mirroredGutterRemainsEmptyWhenTracksSwitchSides() {
        var document = TestDocumentFactory.createDocument();
        var scroller = new Element(document, "div");
        var child = new Element(document, "div");
        child.setAttribute("style", "height:200px");
        scroller.appendChild(child);
        document.body.appendChild(scroller);
        for (String direction : new String[]{"ltr", "rtl", "ltr"}) {
            scroller.setAttribute("style", "width:100px;height:60px;overflow:scroll;border:2px solid red;"
                    + "scrollbar-gutter:stable both-edges;direction:" + direction);
            document.tickFrame();
            document.hitTest(Position.ZERO);
            var rect = CommittedGeometry.committedRect(scroller);
            assertNotNull(rect);
            var padding = rect.layout().paddingBox();
            var client = rect.layout().clientBox();
            var bar = ScrollModel.scrollbarBounds(scroller, rect, true);
            var rail = ScrollModel.scrollbarBounds(scroller, rect, false);
            assertNotNull(bar);
            assertNotNull(rail);
            assertEquals(8, client.x() - padding.x(), EPSILON);
            assertEquals(8, padding.right() - client.right(), EPSILON);
            assertEquals(84, client.width(), EPSILON);
            assertEquals(52, client.height(), EPSILON);
            assertEquals(client.x(), rail.x(), EPSILON);
            assertEquals(client.right(), rail.x() + rail.width(), EPSILON);
            boolean rtl = "rtl".equals(direction);
            assertEquals(rtl ? padding.x() : client.right(), bar.x(), EPSILON);
            double emptyX = rtl ? client.right() + 4 : client.x() - 4;
            try (var probe = MeasurementScope.probeMeasurements()) {
                for (double y : new double[]{client.y() + 4, rail.y() + 4}) {
                    var empty = new Position(emptyX, y);
                    assertFalse(scroller.handleScrollbarMouseDown(new MouseEvent("mousedown", empty, 0, false)));
                    assertFalse(scroller.isScrollbarInteractionActive());
                }
                var thumb = new Position(bar.x() + 4, bar.y() + 4);
                assertTrue(scroller.handleScrollbarMouseDown(new MouseEvent("mousedown", thumb, 0, false)));
                assertTrue(scroller.handleScrollbarMouseUp(new MouseEvent("mouseup", thumb, 0, false)));
                assertEquals(0, probe.count());
            }
        }
    }

    @Test
    void shorthandPairsVisibleWithAutoAndClipWithHidden() {
        var document = TestDocumentFactory.createDocument();
        var scroller = new Element(document, "div");
        document.body.appendChild(scroller);
        scroller.setAttribute("style", "overflow:visible auto");
        assertEquals(Interaction.Overflow.AUTO, scroller.getComputedStyle().overflowX());
        scroller.setAttribute("style", "overflow:scroll clip");
        assertEquals(Interaction.Overflow.SCROLL, scroller.getComputedStyle().overflowX());
        assertEquals(Interaction.Overflow.HIDDEN, scroller.getComputedStyle().overflowY());
        scroller.setAttribute("style", "overflow:visible clip;scrollbar-gutter:stable both-edges;");
        document.tickFrame();
        assertEquals(Interaction.Overflow.VISIBLE, scroller.getComputedStyle().overflowX());
        assertEquals(Interaction.Overflow.CLIP, scroller.getComputedStyle().overflowY());
        assertEquals(0, scroller.getVerticalScrollbarGutter(), EPSILON);
    }

    @Test
    void textHitTestingAndCaretFollowScrolledLines() {
        var document = TestDocumentFactory.createDocument();
        var scroller = new Element(document, "div");
        scroller.setAttribute("style", "width:120px;height:20px;line-height:20px;white-space:pre;overflow:auto;");
        scroller.appendChild(new TextNode(document, "aa\nbb\ncc"));
        document.body.appendChild(scroller);
        document.tickFrame();
        assertTrue(scroller.hasVerticalScrollRange());
        var lines = RichTextNavigation.linesOf(scroller);
        assertEquals(3, lines.size());
        scroller.scrollTop = 20;
        var shifted = RichTextNavigation.linesOf(scroller);
        assertEquals(lines.get(0).y0(), shifted.get(1).y0(), EPSILON);
        var hit = TextSelection.resolveUnitOffset(scroller, Rect.of(scroller).getContentPosition().x,
                shifted.get(1).y0() + 10);
        assertNotNull(hit);
        assertEquals(3, hit.offset());
    }
}
