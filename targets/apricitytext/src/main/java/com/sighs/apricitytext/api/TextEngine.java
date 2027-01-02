package com.sighs.apricitytext.api;

import com.sighs.apricitytext.internal.MeasurementPlan;
import com.sighs.apricitytext.spi.BoundaryAnalyzer;
import com.sighs.apricitytext.spi.FontMeasurer;

import java.util.Objects;

/** One engine per font environment. Call it on the host's layout thread. */
public final class TextEngine implements AutoCloseable {
    private final Object identity = new Object();
    private FontMeasurer fonts;
    private BoundaryAnalyzer analyzer;

    private TextEngine(FontMeasurer fonts, BoundaryAnalyzer analyzer) {
        this.fonts = Objects.requireNonNull(fonts);
        this.analyzer = Objects.requireNonNull(analyzer);
    }

    public static TextEngine open(FontMeasurer fonts) {
        return open(fonts, BoundaryAnalyzer.unicode17());
    }

    public static TextEngine open(FontMeasurer fonts, BoundaryAnalyzer analyzer) {
        return new TextEngine(fonts, analyzer);
    }

    public PreparedParagraph prepare(Paragraph paragraph) {
        ensureOpen();
        long revision = fonts.revision();
        String version = Objects.requireNonNull(analyzer.unicodeVersion());
        MeasurementPlan plan = new MeasurementPlan(paragraph, analyzer, fonts);
        Measurement natural = plan.measure(Constraints.maxContent(), fonts);
        Measurement minimum = plan.measure(Constraints.minContent(), fonts);
        if (revision != fonts.revision() || !version.equals(analyzer.unicodeVersion())) {
            throw new IllegalStateException("Measurement environment changed during preparation");
        }
        return new PreparedParagraph(identity, plan, revision, version, minimum, natural);
    }

    public Measurement measure(PreparedParagraph prepared, Constraints constraints) {
        prepared = current(prepared, constraints);
        if (constraints == Constraints.maxContent()) return prepared.natural();
        if (constraints == Constraints.minContent()) return prepared.minimum();
        long revision = revision(constraints);
        Measurement result = prepared.plan.measure(constraints, fonts);
        requireCurrent(prepared, constraints, revision);
        return result;
    }

    public LayoutResult layout(PreparedParagraph prepared, Constraints constraints) {
        return layout(prepared, constraints, DisplayOptions.ALL);
    }

    public LayoutResult layout(PreparedParagraph prepared, Constraints constraints, DisplayOptions options) {
        Objects.requireNonNull(options);
        prepared = current(prepared, constraints);
        long revision = revision(constraints);
        LayoutResult result = prepared.plan.layout(prepared, constraints, fonts, options, revision);
        requireCurrent(prepared, constraints, revision);
        return result;
    }

    public LayoutResult reflow(LayoutResult previous, Constraints constraints) {
        return layout(previous.prepared(), constraints, previous.options());
    }

    private PreparedParagraph current(PreparedParagraph prepared, Constraints constraints) {
        ensureOpen();
        Objects.requireNonNull(constraints);
        if (prepared.owner != identity) throw new IllegalArgumentException("Snapshot belongs to a different engine");
        return valid(prepared) ? prepared : prepare(prepared.paragraph());
    }

    private boolean valid(PreparedParagraph prepared) {
        return prepared.fontRevision() == fonts.revision() && prepared.unicodeVersion().equals(analyzer.unicodeVersion());
    }

    private static long revision(Constraints constraints) {
        return constraints instanceof Constraints.Areas areas ? areas.provider().revision() : 0;
    }

    private void requireCurrent(PreparedParagraph prepared, Constraints constraints, long revision) {
        if (!valid(prepared) || revision(constraints) != revision) {
            throw new IllegalStateException("Measurement environment changed during measurement");
        }
    }

    private void ensureOpen() {
        if (fonts == null) throw new IllegalStateException("TextEngine is closed");
    }

    @Override
    public void close() {
        fonts = null;
        analyzer = null;
    }
}
