package com.sighs.apricityui.webapi;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.parser.HTML;
import com.sighs.apricityui.ui.ColorPicker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ColorPickerPlacementTest {
    private static final String PATH = "test://color-picker-placement";
    private Document document;

    private void open(int width, int height) {
        Size.setViewportOverride(width, height);
        HTML.putTemple(PATH, """
                <html><head><meta name="aui-viewport" content="mode=fixed,width=%d,height=%d">
                <style>
                .color-picker { width:224px; border:2px solid black; }
                .cp-header,.cp-sv-panel,.cp-slider-row,.cp-current-preview,.cp-actions { display:none; }
                .cp-format-tabs { height:18px; }
                .cp-input-group { height:32px; overflow:hidden; }
                </style></head><body style="margin:0">
                <div id="left" style="position:fixed;left:40px;top:140px;width:14px;height:14px;transform:translate(10px,20px)"></div>
                <div id="right" style="position:fixed;right:36px;bottom:6px;width:14px;height:14px"></div>
                </body></html>
                """.formatted(width, height));
        document = Document.create(PATH);
        document.tickFrame();
    }

    @AfterEach
    void close() {
        ColorPicker.closeActive();
        Document.remove(PATH);
        Size.clearViewportOverride();
    }

    private Element picker(Element anchor) {
        ColorPicker.pickIn(document, anchor, "#123456");
        document.tickFrame();
        Element panel = document.querySelector(".color-picker");
        assertTrue(panel.isTopLayer());
        return panel;
    }

    @Test
    void prefersTheRightOfTheTransformedSwatch() {
        open(640, 360);
        var panel = picker(document.getElementById("left")).getBoundingClientRect();
        assertEquals(74, panel.x, .01);
        assertEquals(120, panel.y, .01);
    }

    @Test
    void flipsToTheLeftAndShiftsAboveTheBottomEdgeUsingTheMeasuredSize() {
        open(640, 360);
        var panel = picker(document.getElementById("right")).getBoundingClientRect();
        assertEquals(224, panel.width, .01);
        assertEquals(86, panel.height, .01);
        assertEquals(580, panel.right, .01);
        assertEquals(352, panel.bottom, .01);
    }

    @Test
    void unanchoredPickerRemainsCenteredWhenChangingTheNumberOfInputs() {
        open(640, 360);
        Element panel = picker(null);
        var hex = panel.getBoundingClientRect();
        assertEquals(208, hex.x, .01);
        assertEquals(137, hex.y, .01);

        panel.querySelector("[data-format=rgb]").click();
        document.tickFrame();
        var rgb = panel.getBoundingClientRect();
        assertEquals(150, rgb.height, .01);
        assertEquals(105, rgb.y, .01);
    }

    @Test
    void tinyViewportLimitsBothAxesAndKeepsTheContentScrollable() {
        open(180, 80);
        Element picker = picker(document.getElementById("right"));
        var panel = picker.getBoundingClientRect();
        assertEquals(8, panel.x, .01);
        assertEquals(8, panel.y, .01);
        assertEquals(172, panel.right, .01);
        assertEquals(72, panel.bottom, .01);
        assertTrue(picker.scrollHeight > picker.getClientHeight());
    }
}
