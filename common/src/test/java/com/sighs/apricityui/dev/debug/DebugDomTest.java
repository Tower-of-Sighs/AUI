package com.sighs.apricityui.dev.debug;

import com.google.gson.JsonObject;
import com.sighs.apricityui.element.Body;
import com.sighs.apricityui.element.Div;
import com.sighs.apricityui.element.Head;
import com.sighs.apricityui.element.Html;
import com.sighs.apricityui.element.AbstractText;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.layout.Size;
import com.sighs.apricityui.parser.HTML;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DebugDomTest {
    @Test
    void boxModelProjectsEachBoxThroughRotationAndScreenScale() {
        Size.setViewportOverride(640, 480);
        String path = "test://debug-box-model";
        HTML.putTemple(path, """
                <html><body style="margin:0">
                <div id="card" style="position:fixed;left:80px;top:60px;margin:6px;
                    width:100px;height:60px;padding:4px 10px;border:2px solid black;
                    overflow:scroll;scrollbar-gutter:stable both-edges;scrollbar-width:6px;
                    transform-origin:0 0;transform:rotate(90deg)"></div>
                </body></html>
                """);
        Document document = Document.create(path);
        try {
            document.tickFrame();
            document.setViewportTransform(2, 1.5, 10, 5);
            DebugProtocolSession session = new DebugProtocolSession();
            JsonObject request = new JsonObject();
            request.addProperty("jsonrpc", "2.0");
            request.addProperty("method", "Target.attach");
            JsonObject params = new JsonObject();
            request.add("params", params);
            params.addProperty("targetId", document.getUuid().toString());
            params.add("sessionId", session.handle(request).getAsJsonObject().get("sessionId"));
            params.addProperty("nodeId", document.getElementById("card").uuid.toString());
            request.addProperty("method", "DOM.getBoxModel");
            JsonObject result = session.handle(request).getAsJsonObject();

            // Rotation around (86, 66) maps the bottom scrollbar gutter to the left edge.
            assertScreenRect(result, "margin", 26, 95, 168, 204);
            assertScreenRect(result, "border", 38, 104, 144, 186);
            assertScreenRect(result, "padding", 42, 107, 136, 180);
            assertScreenRect(result, "client", 58, 119, 120, 156);
            assertScreenRect(result, "content", 66, 134, 104, 126);
        } finally {
            document.remove();
            Size.clearViewportOverride();
        }
    }

    private static void assertScreenRect(JsonObject boxes, String name, double x, double y, double w, double h) {
        JsonObject box = boxes.getAsJsonObject(name);
        assertEquals(x, box.get("x").getAsDouble(), .001, name + " x");
        assertEquals(y, box.get("y").getAsDouble(), .001, name + " y");
        assertEquals(w, box.get("width").getAsDouble(), .001, name + " width");
        assertEquals(h, box.get("height").getAsDouble(), .001, name + " height");
        assertEquals(x + w, box.get("right").getAsDouble(), .001, name + " right");
        assertEquals(y + h, box.get("bottom").getAsDouble(), .001, name + " bottom");
    }

    @Test
    void queriesLiveNodesAndRejectsDetachedIds() {
        Document document = document();
        Div card = new Div(document);
        card.setAttribute("class", "card");
        card.setAttribute("data-kind", "file");
        card.setTextContent("example");
        document.body.appendChild(card);

        assertEquals(card.uuid.toString(), DebugDom.query(document, ".card").get("nodeId").getAsString());
        assertEquals(1, DebugDom.queryAll(document, "[data-kind=file]").getAsJsonArray("nodeIds").size());
        assertEquals("example", DebugDom.text(card).get("text").getAsString());
        assertEquals("file", DebugDom.attributes(card).getAsJsonObject("attributes").get("data-kind").getAsString());

        String nodeId = card.uuid.toString();
        document.body.removeChild(card);
        DebugProtocolException error = assertThrows(DebugProtocolException.class,
                () -> DebugDom.requireElement(document, nodeId));
        assertEquals(DebugProtocolException.NODE_DETACHED, error.code());
    }

    @Test
    void snapshotEnforcesNodeLimit() {
        Document document = document();
        document.body.appendChild(new Div(document));

        JsonObject snapshot = DebugDom.snapshot(document, 32, 10);
        assertEquals("HTML", snapshot.getAsJsonObject("root").get("nodeName").getAsString());
        assertEquals(4, snapshot.get("nodeCount").getAsInt());

        DebugProtocolException error = assertThrows(DebugProtocolException.class,
                () -> DebugDom.snapshot(document, 32, 2));
        assertEquals(DebugProtocolException.LIMIT_EXCEEDED, error.code());
    }

    @Test
    void fillUsesEditableTextControlSemantics() {
        Document document = document();
        StubText input = new StubText(document);
        input.setValue("before");
        document.body.appendChild(input);

        assertEquals("after", DebugInput.fill(input, "after").get("value").getAsString());
        assertEquals("after", input.getValue());
        assertTrue(input.selectedAll);

        Div div = new Div(document);
        document.body.appendChild(div);
        DebugProtocolException error = assertThrows(DebugProtocolException.class,
                () -> DebugInput.fill(div, "invalid"));
        assertEquals(DebugProtocolException.NOT_ACTIONABLE, error.code());
    }

    @Test
    void missingQueryReturnsJsonNull() {
        assertTrue(DebugDom.query(document(), ".missing").get("nodeId").isJsonNull());
    }

    private static Document document() {
        Document document = new Document("test://debug", false);
        document.documentElement = new Html(document);
        document.head = new Head(document);
        document.body = new Body(document);
        document.documentElement.appendChild(document.head);
        document.documentElement.appendChild(document.body);
        return document;
    }

    private static final class StubText extends AbstractText {
        private boolean selectedAll;

        private StubText(Document document) {
            super(document, "input");
        }

        @Override
        public void selectAll() {
            selectedAll = true;
        }

        @Override
        public void replaceSelection(String value) {
            setValue(value);
        }
    }
}
