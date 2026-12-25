package com.sighs.apricityui.dev.devtools;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.parser.HTML;
import com.sighs.apricityui.render.CommittedGeometry;
import com.sighs.apricityui.render.RenderNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DevToolsBoxModelTest {
    private final DevToolsController controller = new DevToolsController();
    private Document target;
    private Document tool;
    private Element card;

    private void open(String body) throws IOException {
        Size.setViewportOverride(1600, 900);
        HTML.putTemple(DevToolsController.PATH, Files.readString(Path.of(
                "../../common/src/main/resources/assets/apricityui/apricity/devtools/devtools.html")));
        String path = "test://devtools-box-model";
        HTML.putTemple(path, "<html><body style='margin:0'>" + body + "</body></html>");
        target = Document.create(path);
        target.tickFrame();
        card = target.getElementById("card");
        assertTrue(controller.selectElement(card));
        tool = controller.getToolDocument();
        tool.setViewportTransform(1, 1, 0, 0);
        target.setViewportTransform(1, 1, 0, 0);
    }

    @AfterEach
    void close() {
        if (controller.isOpen()) controller.toggle();
        if (target != null) target.remove();
        Size.clearViewportOverride();
    }

    @Test
    void layoutSizesStayUnscaledAndGuttersRemainOutsideThePaddingHighlight() throws IOException {
        open("""
                <div style="position:fixed;left:80px;top:60px;width:300px;height:180px;
                            transform-origin:0 0;transform:scale(2)">
                  <div id="card" style="position:absolute;left:10px;top:20px;margin:6px;
                      width:100px;height:60px;padding:4px 10px;border:2px solid black;
                      overflow:auto;scrollbar-gutter:stable both-edges;scrollbar-width:6px"></div>
                </div>
                """);
        target.setViewportTransform(1.25, 1.5, 20, 30);
        tool.setViewportTransform(2, 1.5, 10, 6);
        var layout = card.getLayoutResult();
        assertSame(CommittedGeometry.committedRect(card).layout(), layout);
        assertEquals(120, layout.paddingBox().width(), .001);
        assertEquals(104, layout.clientBox().width(), .001);
        assertEquals(84, layout.contentBox().width(), .001);
        tool.querySelector(".inspector-tab[data-tab='boxmodel']").click();
        assertEquals("84 × 60", tool.querySelector(".bx-content").getTextContent());
        tool.querySelector(".inspector-tab[data-tab='styles']").click();
        assertTrue(tool.querySelectorAll("span.style-value").stream()
                .anyMatch(value -> "124px".equals(value.getTextContent())));

        controller.hoverFromView(card);
        assertTrue(tool.getElementById("inspectHighlightLabel").getTextContent().endsWith("124 x 72"));
        // Parent doubles the child offsets and lengths. The target and overlay have different viewports.
        double x = ((80 + 2 * (10 + 6)) * 1.25 + 20 - 10) / 2;
        double y = ((60 + 2 * (20 + 6)) * 1.5 + 30 - 6) / 1.5;
        assertRegion("MarginTop", x - 6 * 1.25, y - 12, 136 * 1.25, 12);
        assertRegion("BorderTop", x, y, 124 * 1.25, 4);
        assertRegion("PaddingTop", x + 10 * 1.25, y + 4, 104 * 1.25, 8);
        assertRegion("PaddingRight", x + 104 * 1.25, y + 12, 10 * 1.25, 120);
        assertRegion("Content", x + 20 * 1.25, y + 12, 84 * 1.25, 120);
        assertSame(layout, card.getLayoutResult());
    }

    @Test
    void rotatedHighlightClipsToFourCornersAndDropsStaleGeometryAfterEdits() throws IOException {
        String style = "position:fixed;left:80px;top:60px;width:40px;height:20px;transform-origin:0 0;";
        open("<div id='card' style='" + style + "'></div>");
        var content = tool.getElementById("inspectContent");
        hoverAndCheckClip(content, false);
        assertRegion("Content", 80, 60, 40, 20);

        card.setAttribute("style", style + "transform:rotate(45deg)");
        hoverAndCheckClip(content, true);
        assertRegion("Content", 80 - Math.sqrt(200), 60, Math.sqrt(1800), Math.sqrt(1800));
        assertEquals("polygon(14.14px 0.00px,42.43px 28.28px,28.28px 42.43px,0.00px 14.14px)",
                content.getComputedStyle().clipPath);

        card.setAttribute("style", style);
        hoverAndCheckClip(content, false);
        assertRegion("Content", 80, 60, 40, 20);
        assertEquals("none", content.getComputedStyle().clipPath);
        card.setAttribute("style", "position:fixed;left:80px;top:60px;width:70px;height:20px;margin-left:-3px");
        controller.hoverFromView(card);
        assertRegion("Content", 77, 60, 70, 20);
        assertEquals(0, tool.getElementById("inspectMarginLeft").getBoundingClientRect().width, .001);
        card.setAttribute("style", "display:none");
        controller.hoverFromView(card);
        assertFalse(tool.getElementById("inspectHighlight").getClassNames().contains("show"));
        assertEquals(0, content.getBoundingClientRect().width, .001);
    }

    private void hoverAndCheckClip(Element content, boolean clipped) {
        controller.hoverFromView(card);
        tool.tickFrame();
        assertEquals(clipped ? 1 : 0, tool.getPaintList().stream().filter(node ->
                node instanceof RenderNode.ClipPathPushNode clip && clip.target() == content).count());
        assertEquals(clipped ? 1 : 0, tool.getPaintList().stream().filter(node ->
                node instanceof RenderNode.ClipPathPopNode clip && clip.target() == content).count());
    }

    private void assertRegion(String id, double x, double y, double width, double height) {
        var rect = tool.getElementById("inspect" + id).getBoundingClientRect();
        assertEquals(x, rect.x, .01, id + " x");
        assertEquals(y, rect.y, .01, id + " y");
        assertEquals(width, rect.width, .01, id + " width");
        assertEquals(height, rect.height, .01, id + " height");
    }
}
