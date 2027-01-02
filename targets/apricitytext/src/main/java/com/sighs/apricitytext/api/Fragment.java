package com.sighs.apricitytext.api;

import java.util.List;

/**
 * One whole object, control, or contiguous piece of shaped text. The run may be shared across
 * sources. firstStop and lastStop index its advances, with the latter at the end of this piece.
 * originX is the first logical stop, which can be to the right of the last with negative spacing.
 */
public record Fragment(Range range, Range displayRange, List<SourceSlice> sources, Rect bounds,
                       double originX, double baseline, PreparedParagraph.Run run, int firstStop, int lastStop) {
    public Fragment {
        sources = List.copyOf(sources);
    }

    public InlineBox object() { return sources.get(0).box(); }
    public long sourceId() { return sources.get(0).sourceId(); }

    /** Absolute x of a grapheme boundary, indexed relative to the start of this piece. */
    public double xAt(int index) {
        if (index < 0 || index > lastStop - firstStop) throw new IndexOutOfBoundsException(index);
        if (index == 0) return originX;
        if (object() != null) return originX + object().width();
        if (run == null) return bounds.right();
        var measured = run.measurement();
        return originX + (measured.position(firstStop + index) - measured.position(firstStop))
                + run.style().letterSpacing() * index;
    }

    /** A glyph spanning several paint sources is owned by the slice containing its first offset. */
    public boolean owns(MeasuredRun.Glyph glyph) {
        if (run == null) return false;
        int offset = run.displayRange().start() + glyph.cluster().start();
        return displayRange.start() <= offset && offset < displayRange.end();
    }
}
