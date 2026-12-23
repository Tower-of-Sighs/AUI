package com.sighs.apricityui.layout;

import com.sighs.apricityui.init.Element;

/** Inline descendants painted by their formatting context. */
public final class NormalFlow {
    public static boolean isInlineTextPaintedByAncestor(Element element) {
        if (element == null) return false;
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.isInlineTextPaintedByAncestor(input.id);
    }
}
