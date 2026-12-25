package com.sighs.apricityui.dev;

import com.sighs.apricitylayout.api.geometry.LayoutResult;
import com.sighs.apricitylayout.api.geometry.Rect;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.render.Base;
import com.sighs.apricityui.render.WorldPaintDepth;
import com.sighs.apricityui.world.WorldWindow;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Projects one layout snapshot into GUI coordinates, or into the inspector overlay. */
public final class DebugBoxModel {
    private final LayoutResult layout;
    private final Matrix4f transform;
    private final Document document;
    private final Document overlay;
    private final WorldWindow window;

    public DebugBoxModel(Element element, Document overlay) {
        layout = element.getLayoutResult();
        document = element.document;
        this.overlay = overlay;
        window = document.inWorld ? WorldWindow.findByDocument(document) : null;
        transform = layout.isVisible() && Base.hasVisualTransform(element) ? transformOf(element) : null;
    }

    private Matrix4f transformOf(Element element) {
        if (window == null) return Base.prepareWorldTransform(element);
        // The in-world renderer flattens CSS translateZ before projecting onto the window.
        WorldPaintDepth.pushFlatTransforms(true);
        try {
            return Base.prepareWorldTransform(element);
        } finally {
            WorldPaintDepth.popFlatTransforms();
        }
    }

    public LayoutResult layout() {
        return layout;
    }

    public Rect marginBox() {
        var origin = layout.renderOrigin();
        var size = layout.boxMetrics().outerSize();
        return new Rect(origin.x, origin.y, size.width(), size.height());
    }

    /** Transform each corner before taking bounds, including for rotated or perspective views. */
    public Quad project(Rect box) {
        if (!layout.isVisible()) return null;
        Position[] corners = new Position[4];
        double left = Double.POSITIVE_INFINITY, top = Double.POSITIVE_INFINITY;
        double right = Double.NEGATIVE_INFINITY, bottom = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 4; i++) {
            Position point = projectPoint(i == 0 || i == 3 ? box.x() : box.right(), i < 2 ? box.y() : box.bottom());
            if (point == null) return null;
            corners[i] = point;
            left = Math.min(left, point.x);
            right = Math.max(right, point.x);
            top = Math.min(top, point.y);
            bottom = Math.max(bottom, point.y);
        }
        return new Quad(new Rect(left, top, right - left, bottom - top), corners);
    }

    private Position projectPoint(double x, double y) {
        if (transform != null) {
            Vector4f point = transform.transform(new Vector4f((float) x, (float) y, 0, 1));
            if (point.w <= 0) return null;
            x = point.x / point.w;
            y = point.y / point.w;
        }
        if (!Double.isFinite(x) || !Double.isFinite(y)) return null;
        Position local = new Position(x, y);
        Position screen = document.inWorld
                ? (window == null ? null : window.projectDocumentPosition(local))
                : document.documentToScreenPosition(local);
        return screen == null || overlay == null ? screen : overlay.screenToDocumentPosition(screen);
    }

    public record Quad(Rect bounds, Position[] corners) {
        public boolean axisAligned() {
            for (int i = 0; i < 4; i++) {
                Position a = corners[i], b = corners[(i + 1) % 4];
                if (Math.abs(a.x - b.x) > .0001 && Math.abs(a.y - b.y) > .0001) return false;
            }
            return true;
        }
    }
}
