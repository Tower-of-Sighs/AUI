package com.sighs.apricityui.layout;

import com.sighs.apricityui.dom.TextNode;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.style.Text;
import com.sighs.apricityui.webapi.TestDocumentFactory;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TextTransformRunTest {
    private Element element(String style, String text) {
        Document document = TestDocumentFactory.createDocument();
        Element element = document.createElement("div");
        element.setAttribute("style", "width:500px;" + style);
        element.appendChild(new TextNode(document, text));
        document.body.appendChild(element);
        return element;
    }

    @Test
    void normalFlowTransformsRenderedRunsWithoutChangingDom() {
        Element element = element("text-transform:uppercase;", "Token .button");
        var run = TextFlowGeometry.of(element).lines().get(0).fragments().get(0);
        assertEquals("TOKEN .BUTTON", run.text().content);
        assertEquals("TOKEN .BUTTON", run.content());
        assertEquals("Token .button", element.getTextContent());
    }

    @Test
    void normalFlowPreservesShadowsOnNativeAndCustomFontRuns() {
        for (String fontStyle : new String[]{"", "font-family: sans-serif;"}) {
            Element element = element(fontStyle + "text-shadow:4px 2px 3px red, 8px 4px blue;", "Hello");
            var run = TextFlowGeometry.of(element).lines().get(0).fragments().get(0);
            assertEquals("Hello", run.text().content);
            assertEquals(2, run.text().shadows.size());
            assertEquals(3d, run.text().shadows.get(0).blurRadius());
            assertEquals(0xFFFF0000, run.text().shadows.get(0).color().getValue());
            assertEquals(0xFF0000FF, run.text().shadows.get(1).color().getValue());
        }
    }

    @Test
    void flexAnonymousItemTransformsBeforeMeasurement() {
        Element element = element("display:flex;text-transform:uppercase;", "button primary");
        var run = TextFlowGeometry.of(element).lines().get(0).fragments().get(0);
        assertEquals("BUTTON PRIMARY", run.text().content);
        assertEquals("BUTTON PRIMARY", run.content());
        assertEquals("button primary", element.getTextContent());
    }

    @Test
    void inheritedTransformUsesTextOwnersLanguage() {
        Element element = element("text-transform:uppercase;", "");
        element.setAttribute("lang", "tr");
        Element child = element.document.createElement("span");
        child.setTextContent("istanbul");
        element.appendChild(child);
        var runs = TextFlowGeometry.of(element).lines().get(0).fragments();
        assertEquals("İSTANBUL", runs.get(0).text().content);
    }

    @Test
    void selectableLeafPaintPreservesTransformOnCachedCopies() {
        Element element = element("text-transform:uppercase;", "Token");
        var layout = TextFlowGeometry.of(element);
        assertEquals("TOKEN", layout.lines().get(0).fragments().get(0).content());
        Assertions.assertSame(layout, TextFlowGeometry.of(element));
        assertEquals("Token", element.getTextContent());
    }

    @Test
    void changingTransformInvalidatesTextAndRunCaches() {
        Element element = element("text-transform:none;", "Token");
        element.document.commitRenderState();
        assertEquals("Token", Text.of(element).content);
        element.setAttribute("style", "width:500px;text-transform:uppercase;");
        element.document.commitRenderState();
        assertEquals("TOKEN", Text.of(element).content);
        assertEquals("TOKEN", TextFlowGeometry.of(element).lines().get(0).fragments().get(0).text().content);
    }

    @Test
    void lowercaseAndCapitalizeApplyToAnonymousItems() {
        Element lower = element("display:flex;text-transform:lowercase;", "BUTTON");
        assertEquals("button", TextFlowGeometry.of(lower).lines().get(0).fragments().get(0).text().content);
        Element capital = element("text-transform:capitalize;", "hello world");
        assertEquals("Hello World", TextFlowGeometry.of(capital).lines().get(0).fragments().get(0).text().content);
    }
}
