package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.scroll.ScrollMetrics;
import com.sighs.apricitylayout.api.scroll.ScrollPass;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;

import java.util.List;

/** Coordinates publication with the host's paint gate. All measurements belong to the layout tree. */
public final class ScrollLayout {
    private ScrollLayout() {}

    public static ScrollMetrics metrics(Element element) { return element.getLayout().scrollMetrics; }

    public static ScrollMetrics resolve(Element element) {
        var input = AuiLayoutBridge.input(element);
        return input.bridge.tree.getScrollMetrics(input.id);
    }

    public static double gutter(Element element, boolean horizontalBar) {
        ScrollMetrics result = resolve(element);
        return horizontalBar ? result.horizontalGutter() : result.verticalGutter();
    }

    static ScrollPass begin(Document document, List<Element> targets) {
        return document.getLayout().bridge.tree.beginScrollPass(targets.stream()
                .filter(element -> element.parentElement == null || element == document.documentElement)
                .map(AuiLayoutBridge::node).toList());
    }
}
