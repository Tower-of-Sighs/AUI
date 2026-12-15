package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.scroll.ScrollMetrics;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.style.Style;
import com.sighs.apricityui.render.Rect;
import com.sighs.apricityui.util.Cache;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Element geometry and the versions that validate layout and committed geometry caches.
 */
public final class LayoutState {
    private final Element element;
    boolean rootFontMemoValid;
    String rootFontMemoDeclaration;
    double rootFontMemoWidth;
    double rootFontMemoHeight;
    Double rootFontMemoValue;
    AuiLayoutBridge.Input input;
    // These views preserve AUI object identity. The tree owns the cached geometry
    // and verifies its version, including assignments made during layout.
    public final Cache<Size> size = new Cache<>() {
        @Override public Size get() {
            return input != null && input.bridge.tree.cachedSize(input.id) != null ? value : null;
        }
        @Override public void set(Size next) {
            var id = AuiLayoutBridge.node(element);
            input.bridge.tree.assignSize(id, next == null ? null : next.core());
            value = next;
        }
        @Override public void expandClear() {
            if (input != null) input.bridge.tree.assignSize(input.id, null);
            clearCommittedLayout();
        }
    };
    public final Cache<Position> position = new Cache<>() {
        @Override public Position get() {
            return input != null && input.bridge.tree.cachedPosition(input.id) != null ? value : null;
        }
        @Override public void set(Position next) {
            var id = AuiLayoutBridge.node(element);
            input.bridge.tree.assignPosition(id, next == null ? null : new com.sighs.apricitylayout.api.geometry.Position(next.x, next.y));
            value = next;
        }
        @Override public void expandClear() {
            if (input != null) input.bridge.tree.assignPosition(input.id, null);
            clearCommittedLayout();
            element.children.forEach(e -> e.getLayout().position.clear());
        }
    };
    public void childrenChanged() {
        if (input != null) input.bridge.tree.childrenChanged(input.id);
    }
    long nodeVersion() { return mix(layoutVersion, styleVersion); }
    ScrollMetrics scrollMetrics = ScrollMetrics.EMPTY;
    private TextFlowGeometry textFlow;
    private long textFlowLayoutDependency;
    private long textFlowTextDependency;

    TextFlowGeometry textFlow() {
        // Standalone elements and explicit content drawing can precede the document's first commit.
        return textFlow != null && getCommittedRectIfValid() != null ? textFlow : prepareTextFlow();
    }

    boolean hasTextFlow() {
        return textFlow != null && textFlowLayoutDependency == layoutDependency()
                && textFlowTextDependency == textDependency();
    }

    TextFlowGeometry prepareTextFlow() {
        if (!hasTextFlow()) {
            textFlow = TextFlowGeometry.measure(element);
            textFlowLayoutDependency = layoutDependency();
            textFlowTextDependency = textDependency();
        }
        return textFlow;
    }

    private Rect committedRect = null;
    private Matrix4f committedWorldTransform = null;
    private long styleVersion = 1L;
    private long textVersion = 1L;
    private long layoutVersion = 1L;
    private long scrollVersion = 1L;
    private long transformVersion = 1L;
    private long committedRectDependency = Long.MIN_VALUE;
    private long committedTransformDependency = Long.MIN_VALUE;
    // 提交时刻的 scroll-free 依赖（不含任何 scrollVersion）。滚动平移快速路径用它判定
    // “committed 几何只有滚动分量过期”——成立则整体平移即可，否则退回完整重建。
    private long committedRectScrollFreeDependency = Long.MIN_VALUE;
    private long committedTransformScrollFreeDependency = Long.MIN_VALUE;
    public Cache<Box> box = new Cache<>() {
        @Override
        public void expandClear() {
            clearCommittedLayout();
        }
    };
    public LayoutState(Element element) {
        this.element = element;
    }

    private static long mix(long value, long version) {
        return (value * 0x9E3779B185EBCA87L) ^ version;
    }

    /**
     * Clears assigned child positions when a parent's used size changes during measurement.
     */
    static void invalidateChildrenPositions(Element element) {
        if (element == null) return;
        List<Element> children = element.children;
        for (int i = 0; i < children.size(); i++) {
            Element child = children.get(i);
            if (child == null) continue;
            LayoutState childState = child.getLayout();
            childState.position.clear();
            childState.clearCommittedLayout();
        }
    }

    public Rect getCommittedRect() {
        return committedRect;
    }

    public Rect getCommittedRectIfValid() {
        return hasCommittedRect(rectDependency(element.document)) ? committedRect : null;
    }

    public Matrix4f getCommittedWorldTransform() {
        return committedWorldTransform;
    }

    public Matrix4f getCommittedWorldTransformIfValid() {
        return hasCommittedWorldTransform(transformDependency(element.document)) ? committedWorldTransform : null;
    }

    public boolean hasCommittedRect(long dependency) {
        return committedRect != null && committedRectDependency == dependency;
    }

    public boolean hasCommittedWorldTransform(long dependency) {
        return committedWorldTransform != null && committedTransformDependency == dependency;
    }

    public void commitRect(Rect rect, long dependency) {
        committedRect = rect;
        committedRectDependency = dependency;
        committedRectScrollFreeDependency = rectDependencyExcludingScroll(element.document);
    }

    public void commitWorldTransform(Matrix4f worldTransform, long dependency) {
        committedWorldTransform = worldTransform;
        committedTransformDependency = dependency;
        committedTransformScrollFreeDependency = transformDependencyExcludingScroll(element.document);
    }

    /**
     * committed rect 是否只差滚动分量没有同步：scroll-free 依赖未变，
     * 说明自提交以来只有 route 上的 scrollVersion 变了，整体平移即可恢复有效。
     */
    public boolean hasScrollStableCommittedRect() {
        return committedRect != null
                && committedRectScrollFreeDependency == rectDependencyExcludingScroll(element.document);
    }

    public boolean hasScrollStableCommittedWorldTransform() {
        return committedWorldTransform != null
                && committedTransformScrollFreeDependency == transformDependencyExcludingScroll(element.document);
    }

    public void invalidateLayoutVersion() {
        layoutVersion++;
        invalidatePendingSlice();
    }

    // Between slices a layout or text change invalidates AL's provisional scroll ranges.
    // During the pass, changes from scrollbar reservations are handled by AL itself.
    private void invalidatePendingSlice() {
        if (element.document == null) return;
        var slice = element.document.getLayout().getInitialCommitSlice();
        if (slice != null && !slice.advancing) slice.invalidated = true;
    }

    public void invalidateLayoutAncestors() {
        for (Element current = element; current != null; current = current.parentElement) {
            LayoutState state = current.getLayout();
            state.invalidateLayoutVersion();
            state.size.value = null;
            state.box.value = null;
            state.position.value = null;
            state.clearCommittedLayout();
            // Out-of-flow boxes cannot change their ancestors' intrinsic size.
            // Do not resolve styles while a DOM subtree is still being constructed.
            Style style = current.getRenderer().computedStyle.get();
            if (style != null && ("absolute".equals(style.position) || "fixed".equals(style.position))) break;
        }
    }

    /**
     * Version of all geometry inputs that can affect this element's used size.
     * Layout caches use this stamp instead of requiring every mutation path to
     * know which cache table must be cleared.
     */
    public long layoutDependency() {
        return usedSizeDependency();
    }

    /**
     * Version of text styling inherited by this element's layout objects.
     * Text runs are stored inside normal/flex layout results, so their cache
     * dependency must be separate from geometry and hit-test dependencies.
     */
    public long textDependency() {
        long value = 17L;
        for (Element routeElement : element.getRouteArray()) {
            value = mix(value, routeElement.getLayout().textVersion);
        }
        return value;
    }

    private long usedSizeDependency() {
        long value = 17L;
        if (element.document != null) value = mix(value, element.document.getViewportVersion());
        Element[] route = element.getRouteArray();
        for (int i = 0; i < route.length; i++) {
            LayoutState state = route[i].getLayout();
            value = mix(value, state.layoutVersion);
            if (i == 0) continue;
            Size ancestorSize = state.size.value;
            if (ancestorSize != null) {
                value = mix(value, Double.doubleToLongBits(ancestorSize.width()));
                value = mix(value, Double.doubleToLongBits(ancestorSize.height()));
            }
        }
        return value;
    }

    /**
     * Clears one node; callers traversing a subtree must not recursively clear it again.
     */
    public void clearLocalLayoutCaches() {
        invalidateLayoutVersion();
        element.getRenderer().text.value = null;
        size.value = null;
        box.value = null;
        position.value = null;
        clearCommittedLayout();
    }

    public void invalidateLayoutSubtree() {
        invalidatePendingSlice();
        ArrayDeque<Element> stack = new ArrayDeque<>();
        stack.push(element);
        while (!stack.isEmpty()) {
            Element current = stack.pop();
            LayoutState state = current.getLayout();
            state.layoutVersion++;
            state.size.value = null;
            state.box.value = null;
            state.position.value = null;
            current.getRenderer().text.value = null;
            current.getRenderer().transform.value = null;
            state.clearCommittedLayout();
            for (Element child : current.getExistingLayoutChildren()) {
                stack.push(child);
            }
        }
    }

    public void invalidateStyleVersion() {
        styleVersion++;
    }

    public long paintVersion() {
        return styleVersion;
    }

    public void invalidateTextVersion() {
        textVersion++;
        invalidatePendingSlice();
    }

    public void invalidateScrollVersion() {
        scrollVersion++;
    }

    public void invalidateTransformVersion() {
        transformVersion++;
    }

    public long rectDependency(Document document) {
        return dependency(document, false, true);
    }

    public long transformDependency(Document document) {
        return dependency(document, true, true);
    }

    /**
     * 与 {@link #rectDependency} 相同，但不混入 route 上任何 scrollVersion。
     */
    public long rectDependencyExcludingScroll(Document document) {
        return dependency(document, false, false);
    }

    /**
     * 与 {@link #transformDependency} 相同，但不混入 route 上任何 scrollVersion。
     */
    public long transformDependencyExcludingScroll(Document document) {
        return dependency(document, true, false);
    }

    private long dependency(Document document, boolean includeTransform, boolean includeScroll) {
        long value = 17L;
        if (document != null) {
            value = mix(value, document.getViewportVersion());
        }
        Element[] route = element.getRouteArray();
        for (int i = 0; i < route.length; i++) {
            LayoutState state = route[i].getLayout();
            value = mix(value, state.layoutVersion);
            if (includeScroll) {
                value = mix(value, state.scrollVersion);
            }
            if (includeTransform) {
                value = mix(value, state.transformVersion);
            }
            // 祖先的**已用尺寸**同样是本元素几何的输入：网格轨道、百分比、文本换行都
            // 取决于它。它变了却不一定会有人 bump layoutVersion（例如祖先在同一次布局里
            // 被重新分配了宽度），只混计数器就会让已提交的 rect 被误判为"仍然有效"，
            // 于是元素停在旧轨道上——页面表现为个别卡片错位且不自愈。
            // 这里与 usedSizeDependency()（布局缓存用的戳）保持一致的输入集合。
            if (i > 0) {
                Size ancestorSize = state.size.value;
                if (ancestorSize != null) {
                    value = mix(value, Double.doubleToLongBits(ancestorSize.width()));
                    value = mix(value, Double.doubleToLongBits(ancestorSize.height()));
                }
            }
        }
        return value;
    }

    public void clearCommittedLayout() {
        committedRect = null;
        committedWorldTransform = null;
        committedRectDependency = Long.MIN_VALUE;
        committedTransformDependency = Long.MIN_VALUE;
        committedRectScrollFreeDependency = Long.MIN_VALUE;
        committedTransformScrollFreeDependency = Long.MIN_VALUE;
    }

    public void clearCommittedWorldTransform() {
        committedWorldTransform = null;
        committedTransformDependency = Long.MIN_VALUE;
        committedTransformScrollFreeDependency = Long.MIN_VALUE;
    }

    /**
     * Clears visual box parsing without invalidating the unchanged hit-test geometry.
     */
    public void clearVisualBoxCache() {
        box.value = null;
    }

    public void clearCommittedLayoutSubtree() {
        clearCommittedLayout();
        for (Element child : element.children) {
            child.getLayout().clearCommittedLayoutSubtree();
        }
    }

    public void clearCommittedWorldTransformSubtree() {
        clearCommittedWorldTransform();
        for (Element child : element.children) {
            child.getLayout().clearCommittedWorldTransformSubtree();
        }
    }


}
