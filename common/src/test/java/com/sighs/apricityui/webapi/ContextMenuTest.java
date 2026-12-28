package com.sighs.apricityui.webapi;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.AuiLayoutBridge;
import com.sighs.apricityui.parser.HTML;
import com.sighs.apricityui.task.FrameTaskScheduler;
import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.ui.ContextMenu;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContextMenuTest {
    @Test
    void buildsReferenceMenuAndClosesAfterAction() {
        Size.setViewportOverride(320, 200);
        Document document = TestDocumentFactory.createDocument();
        AtomicBoolean called = new AtomicBoolean();
        ContextMenu menu = ContextMenu.show(document, new Position(310, 190), List.of(
                ContextMenu.Item.header("TEST"),
                ContextMenu.Item.action("OPEN", ContextMenu.Icons.OPEN, "ENTER", () -> called.set(true)),
                ContextMenu.Item.separator(),
                ContextMenu.Item.action("DELETE", ContextMenu.Icons.DELETE, "DEL", () -> {}).dangerous()
        ));
        try {
            FrameTaskScheduler.tick();

            Element root = document.querySelector(".aui-context-menu-backdrop");
            Element rendered = document.querySelector(".ctx-menu");
            assertNotNull(root);
            assertNotNull(rendered);
            assertTrue(root.isTopLayer());
            assertEquals(1, document.querySelectorAll(".ctx-header").size());
            assertEquals(2, document.querySelectorAll(".ctx-item").size());
            assertEquals(1, document.querySelectorAll(".ctx-sep").size());
            var box = AuiLayoutBridge.resolve(rendered).borderBox();
            assertEquals(316, box.right(), .01);
            assertEquals(196, box.bottom(), .01);

            document.querySelector(".ctx-item").click();
            assertTrue(called.get());
            assertFalse(menu.isOpen());
        } finally {
            ContextMenu.closeActive();
            document.remove();
            Size.clearViewportOverride();
        }
    }

    @Test
    void measuredMenuShiftsInsideEachCornerWithoutFlippingOrFollowingTheOpeningScale() {
        Size.setViewportOverride(480, 320);
        Document document = TestDocumentFactory.createDocument();
        try {
            for (int x : new int[]{0, 18, 480}) {
                for (int y : new int[]{0, 12, 320}) {
                    var options = new ContextMenu.Options("ctx-menu", "width:240px;height:76px;", null);
                    ContextMenu.show(document, new Position(x, y), List.of(ContextMenu.Item.header("File")), options);
                    Element rendered = document.querySelector(".ctx-menu");
                    for (int frame = 0; frame < 2; frame++) {
                        if (frame == 1) FrameTaskScheduler.tick();
                        document.commitPendingStyleRecalcForRender();
                        var box = AuiLayoutBridge.resolve(rendered).borderBox();
                        assertEquals(x == 480 ? 236 : Math.max(4, x), box.x(), .01);
                        assertEquals(y == 320 ? 240 : Math.max(4, y), box.y(), .01);
                        assertEquals(240, box.width(), .01);
                        assertEquals(76, box.height(), .01);
                    }
                }
            }
        } finally {
            ContextMenu.closeActive();
            document.remove();
            Size.clearViewportOverride();
        }
    }

    @Test
    void narrowViewportAllowsScrollingInsideTheMenuAndDismissalOutside() {
        String path = "test://short-context-menu";
        HTML.putTemple(path, """
                <html><head><meta name="aui-viewport" content="mode=fixed,width=156,height=88"></head>
                <body style="margin:0"></body></html>
                """);
        Document document = Document.create(path);
        try {
            document.tickFrame();
            ContextMenu menu = ContextMenu.show(document, new Position(150, 84), List.of(
                    ContextMenu.Item.header("Actions"), ContextMenu.Item.action("Open", () -> {}),
                    ContextMenu.Item.action("Save", () -> {}), ContextMenu.Item.action("Close", () -> {})));
            FrameTaskScheduler.tick();
            document.tickFrame();
            Element panel = document.querySelector(".ctx-menu");
            var box = AuiLayoutBridge.resolve(panel).borderBox();
            assertEquals(4, box.x(), .01);
            assertEquals(4, box.y(), .01);
            assertEquals(148, box.width(), .01);
            assertEquals(80, box.height(), .01);
            assertTrue(panel.hasVerticalScrollRange());
            MouseEvent wheel = new MouseEvent("wheel", new Position(20, 44), -1, false);
            wheel.scrollDelta = 24;
            MouseEvent.dispatchToTarget(wheel, document, panel.querySelector(".ctx-item"));
            assertTrue(menu.isOpen());
            assertTrue(panel.getTargetScrollTop() > 0);
            MouseEvent.dispatchToTarget(new MouseEvent("wheel", Position.ZERO, -1, false),
                    document, document.querySelector(".aui-context-menu-backdrop"));
            assertFalse(menu.isOpen());
        } finally {
            ContextMenu.closeActive();
            Document.remove(path);
        }
    }

    @Test
    void childHitChangesKeepHoverAndActivateTheMenuRow() {
        Size.setViewportOverride(320, 200);
        Document document = TestDocumentFactory.createDocument();
        AtomicBoolean called = new AtomicBoolean();
        ContextMenu menu = ContextMenu.show(document, new Position(20, 20), List.of(
                ContextMenu.Item.action("OPEN", ContextMenu.Icons.OPEN, "ENTER", () -> called.set(true))
        ));
        try {
            FrameTaskScheduler.tick();

            Element row = document.querySelector(".ctx-item");
            Element icon = document.querySelector(".ctx-icon");
            Element label = document.querySelector(".ctx-label");
            Element fill = document.querySelector(".ctx-item-fill");
            assertNotNull(row);
            assertNotNull(icon);
            assertNotNull(label);
            assertNotNull(fill);

            MouseEvent.dispatchToTarget(new MouseEvent("mousemove", new Position(24, 24), -1, false), document, icon);
            MouseEvent.dispatchToTarget(new MouseEvent("mousemove", new Position(36, 24), -1, false), document, label);
            assertTrue(row.isHover);
            assertTrue(row.getAttribute("style").contains("color:#ffffff"));
            assertTrue(fill.getAttribute("style").contains("width:100%"));

            MouseEvent.dispatchToTarget(new MouseEvent("mousedown", new Position(24, 24), 0, false), document, icon);
            MouseEvent.dispatchToTarget(new MouseEvent("mouseup", new Position(36, 24), 0, false), document, label);

            assertTrue(called.get());
            assertFalse(menu.isOpen());
        } finally {
            ContextMenu.closeActive();
            document.remove();
            Size.clearViewportOverride();
        }
    }

    @Test
    void longHeaderStaysOnOneLineAndUsesEllipsis() {
        Size.setViewportOverride(640, 360);
        Document document = TestDocumentFactory.createDocument();
        String longName = "THIS_IS_A_VERY_LONG_RESOURCE_FILE_NAME_THAT_MUST_NOT_WRAP.html";
        ContextMenu menu = ContextMenu.show(document, new Position(20, 20), List.of(
                ContextMenu.Item.header(longName),
                ContextMenu.Item.action("OPEN", ContextMenu.Icons.OPEN, () -> {})
        ));
        try {
            FrameTaskScheduler.tick();

            Element rendered = document.querySelector(".ctx-menu");
            Element header = document.querySelector(".ctx-header");
            Element action = document.querySelector(".ctx-item");
            assertNotNull(rendered);
            assertNotNull(header);
            assertNotNull(action);

            String headerStyle = header.getAttribute("style");
            assertTrue(headerStyle.contains("white-space:nowrap"), headerStyle);
            assertTrue(headerStyle.contains("overflow:hidden"), headerStyle);
            assertTrue(headerStyle.contains("text-overflow:ellipsis"), headerStyle);
            assertTrue(headerStyle.contains("max-width:100%"), headerStyle);
            assertTrue(header.getBoundingClientRect().height < 30,
                    "long menu header must remain a single line");
            assertTrue(action.getBoundingClientRect().y >= header.getBoundingClientRect().bottom,
                    "menu item must remain below the single-line header");
            assertTrue(rendered.getBoundingClientRect().width <= 360.01,
                    "long header must not widen the menu without bound");
        } finally {
            menu.close();
            document.remove();
            Size.clearViewportOverride();
        }
    }
}
