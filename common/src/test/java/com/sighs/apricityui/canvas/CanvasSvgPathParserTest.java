package com.sighs.apricityui.canvas;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.awt.geom.Point2D;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CanvasSvgPathParserTest {
    @Test
    void extraMovetoCoordinatePairsBecomeLinesInTheSameSubpath() {
        var path = new CanvasPath2D("M 2 2 18 2 18 18 2 18 Z l 3 0");
        var shape = path.asShape();
        assertTrue(shape.contains(10, 10));
        assertEquals(16, shape.getBounds2D().getWidth());
        assertEquals(16, shape.getBounds2D().getHeight());
        assertEquals(new Point2D.Double(5, 2), path.raw().getCurrentPoint());
    }

    @Test
    @Timeout(value = 1, unit = TimeUnit.SECONDS)
    void malformedNumberStopsParsingInsteadOfRetryingForever() {
        var shape = new CanvasPath2D("M 2 2 L nope").asShape();
        assertEquals(0, shape.getBounds2D().getWidth());
        assertEquals(0, shape.getBounds2D().getHeight());
    }
}
