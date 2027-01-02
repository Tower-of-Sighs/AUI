package com.sighs.apricitytext.api;

/** Paragraph-local coordinates. The origin is at the top left. */
public record Rect(double x, double y, double width, double height) {
    public Rect {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(width)
                || !Double.isFinite(height) || width < 0 || height < 0) {
            throw new IllegalArgumentException("Invalid rectangle");
        }
    }

    public double right() { return x + width; }
    public double bottom() { return y + height; }

    public boolean contains(double px, double py) {
        return px >= x && px < right() && py >= y && py < bottom();
    }

    public Rect clipX(double left, double right) {
        double from = Math.max(left, x);
        return new Rect(from, y, Math.max(0, Math.min(right, right()) - from), height);
    }
}
