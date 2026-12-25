package com.sighs.apricityui.element;

import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.render.CommittedGeometry;
import com.sighs.apricityui.render.DevicePixelGrid;
import com.sighs.apricityui.webapi.TestDocumentFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

class TextureGeometryTest {
    private final Document document = TestDocumentFactory.createDocument();

    @AfterEach
    void close() {
        document.remove();
    }

    @ParameterizedTest
    @CsvSource({"1,33,34,33", "1.25,42,41,42", "1.5,50,50,50"})
    void sharedEdgesPreserveTheGridWidthInDevicePixels(double scale, int first, int middle, int last) {
        document.body.setAttribute("style", "margin:0;width:320px");
        var grid = new Element(document, "div");
        grid.setAttribute("style", "display:grid;width:100px;grid-template-columns:repeat(3,minmax(0,1fr));"
                + "grid-template-rows:20px");
        document.body.appendChild(grid);
        Element[] cells = {new Canvas(document), new Iframe(document), new Canvas(document)};
        for (Element cell : cells) {
            cell.setAttribute("style", "place-self:stretch;min-width:0;min-height:0;border:0;padding:0");
            grid.appendChild(cell);
        }
        document.tickFrame();
        document.hitTest(Position.ZERO);
        double edge = 0;
        double total = 0;
        int[] expected = {first, middle, last};
        try (var probe = MeasurementScope.probeMeasurements()) {
            for (int i = 0; i < cells.length; i++) {
                var box = CommittedGeometry.committedRect(cells[i]).layout().contentBox();
                assertEquals(100.0 / 3, box.width(), 1e-6);
                var target = DevicePixelGrid.snap(box, scale);
                assertEquals(edge, target.x() * scale, .0001);
                assertEquals(expected[i], target.width() * scale, .0001);
                edge = target.maxX() * scale;
                total += target.width() * scale;
            }
            assertEquals(100 * scale, edge, .0001);
            assertEquals(100 * scale, total, .0001);
            assertEquals(0, probe.count());
        }
    }

    @Test
    void capturedReleaseSurvivesLayoutInvalidationWithoutRebuildingTheFrame() {
        var frame = new Iframe(document);
        frame.setAttribute("style", "display:block;width:100px;height:60px");
        document.body.appendChild(frame);
        document.tickFrame();
        document.hitTest(Position.ZERO);
        int[] pressed = frame.toViewport(25, 20, false);
        assertNotNull(pressed);
        frame.getLayout().clearCommittedLayoutSubtree();
        try (var probe = MeasurementScope.probeMeasurements()) {
            assertNull(frame.toViewport(25, 20, false));
            assertArrayEquals(pressed, frame.toViewport(140, 30, true));
            assertNull(CommittedGeometry.committedRect(frame));
            assertEquals(0, probe.count());
        }
    }

    @Test
    void iframePointerUsesThePaintedEdgesAfterTranslation() {
        var frame = new Iframe(document);
        frame.setAttribute("style", "display:block;position:absolute;left:10.6px;top:1.6px;border:0;padding:0;"
                + "width:33.3px;height:11.7px;transform:translate(18px,8px)");
        document.body.appendChild(frame);
        document.tickFrame();
        document.hitTest(Position.ZERO);
        // At unit scale the content spans [11,44] x [2,13] before the visual translation.
        try (var probe = MeasurementScope.probeMeasurements()) {
            assertNull(frame.toViewport(28.9, 10.2, false));
            assertArrayEquals(new int[]{3, 5}, frame.toViewport(32.2, 15.2, false));
            assertArrayEquals(new int[]{0, 11}, frame.toViewport(20, 40, true));
            assertEquals(0, probe.count());
        }
    }
}
