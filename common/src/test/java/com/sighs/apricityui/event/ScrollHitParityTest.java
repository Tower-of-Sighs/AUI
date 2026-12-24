package com.sighs.apricityui.event;

import com.sighs.apricityui.behavior.TextSelection;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.LayoutCommit;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricityui.parser.HTML;
import com.sighs.apricityui.render.RenderBatchStats;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScrollHitParityTest {
    private static final String PATH = "test://nested-scroll-hits";

    @AfterEach
    void close() {
        Document.remove(PATH);
        Size.clearViewportOverride();
    }

    @Test
    void nestedScrollAndReturnKeepInlineHitsAndCaretStopsInSyncWithFullCommit() {
        Size.setViewportOverride(400, 400);
        HTML.putTemple(PATH, """
                <html><body style="margin:0">
                <div id="outer" style="overflow:hidden;width:180px;height:60px">
                  <div id="inner" style="overflow:hidden;width:300px;height:210px">
                    <div id="p" style="width:500px;height:400px;padding:20px 0 0 48px;font-size:12px;\
                line-height:20px;white-space:pre;user-select:text"><span id="s" style="display:inline;\
                background-color:red">abcdef\nj\nxyz</span></div>
                  </div>
                </div></body></html>
                """);
        Document document = Document.create(PATH);
        document.tickFrame();
        document.hitTest(Position.ZERO);
        Element outer = document.getElementById("outer");
        Element inner = document.getElementById("inner");
        Element paragraph = document.getElementById("p");
        Element span = document.getElementById("s");
        var flow = TextFlowGeometry.of(paragraph);
        assertEquals(3, flow.lines().size());
        var rect = paragraph.getLayout().getCommittedRectIfValid();
        Position first = startOf(rect.getContentPosition(), flow.lines().get(0));
        Position last = startOf(rect.getContentPosition(), flow.lines().get(2));
        assertSame(span, document.hitTest(first));
        assertNotSame(span, document.hitTest(last), "outer clip hides the third row");

        outer.scrollTo(32.5, 52.5);
        inner.scrollTo(57.5, 47.5);
        assertTrue(document.prepareRender());
        assertSame(rect, paragraph.getLayout().getCommittedRectIfValid());
        assertSame(flow, TextFlowGeometry.of(paragraph));
        Position visible = new Position(last.x - outer.scrollLeft - inner.scrollLeft,
                last.y - outer.scrollTop - inner.scrollTop);
        assertSame(span, document.hitTest(visible));
        assertEquals("abcdef\nj\n".length(), TextSelection.resolveUnitOffset(span, visible.x, visible.y).offset());
        assertSame(paragraph, document.hitTest(first), "old point is now beyond the short second row");
        var points = List.of(first, last, visible);
        assertFullCommitHits(document, points);

        outer.scrollTo(0, 0);
        inner.scrollTo(0, 0);
        for (int i = 0; i < 256 && (outer.scrollTop > 0 || inner.scrollTop > 0
                || outer.scrollLeft > 0 || inner.scrollLeft > 0); i++) {
            assertTrue(document.prepareRender());
        }
        assertEquals(0, outer.scrollTop + inner.scrollTop + outer.scrollLeft + inner.scrollLeft);
        assertSame(flow, TextFlowGeometry.of(paragraph));
        assertSame(span, document.hitTest(first));
        assertNotSame(span, document.hitTest(last));
        assertSame(paragraph, document.hitTest(visible));
        assertFullCommitHits(document, points);
    }

    private static Position startOf(Position origin, TextFlowGeometry.Line line) {
        var fragment = line.fragments().get(0);
        return new Position(origin.x + fragment.x() + .1, origin.y + fragment.y() + fragment.height() / 2);
    }

    private static void assertFullCommitHits(Document document, List<Position> points) {
        var hits = points.stream().map(document::hitTest).toList();
        document.documentElement.getLayout().clearCommittedLayoutSubtree();
        LayoutCommit.commitNow(document, RenderBatchStats.FullCommitReason.EXPLICIT);
        for (int i = 0; i < points.size(); i++) {
            assertSame(hits.get(i), document.hitTest(points.get(i)), points.get(i).toString());
        }
    }
}
