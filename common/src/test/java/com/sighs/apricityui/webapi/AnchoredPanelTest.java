package com.sighs.apricityui.webapi;

import com.sighs.apricityui.element.Option;
import com.sighs.apricityui.element.Select;
import com.sighs.apricityui.element.ThemeSwitcher;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.parser.HTML;
import com.sighs.apricityui.task.FrameTaskScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AnchoredPanelTest {
    private static final String PATH = "test://anchored-panel";
    private Document document;

    @AfterEach
    void tearDown() {
        Document.remove(PATH);
        Size.clearViewportOverride();
    }

    @Test
    void selectKeepsNinetySixPixelsBelowThenFlipsForOnePixelLess() {
        viewport(320, 300);
        // At the right edge the popup's 80px minimum width exceeds the 40px control.
        assertBox(openSelect(278, 176, 4), 236, 200, 80, 96);
        assertBox(openSelect(278, 177, 4), 236, 59, 80, 118);
        // A short list fits below even without the full 96px.
        assertBox(openSelect(278, 177, 2), 236, 201, 80, 62);
    }

    @Test
    void selectReducesItsMinimumSizeToStayWithinTheViewport() {
        viewport(68, 32);
        assertBox(openSelect(0, 4, 4), 4, 4, 60, 24);
    }

    @Test
    void themePanelKeepsTenPixelGapAndPrefersAboveAtThreshold() {
        viewport(320, 480);
        assertBox(openTheme(276, 178), 12, 8, 300, 160);
        assertBox(openTheme(276, 177), 12, 231, 300, 241);
    }

    @Test
    void themePanelKeepsTheGapWhenBothSidesAreShort() {
        viewport(140, 88);
        assertBox(openTheme(0, 22), 8, 8, 124, 4);
    }

    @Test
    void openThemePanelTracksViewportShrinkAndRestore() {
        viewport(320, 480);
        ThemeSwitcher button = themeButton(0, 60);
        button.click();
        document.tickFrame();
        Element panel = document.querySelector(".aui-theme-switcher-panel");
        assertNotNull(panel);
        assertBox(panel.getBoundingClientRect(), 8, 114, 300, 358);

        viewport(140, 300);
        assertSame(panel, document.querySelector(".aui-theme-switcher-panel"));
        assertBox(panel.getBoundingClientRect(), 8, 114, 124, 178);
        viewport(320, 480);
        assertBox(panel.getBoundingClientRect(), 8, 114, 300, 358);
        button.click();
    }

    private Element.DOMRect openSelect(int x, int y, int count) {
        Select select = new Select(document);
        select.setAttribute("style", fixedPosition(x, y) + "width:40px;height:24px;");
        for (int i = 0; i < count; i++) {
            Option option = new Option(document);
            option.setTextContent("Item " + i);
            select.appendChild(option);
        }
        document.body.appendChild(select);
        try {
            select.openPopup();
            FrameTaskScheduler.tick();
            Element panel = document.querySelector(".aui-select-popup");
            assertNotNull(panel);
            assertTrue(panel.isTopLayer());
            return panel.getBoundingClientRect();
        } finally {
            select.closePopup();
            select.remove();
        }
    }

    private ThemeSwitcher themeButton(int x, int y) {
        ThemeSwitcher button = new ThemeSwitcher(document);
        // Keep this layout fixture independent of the game's translation runtime.
        button.setAttribute("aria-label", "Themes");
        button.setAttribute("title", "Choose a theme");
        button.setAttribute("style", fixedPosition(x, y) + "width:44px;height:44px;");
        document.body.appendChild(button);
        return button;
    }

    private Element.DOMRect openTheme(int x, int y) {
        ThemeSwitcher button = themeButton(x, y);
        button.click();
        Element panel = document.querySelector(".aui-theme-switcher-panel");
        assertNotNull(panel);
        assertTrue(panel.isTopLayer());
        Element.DOMRect box = panel.getBoundingClientRect();
        button.click();
        assertNull(document.querySelector(".aui-theme-switcher-panel"));
        button.remove();
        return box;
    }

    private static String fixedPosition(int x, int y) {
        return "position:fixed;box-sizing:border-box;left:" + x + "px;top:" + y + "px;";
    }

    private void viewport(int width, int height) {
        Size.setViewportOverride(width, height);
        if (document == null) {
            HTML.putTemple(PATH, """
                    <html><head><meta name="aui-viewport" content="mode=gui"></head>
                    <body style="margin:0"></body></html>
                    """);
            document = Document.create(PATH);
        } else {
            document.applyViewport(true);
        }
        document.tickFrame();
    }

    private static void assertBox(Element.DOMRect box, double left, double top, double width, double height) {
        assertEquals(left, box.left, 0.01, "left");
        assertEquals(top, box.top, 0.01, "top");
        assertEquals(width, box.width, 0.01, "width");
        assertEquals(height, box.height, 0.01, "height");
    }
}
