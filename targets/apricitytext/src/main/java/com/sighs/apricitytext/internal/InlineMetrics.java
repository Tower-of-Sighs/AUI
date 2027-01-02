package com.sighs.apricitytext.internal;

import com.sighs.apricitytext.api.FontMetrics;
import com.sighs.apricitytext.api.InlineBox;
import com.sighs.apricitytext.api.RunStyle;
import com.sighs.apricitytext.api.VerticalAlign;

/** Layout height may include negative leading. Paint uses the actual font or object extents. */
record InlineMetrics(double height, double baseline, double ascent, double descent, VerticalAlign align) {
    static InlineMetrics text(RunStyle style, FontMetrics font) {
        double height = style.lineHeight() == 0 ? font.naturalHeight() : style.lineHeight();
        return new InlineMetrics(height, font.baseline(height), font.ascent(), font.descent(), style.align());
    }

    static InlineMetrics object(InlineBox box) {
        return new InlineMetrics(box.height(), box.baseline(), box.baseline(), box.height() - box.baseline(), box.align());
    }

    /** Relative to the paragraph baseline, the middle of the root x-height lies above zero. */
    private double above(double xHeight) {
        return align.mode() == VerticalAlign.Mode.MIDDLE ? (height + xHeight) * 0.5 : baseline + align.offset();
    }

    static final class Line {
        private final double xHeight;
        private double above;
        private double below;
        private double tallest;
        private boolean bottom;

        Line(InlineMetrics strut, double xHeight) {
            this.xHeight = xHeight;
            reset(strut);
        }

        void reset(InlineMetrics strut) {
            tallest = 0;
            bottom = false;
            above = strut.baseline;
            below = strut.height - above;
        }

        void include(InlineMetrics metrics) {
            switch (metrics.align.mode()) {
                case TOP, BOTTOM -> {
                    // Equal-height contenders leave the first alignment in document order in control.
                    if (metrics.height > tallest) {
                        tallest = metrics.height;
                        bottom = metrics.align.mode() == VerticalAlign.Mode.BOTTOM;
                    }
                }
                default -> {
                    double up = metrics.above(xHeight);
                    above = Math.max(above, up);
                    below = Math.max(below, metrics.height - up);
                }
            }
        }

        double height() { return Math.max(above + below, tallest); }

        double baseline() {
            return bottom ? Math.max(above, tallest - below) : above;
        }

        double baselineOf(InlineMetrics metrics) {
            return switch (metrics.align.mode()) {
                case TOP -> metrics.baseline;
                case BOTTOM -> height() - metrics.height + metrics.baseline;
                default -> baseline() - metrics.above(xHeight) + metrics.baseline;
            };
        }
    }
}
