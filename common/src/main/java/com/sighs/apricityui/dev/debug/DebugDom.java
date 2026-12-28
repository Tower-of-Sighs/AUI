package com.sighs.apricityui.dev.debug;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.sighs.apricitylayout.api.geometry.Rect;
import com.sighs.apricityui.dev.DebugBoxModel;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.init.Node;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.TreeMap;

final class DebugDom {
    static final int DEFAULT_MAX_DEPTH = 32;
    static final int DEFAULT_MAX_NODES = 5000;
    static final int MAX_DEPTH = 128;
    static final int MAX_NODES = 20000;

    static JsonObject query(Document document, String selector) {
        Element element;
        try {
            element = document.querySelector(selector);
        } catch (RuntimeException invalidSelector) {
            throw invalidSelector(selector);
        }
        JsonObject result = new JsonObject();
        if (element == null) result.add("nodeId", JsonNull.INSTANCE);
        else result.addProperty("nodeId", element.uuid.toString());
        return result;
    }

    static JsonObject queryAll(Document document, String selector) {
        JsonArray ids = new JsonArray();
        try {
            for (Element element : document.querySelectorAll(selector)) {
                ids.add(element.uuid.toString());
            }
        } catch (RuntimeException invalidSelector) {
            throw invalidSelector(selector);
        }
        JsonObject result = new JsonObject();
        result.add("nodeIds", ids);
        return result;
    }

    static JsonObject snapshot(Document document, int maxDepth, int maxNodes) {
        Node root = document.documentElement != null ? document.documentElement : document.body;
        JsonObject result = new JsonObject();
        if (root == null) {
            result.add("root", JsonNull.INSTANCE);
            result.addProperty("nodeCount", 0);
            return result;
        }
        Counter counter = new Counter(maxNodes);
        result.add("root", snapshotNode(root, 0, maxDepth, counter));
        result.addProperty("nodeCount", counter.count);
        return result;
    }

    static JsonObject attributes(Element element) {
        JsonObject attributes = new JsonObject();
        for (Map.Entry<String, String> entry : new TreeMap<>(element.getAttributes()).entrySet()) {
            attributes.addProperty(entry.getKey(), entry.getValue());
        }
        JsonObject result = new JsonObject();
        result.add("attributes", attributes);
        return result;
    }

    static JsonObject text(Node node) {
        JsonObject result = new JsonObject();
        result.addProperty("text", node.getTextContent());
        return result;
    }

    static JsonObject computedStyle(Element element) {
        JsonObject result = new JsonObject();
        result.addProperty("cssText", element.getComputedStyle().toCss());
        return result;
    }

    static JsonObject boxModel(Element element) {
        var model = new DebugBoxModel(element, null);
        var layout = model.layout();
        JsonObject result = new JsonObject();
        result.add("margin", screenRect(model, model.marginBox()));
        result.add("border", screenRect(model, layout.borderBox()));
        result.add("padding", screenRect(model, layout.paddingBox()));
        result.add("client", screenRect(model, layout.clientBox()));
        result.add("content", screenRect(model, layout.contentBox()));
        return result;
    }

    static Element requireElement(Document document, String nodeId) {
        Node node = requireNode(document, nodeId);
        if (!(node instanceof Element element)) {
            throw new DebugProtocolException(DebugProtocolException.NODE_DETACHED, "Node is detached");
        }
        return element;
    }

    static Node requireNode(Document document, String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            throw new DebugProtocolException(DebugProtocolException.INVALID_PARAMS, "nodeId is required");
        }
        Node node = findNode(document, nodeId);
        if (node == null || node.document != document || !node.isConnected()) {
            throw new DebugProtocolException(DebugProtocolException.NODE_DETACHED, "Node is detached");
        }
        return node;
    }

    private static Node findNode(Document document, String nodeId) {
        Node root = document.documentElement != null ? document.documentElement : document.body;
        if (root == null) return null;
        Deque<Node> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            Node node = pending.pop();
            if (node.uuid.toString().equals(nodeId)) return node;
            for (int index = node.childNodes.size() - 1; index >= 0; index--) {
                Node child = node.childNodes.get(index);
                if (child != null) pending.push(child);
            }
        }
        return null;
    }

    private static DebugProtocolException invalidSelector(String selector) {
        return new DebugProtocolException(DebugProtocolException.INVALID_PARAMS,
                "Invalid selector: " + selector);
    }

    private static JsonObject snapshotNode(Node node, int depth, int maxDepth, Counter counter) {
        counter.increment();
        JsonObject result = new JsonObject();
        result.addProperty("nodeId", node.uuid.toString());
        result.addProperty("nodeType", node.getNodeType());
        result.addProperty("nodeName", node.getNodeName());
        if (node instanceof Element element) {
            JsonObject attributes = new JsonObject();
            for (Map.Entry<String, String> entry : new TreeMap<>(element.getAttributes()).entrySet()) {
                attributes.addProperty(entry.getKey(), entry.getValue());
            }
            result.add("attributes", attributes);
        } else {
            result.addProperty("text", node.getTextContent());
        }

        JsonArray children = new JsonArray();
        if (depth < maxDepth) {
            for (Node child : node.childNodes) {
                if (child != null) children.add(snapshotNode(child, depth + 1, maxDepth, counter));
            }
        }
        result.add("children", children);
        return result;
    }

    private static JsonObject screenRect(DebugBoxModel model, Rect box) {
        var projected = model.project(box);
        Rect bounds = projected == null ? new Rect(0, 0, 0, 0) : projected.bounds();
        JsonObject rect = new JsonObject();
        rect.addProperty("x", bounds.x());
        rect.addProperty("y", bounds.y());
        rect.addProperty("width", bounds.width());
        rect.addProperty("height", bounds.height());
        rect.addProperty("left", bounds.x());
        rect.addProperty("top", bounds.y());
        rect.addProperty("right", bounds.right());
        rect.addProperty("bottom", bounds.bottom());
        return rect;
    }

    private static final class Counter {
        private final int limit;
        private int count;

        private Counter(int limit) {
            this.limit = limit;
        }

        private void increment() {
            count++;
            if (count > limit) {
                throw new DebugProtocolException(DebugProtocolException.LIMIT_EXCEEDED,
                        "DOM snapshot exceeds maxNodes=" + limit);
            }
        }
    }
}
