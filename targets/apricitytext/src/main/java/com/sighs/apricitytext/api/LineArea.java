package com.sighs.apricitytext.api;

/** Physical edges before indentation. nextY is the next possible clearance or positive infinity. */
public record LineArea(double left, double right, double nextY) {
    public LineArea {
        if (!Double.isFinite(right - left) || right < left || Double.isNaN(nextY) || nextY == Double.NEGATIVE_INFINITY) {
            throw new IllegalArgumentException("Invalid line area");
        }
    }

    public LineArea(double left, double right) {
        this(left, right, Double.POSITIVE_INFINITY);
    }

    public double width() { return right - left; }
}
