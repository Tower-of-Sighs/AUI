package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.element.Img;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.render.Rect;
import com.sighs.apricityui.webapi.TestDocumentFactory;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AuiLayoutBridgeTest {
    @Test
    void movingAnElementRetainsItsHandleAndUsesItsNewContainingBlock() {
        Document document = TestDocumentFactory.createDocument();
        Element first = append(document.body, "display:block;width:120px;height:40px");
        Element second = append(document.body, "display:block;width:200px;height:40px");
        Element child = append(first, "display:block;width:calc(50% - 5px);height:10px;margin:3px");
        var id = AuiLayoutBridge.node(child);
        var tree = document.getLayout().bridge.tree;
        assertSame(child, tree.getOwner(id));
        assertEquals(Display.BLOCK, tree.getStyle(id).display());
        assertEquals(List.of(id), tree.getChildren(AuiLayoutBridge.node(first)));
        assertEquals(55, AuiLayoutBridge.resolve(child).borderBox().width(), 0.001);

        second.appendChild(child);
        assertSame(id, AuiLayoutBridge.node(child));
        assertTrue(tree.getChildren(AuiLayoutBridge.node(first)).isEmpty());
        assertEquals(List.of(id), tree.getChildren(AuiLayoutBridge.node(second)));
        var border = AuiLayoutBridge.resolve(child).borderBox();
        assertEquals(95, border.width(), 0.001);
        var painted = new Rect(child);
        assertEquals(border.x(), painted.position.x + painted.box.getMarginLeft(), 0.001);
        assertEquals(border.y(), painted.position.y + painted.box.getMarginTop(), 0.001);
        assertEquals(border.width(), Size.of(child).width(), 0.001);
        assertEquals(border.y(), Position.of(child).y, 0.001);
        child.setInlineStyleProperty("width", "25%");
        assertEquals(50, AuiLayoutBridge.resolve(child).borderBox().width(), 0.001);
    }

    @Test
    void imageMeasurementUsesHostDimensions() {
        var document = TestDocumentFactory.createDocument();
        var image = new Img(document) {
            @Override public Size getIntrinsicSize() { return new Size(37, 19); }
        };
        document.body.appendChild(image);
        var border = AuiLayoutBridge.resolve(image).borderBox();
        assertEquals(37, border.width(), 0.001);
        assertEquals(19, border.height(), 0.001);
    }

    @Test
    void fractionalOrderDoesNotReorderFlexItems() {
        Document document = TestDocumentFactory.createDocument();
        Element flex = append(document.body, "display:flex;width:200px;height:64px");
        Element first = append(flex, "order:1.5;flex:1 0 0%");
        Element next = append(flex, "order:0;flex:1 0 0%");
        var bounds = flex.getBoundingClientRect();
        assertEquals(0, first.getBoundingClientRect().x - bounds.x, 0.001);
        assertEquals(100, next.getBoundingClientRect().x - bounds.x, 0.001);
    }

    @Test
    void positionedGridDescendantResolvesPaddingAgainstItsGridArea() {
        Document document = TestDocumentFactory.createDocument();
        Element grid = append(document.body, "display:inline-grid;position:relative;grid-template:50px 20px / 50px 20px");
        Element cell = append(grid, "grid-area:2/2/2/2");
        Element absolute = append(cell, "position:absolute;top:0;left:0;grid-area:1/1/1/1;padding:100%");
        Element margin = append(cell,
                "position:absolute;top:0;left:0;grid-area:1/1/1/1;width:10px;height:10px;margin-left:10%");
        MeasurementScope.begin();
        try {
            var bounds = grid.getBoundingClientRect();
            assertEquals(70, bounds.width, 0.001);
            assertEquals(20, cell.getBoundingClientRect().width, 0.001);
            var box = absolute.getBoundingClientRect();
            assertEquals(bounds.x, box.x, 0.001);
            assertEquals(bounds.y, box.y, 0.001);
            assertEquals(100, box.width, 0.001);
            assertEquals(100, box.height, 0.001);
            assertEquals(bounds.x + 5, margin.getBoundingClientRect().x, 0.001);

            grid.setInlineStyleProperty("grid-template-columns", "30px 20px");
            var resizedGrid = grid.getBoundingClientRect();
            assertEquals(50, resizedGrid.width, 0.001);
            var resized = absolute.getBoundingClientRect();
            assertEquals(60, resized.width, 0.001);
            assertEquals(60, resized.height, 0.001);
            assertEquals(resizedGrid.x + 3, margin.getBoundingClientRect().x, 0.001);
        } finally {
            MeasurementScope.end();
        }
    }

    @Test
    void invalidSelfStretchFallsBackToAutomaticAlignment() {
        Document document = TestDocumentFactory.createDocument();
        Element grid = append(document.body, "display:grid;grid-template:80px / 100px;align-items:stretch");
        Element cell = append(grid, "align-self:self-stretch");
        append(cell, "height:26px");
        assertEquals(80, cell.getBoundingClientRect().height, 0.001);
        cell.setInlineStyleProperty("align-self", "auto");
        assertEquals(80, cell.getBoundingClientRect().height, 0.001);
    }

    @Test
    void invalidInsetFallsBackToAutomaticPositioning() {
        Document document = TestDocumentFactory.createDocument();
        Element element = append(document.body, "position:absolute;top:unsupported(1px);left:unsupported(1px)");
        var inset = AuiLayoutBridge.toLayoutStyle(element).inset();
        assertTrue(inset.top().isAuto());
        assertTrue(inset.left().isAuto());
    }

    @Test
    void flexMinHeightUsesVerticalOverflow() {
        Document document = TestDocumentFactory.createDocument();
        Element column = append(document.body, "display:flex;flex-direction:column;height:0;align-items:flex-start");
        Element item = append(column, "overflow-x:clip;overflow-y:hidden");
        append(item, "width:100px;height:100px");
        assertEquals(0, column.getBoundingClientRect().height, 0.001);
        assertEquals(0, item.getBoundingClientRect().height, 0.001);
    }

    private static Element append(Element parent, String style) {
        Element e = new Element(parent.document, "div");
        e.setAttribute("style", style);
        parent.appendChild(e);
        return e;
    }
}
