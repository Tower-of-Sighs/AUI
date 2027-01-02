package com.sighs.apricitytext.spi;

import com.sighs.apricitytext.api.LineArea;

/** Read-only for one pass. A taller line can require another query at the same top. */
@FunctionalInterface
public interface LineAreaProvider {
    LineArea area(int lineIndex, double top, double height);

    /** Change when the host updates the exclusion geometry. */
    default long revision() { return 0; }
}
