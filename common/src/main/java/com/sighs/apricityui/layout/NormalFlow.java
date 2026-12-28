package com.sighs.apricityui.layout;

import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.render.Drawer;

/** Line ownership is fixed by AL. The painter can change between frames without reflow. */
public final class NormalFlow {
    public static boolean isFragmentedInline(Element element) {
        if (element == null) return false;
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.isFragmentedInline(input.id);
    }

    public static Element formattingContext(Element element) {
        while (isFragmentedInline(element)) element = element.parentElement;
        return element;
    }

    public static boolean isInlineTextPaintedByAncestor(Element element) {
        return isFragmentedInline(element) && !Drawer.paintsOwnInlineContent(element);
    }

    /** Only the nearest decorated wrapper (or the formatting root) draws a run. */
    public static boolean paintsFragment(Element painter, Element owner) {
        for (Element current = owner; current != painter; current = current.parentElement) {
            if (current == null || Drawer.paintsOwnInlineContent(current)) return false;
        }
        return true;
    }
}
