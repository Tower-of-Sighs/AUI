package com.sighs.apricitytext.api;

import com.sighs.apricitytext.internal.MeasurementPlan;

import java.util.List;

/** Read-only measurement snapshot. It never retains a font callback or host document. */
public final class PreparedParagraph {
    /** Measured text only. The first range refers to the source, the second to the display text. */
    public record Run(Range range, Range displayRange, RunStyle style, MeasuredRun measurement) {}

    final Object owner;
    final MeasurementPlan plan;
    private final long fontRevision;
    private final String unicodeVersion;
    private final Measurement minimum;
    private final Measurement natural;

    PreparedParagraph(Object owner, MeasurementPlan plan, long fontRevision, String unicodeVersion,
                      Measurement minimum, Measurement natural) {
        this.owner = owner;
        this.plan = plan;
        this.fontRevision = fontRevision;
        this.unicodeVersion = unicodeVersion;
        this.minimum = minimum;
        this.natural = natural;
    }

    public Paragraph paragraph() { return plan.paragraph(); }
    /** Original source boundaries, before whitespace processing. */
    public Boundaries boundaries() { return plan.boundaries(); }
    /** Normalized text before trimming each line. */
    public String displayText() { return plan.displayText(); }
    /** Unicode boundaries of the display text. CSS break policies are applied during layout. */
    public Boundaries displayBoundaries() { return plan.displayBoundaries(); }
    public Range sourceRange(Range displayRange) { return plan.sourceRange(displayRange); }
    /** Snap an offset inside collapsed whitespace or CRLF to its leading or trailing edge. */
    public int displayOffset(int sourceOffset, boolean trailing) { return plan.displayOffset(sourceOffset, trailing); }
    public List<Run> runs() { return plan.runs(); }
    public String unicodeVersion() { return unicodeVersion; }
    public long fontRevision() { return fontRevision; }
    public Measurement minimum() { return minimum; }
    public Measurement natural() { return natural; }

    public IntrinsicWidths intrinsics() {
        return new IntrinsicWidths(minimum.width(), natural.width());
    }
}
