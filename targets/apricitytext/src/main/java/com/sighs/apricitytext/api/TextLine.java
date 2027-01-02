package com.sighs.apricitytext.api;

import java.util.List;

/**
 * Source offsets use original UTF-16. [start,nextStart) includes consumed whitespace
 * and the hard separator. logicalEnd excludes that separator. displayRange encloses the display
 * fragments. After clipping, use LayoutResult.text(line) to skip any gaps between fragments.
 * Width includes preserved hanging spaces. fitWidth excludes them when considering soft breaks.
 * x, top and baseline are absolute within the paragraph. area is the available strip before indent.
 */
public record TextLine(int start, int visibleStart, int visibleEnd, int logicalEnd, int nextStart, Range displayRange,
                       boolean hardBreak, double width, double fitWidth, double height,
                       double x, double top, double baseline, LineArea area, AreaDiagnostic diagnostic,
                       List<Fragment> fragments, List<SpanBox> boxes, CaretStops stops) {
    public enum AreaDiagnostic { NONE, NON_ADVANCING_NEXT_Y, RETRY_LIMIT }

    public TextLine {
        fragments = List.copyOf(fragments);
        boxes = List.copyOf(boxes);
    }
}
