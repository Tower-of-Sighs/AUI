package com.sighs.apricitytext;

import com.sighs.apricitytext.api.Boundaries;
import com.sighs.apricitytext.api.Offsets;
import com.sighs.apricitytext.spi.BoundaryAnalyzer;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.BitSet;
import java.util.Objects;
import java.util.function.Function;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UnicodeConformanceTest {
    @Test
    void graphemes() throws IOException {
        check("Grapheme", 766, Boundaries::graphemes);
    }

    @Test
    void words() throws IOException {
        check("Word", 1944, Boundaries::words);
    }

    @Test
    void lines() throws IOException {
        check("Line", 19338, Boundaries::lineBreaks);
    }

    private void check(String suite, int count, Function<Boundaries, Offsets> getter) throws IOException {
        BoundaryAnalyzer analyzer = BoundaryAnalyzer.unicode17();
        assertEquals("17.0.0", analyzer.unicodeVersion());
        String file = "/unicode/" + suite + "BreakTest.txt.gz";
        int total = 0;
        int failures = 0;
        StringBuilder samples = new StringBuilder();
        try (var stream = new GZIPInputStream(Objects.requireNonNull(getClass().getResourceAsStream(file)));
             var input = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String row; (row = input.readLine()) != null; ) {
                total++;
                StringBuilder text = new StringBuilder();
                BitSet expected = new BitSet();
                for (String token : row.split("\\s+")) {
                    if (token.equals("÷")) expected.set(text.length());
                    else if (!token.equals("×")) text.appendCodePoint(Integer.parseInt(token, 16));
                }
                Offsets actual = getter.apply(analyzer.analyze(text.toString()));
                if (!actual.equals(new Offsets(expected)) && ++failures <= 8) {
                    samples.append('\n').append(row).append(" => ").append(actual).append(" expected ").append(expected);
                }
            }
        }
        assertEquals(count, total);
        assertEquals(0, failures, samples.toString());
    }
}
