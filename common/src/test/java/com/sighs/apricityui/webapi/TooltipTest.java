package com.sighs.apricityui.webapi;

import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricityui.element.Body;
import com.sighs.apricityui.element.Html;
import com.sighs.apricityui.element.Translation;
import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricityui.style.Text;
import com.sighs.apricityui.task.FrameTaskScheduler;
import com.sighs.apricityui.ui.Tooltip;
import com.sighs.apricityui.viewport.ApricityViewport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TooltipTest {
    @Test
    void bindingFollowsPointerAndHidesWhenPointerLeaves() throws Exception {
        Size.setViewportOverride(320, 200);
        Document document = TestDocumentFactory.createDocument();
        setViewport(document, 320, 200);
        Element target = Element.init(document.createElement("BUTTON"));
        document.body.append(target);
        Tooltip.Binding binding = Tooltip.bind(target, "Helpful text");
        try {
            move(document, target, 40, 50);
            FrameTaskScheduler.tick();

            Element tooltip = document.querySelector(".aui-tooltip");
            assertNotNull(tooltip);
            assertEquals("tooltip", tooltip.getAttribute("role"));
            assertEquals("Helpful text", tooltip.getTextContent());
            assertTrue(tooltip.getAttribute("style").contains("pointer-events:none"));

            move(document, target, 90, 70);
            String style = tooltip.getAttribute("style");
            assertTrue(style.contains("left:104.00px"), style);
            assertTrue(style.contains("top:88.00px"), style);

            MouseEvent.dispatchToTarget(mouse("mousemove", 10, 10), document, document.body);
            assertNull(document.querySelector(".aui-tooltip"));
        } finally {
            binding.close();
            Tooltip.hide();
            document.remove();
            Size.clearViewportOverride();
        }
    }

    @Test
    void customSizeAtAllFourCornersUsesTheSameMeasuredBox() throws Exception {
        Size.setViewportOverride(320, 200);
        Document document = TestDocumentFactory.createDocument();
        setViewport(document, 320, 200);
        Tooltip.Options fixedSize = new Tooltip.Options("aui-tooltip", "width:100px;height:40px;", 14, 18, 100);
        try {
            Tooltip first = Tooltip.show(document, new Position(310, 190), "First", fixedSize);
            FrameTaskScheduler.tick();
            Element rendered = document.querySelector(".aui-tooltip");
            assertNotNull(rendered);
            for (int x : new int[]{10, 310}) {
                for (int y : new int[]{10, 190}) {
                    try (var probe = MeasurementScope.probeMeasurements()) {
                        first.move(new Position(x, y));
                        assertEquals(0, probe.count());
                    }
                    document.commitPendingStyleRecalcForRender();
                    var rect = rendered.getBoundingClientRect();
                    assertEquals(100, rect.width, .01);
                    assertEquals(40, rect.height, .01);
                    assertEquals(x == 10 ? 24 : 196, rect.left, .01);
                    assertEquals(y == 10 ? 28 : 132, rect.top, .01);
                }
            }

            Tooltip second = Tooltip.show(document, new Position(20, 20), "Second", fixedSize);
            assertFalse(first.isVisible());
            assertTrue(second.isVisible());
            assertEquals(1, document.querySelectorAll(".aui-tooltip").size());
            assertEquals("Second", document.querySelector(".aui-tooltip").getTextContent());
        } finally {
            Tooltip.hide();
            document.remove();
            Size.clearViewportOverride();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"Inspect", "查看元素"})
    void usesRenderedTranslationAndFontMetricsInsteadOfTheKey(String translated) throws Exception {
        // Stub the translated text at the DOM boundary without loading the Minecraft language runtime.
        Document document = new Document("test://tooltip", false) {
            @Override
            public Element createElement(String tagName) {
                if (!"TRANSLATION".equals(tagName)) return super.createElement(tagName);
                return new Translation(this) {
                    @Override public String getTranslatedText() { return translated; }
                };
            }
        };
        document.documentElement = new Html(document);
        document.body = new Body(document);
        document.documentElement.appendChild(document.body);
        setViewport(document, 480, 200);
        String key = "tooltip.apricityui.devtools.inspect";
        try {
            double previousWidth = 0;
            for (int size : new int[]{11, 22}) {
                var options = new Tooltip.Options("aui-tooltip", "font-size:" + size + "px;line-height:26px;", 14, 18, 320);
                Tooltip active = Tooltip.showTranslation(document, new Position(470, 190), key, options);
                document.commitPendingStyleRecalcForRender();
                Element tooltip = document.querySelector(".aui-tooltip");
                Element translation = tooltip.children.get(0);
                assertEquals(key, translation.getTextContent());
                var rect = tooltip.getBoundingClientRect();
                assertEquals(Text.measureLine(Text.of(translation), translated) + 25, rect.width, .01);
                assertTrue(rect.width > previousWidth);
                assertEquals(46, rect.height, .01);
                assertEquals(456, rect.right, .01);
                assertEquals(172, rect.bottom, .01);
                previousWidth = rect.width;

                active.move(new Position(240, 90));
                document.commitPendingStyleRecalcForRender();
                var centered = tooltip.getBoundingClientRect();
                assertEquals(254, centered.left, .01);
                assertEquals(108, centered.top, .01);
                assertEquals(rect.width, centered.width, .01);
                assertEquals(rect.height, centered.height, .01);
            }
            setViewport(document, 76, 240);
            Tooltip.moveActive(new Position(70, 230));
            document.commitPendingStyleRecalcForRender();
            Element tooltip = document.querySelector(".aui-tooltip");
            var narrow = tooltip.getBoundingClientRect();
            int lines = TextFlowGeometry.of(tooltip).lines().size();
            assertTrue(lines > 1);
            assertTrue(narrow.width <= 64);
            assertEquals(26 * lines + 20, narrow.height, .01);
            assertEquals(212, narrow.bottom, .01);
        } finally {
            Tooltip.hide();
            document.remove();
        }
    }

    @Test
    void resizeWrapsAtTheNewWidthAndPlacesTheActualLinesAboveAStationaryPointer() throws Exception {
        Document document = TestDocumentFactory.createDocument();
        setViewport(document, 480, 360);
        Position pointer = new Position(106, 350);
        try {
            Tooltip tooltip = Tooltip.show(document, pointer, "First entry, second entry, third entry");
            Element rendered = document.querySelector(".aui-tooltip");
            document.commitPendingStyleRecalcForRender();
            var original = rendered.getBoundingClientRect();
            assertEquals(35, original.height, .01);
            setViewport(document, 116, 360);
            tooltip.move(pointer);
            document.commitPendingStyleRecalcForRender();
            var narrow = rendered.getBoundingClientRect();
            int lines = TextFlowGeometry.of(rendered).lines().size();
            assertTrue(lines > 1);
            assertEquals(15 * lines + 20, narrow.height, .01);
            assertEquals(6, narrow.left, .01);
            assertEquals(110, narrow.right, .01);
            assertEquals(332, narrow.bottom, .01);

            setViewport(document, 480, 360);
            tooltip.move(pointer);
            document.commitPendingStyleRecalcForRender();
            var restored = rendered.getBoundingClientRect();
            assertEquals(original.width, restored.width, .01);
            assertEquals(original.height, restored.height, .01);
            assertEquals(original.top, restored.top, .01);
        } finally {
            Tooltip.hide();
            document.remove();
        }
    }

    @Test
    void screenFrameUpdatesUseTheActiveDocumentsViewportTransform() throws Exception {
        Size.setViewportOverride(1000, 500);
        Document document = TestDocumentFactory.createDocument();
        setViewport(document, 1000, 500);
        document.setViewportTransform(0.25, 0.5, 5, 10);
        try {
            Tooltip.show(document, new Position(10, 10), "Scaled tooltip");
            Tooltip.moveActiveFromScreen(new Position(55, 60));

            Element tooltip = document.querySelector(".aui-tooltip");
            assertNotNull(tooltip);
            String style = tooltip.getAttribute("style");
            assertTrue(style.contains("left:214.00px"), style);
            assertTrue(style.contains("top:118.00px"), style);
        } finally {
            Tooltip.hide();
            document.remove();
            Size.clearViewportOverride();
        }
    }

    @Test
    void translationTooltipMountsATranslationDomNode() throws Exception {
        Size.setViewportOverride(320, 200);
        Document document = TestDocumentFactory.createDocument();
        setViewport(document, 320, 200);
        Element target = Element.init(document.createElement("BUTTON"));
        document.body.append(target);
        Tooltip.Binding binding = Tooltip.bindTranslation(target, "tooltip.apricityui.devtools.inspect");
        try {
            move(document, target, 40, 50);
            Element tooltip = document.querySelector(".aui-tooltip");
            assertNotNull(tooltip);
            assertEquals("TRANSLATION", tooltip.children.get(0).tagName);
            assertEquals("tooltip.apricityui.devtools.inspect", tooltip.children.get(0).getTextContent());
        } finally {
            binding.close();
            Tooltip.hide();
            document.remove();
            Size.clearViewportOverride();
        }
    }

    private static void move(Document document, Element target, double x, double y) {
        MouseEvent.dispatchToTarget(mouse("mousemove", x, y), document, target);
    }

    private static MouseEvent mouse(String type, double x, double y) {
        return new MouseEvent(type, new Position(x, y), -1, false);
    }

    private static void setViewport(Document document, int width, int height) throws Exception {
        Field viewport = Document.class.getDeclaredField("viewport");
        viewport.setAccessible(true);
        viewport.set(document, new ApricityViewport(width, height, 1.0f, 1.0d));
    }
}
