package com.sighs.apricityui.canvas;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CanvasSvgPathParserTest {
    @Test
    void extraMovetoCoordinatePairsBecomeLinesInTheSameSubpath() {
        var shape = new CanvasPath2D("M 2 2 18 2 18 18 2 18 Z").asShape();
        assertTrue(shape.contains(10, 10));
        assertEquals(16, shape.getBounds2D().getWidth());
        assertEquals(16, shape.getBounds2D().getHeight());
    }

    @Test
    @Timeout(value = 1, unit = TimeUnit.SECONDS)
    void malformedNumberStopsParsingInsteadOfRetryingForever() {
        var shape = new CanvasPath2D("M 2 2 L nope").asShape();
        assertEquals(0, shape.getBounds2D().getWidth());
        assertEquals(0, shape.getBounds2D().getHeight());
    }
}
