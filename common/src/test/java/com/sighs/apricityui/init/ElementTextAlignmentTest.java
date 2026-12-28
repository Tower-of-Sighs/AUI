package com.sighs.apricityui.init;

import com.sighs.apricityui.element.Body;
import com.sighs.apricityui.element.Head;
import com.sighs.apricityui.element.Html;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricityui.parser.CSS;
import com.sighs.apricityui.test.TestRuntime;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ElementTextAlignmentTest {
    @Test
    void outOfFlowPseudoElementDoesNotDisableDirectTextAlignment() throws Exception {
        TestRuntime.assumeClassUsable("com.mojang.blaze3d.vertex.PoseStack", "render element pseudo geometry");
        Document document = createDocument();
        Map<String, Map<String, CSS.Declaration>> cache = new LinkedHashMap<>();
        CSS.readCSS(".label::after { content: '+'; position: absolute; left: 50%; }",
                cache, "test://text-align-pseudo.css");
        document.CSSCache.putAll(cache);
        document.rebuildSelectorIndex();

        Element label = new Element(document, "div");
        label.setAttribute("class", "label");
        label.setAttribute("style", "text-align: center; width: 180px;");
        label.setTextContent("Viewport");
        document.body.appendChild(label);

        var lines = TextFlowGeometry.of(label).lines();
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).x() > 0, "out-of-flow generated content must not prevent centering");
    }

    @Test
    void normalFlowTextAlignmentUsesTheContainingLineWidth() {
        Document document = createDocument();
        for (String align : new String[]{"center", "right"}) {
            Element label = new Element(document, "div");
            label.setAttribute("style", "width:100px;text-align:" + align);
            label.setTextContent("Hi");
            document.body.appendChild(label);
            var line = TextFlowGeometry.of(label).lines().get(0);
            assertEquals((100 - line.width()) / (align.equals("center") ? 2 : 1), line.x(), 0.001);
            assertEquals(line.x(), line.fragments().get(0).x());
        }
    }

    private static Document createDocument() {
        Document document = new Document("test://text-align", false);
        document.documentElement = new Html(document);
        document.head = new Head(document);
        document.body = new Body(document);
        document.documentElement.appendChild(document.head);
        document.documentElement.appendChild(document.body);
        return document;
    }

}
