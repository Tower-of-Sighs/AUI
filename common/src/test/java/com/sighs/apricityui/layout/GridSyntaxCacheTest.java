package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricityui.style.ShorthandParser;
import com.sighs.apricityui.style.Style;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GridSyntaxCacheTest {
    @Test
    void cachedTokensAndArgumentsAreImmutableWhileLegacyResultsAreIndependent() {
        String raw = "[Header] repeat(2, minmax(20px, 1fr)) [Footer]";
        List<String> tokens = ShorthandParser.splitGridTokensCached(raw);
        assertSame(tokens, ShorthandParser.splitGridTokensCached(raw));
        assertEquals("[Header]", tokens.get(0));
        assertThrows(UnsupportedOperationException.class, tokens::clear);
        ShorthandParser.splitGridTokens(raw).clear();
        assertEquals(3, tokens.size());
        String function = "minmax(20px, 1fr)";
        List<String> args = ShorthandParser.parseGridFunctionArgumentsCached(function);
        assertSame(args, ShorthandParser.parseGridFunctionArgumentsCached(function));
        ShorthandParser.parseGridFunctionArguments(function).clear();
        assertEquals(List.of("20px", "1fr"), args);
        assertThrows(UnsupportedOperationException.class, args::clear);
    }

    @Test
    void validationKeepsTemplateModeAndRuntimeLengthContextSeparate() {
        assertTrue(ShorthandParser.isValidGridTrackList("repeat(2, 40px)", true));
        assertFalse(ShorthandParser.isValidGridTrackList("repeat(2, 40px)", false));
        assertTrue(ShorthandParser.isValidGridTrackList("subgrid [Header]", true));
        assertFalse(ShorthandParser.isValidGridTrackList("subgrid [Header]", false));
        try {
            Size.setViewportOverride(500, 500);
            assertFalse(ShorthandParser.isValidGridTrackList("calc(10vw - 100px)", true));
            Size.setViewportOverride(2000, 500);
            assertTrue(ShorthandParser.isValidGridTrackList("calc(10vw - 100px)", true));
            Size.setViewportOverride(500, 500);
            assertFalse(ShorthandParser.isValidGridTrackList("calc(10vw - 100px)", true));
        } finally {
            Size.clearViewportOverride();
        }
    }

    @Test
    void immutableTrackSyntaxReusesParsingButNotResolvedPixels() {
        Style style = new Style();
        style.gridTemplateColumns = "10vw";
        var template = new GridSyntax(style);
        var track = template.axis(true, 500, 0, false).tracks.get(0);
        assertSame(track, template.axis(true, 500, 0, false).tracks.get(0));

        var tree = new LayoutTree<String>();
        var grid = tree.createNode("grid");
        tree.setStyle(grid, LayoutStyle.builder().display(Display.GRID).template(template).build());
        tree.appendChild(grid, tree.createNode("child"));
        var constraints = LayoutConstraints.exact(500, 60);
        tree.compute(grid, constraints, LayoutEnvironment.of(1000, 600));
        assertEquals(100d, tree.getGridLayout(grid).columnSizes().get(0), .0001);
        tree.compute(grid, constraints, LayoutEnvironment.of(2000, 600));
        assertEquals(200d, tree.getGridLayout(grid).columnSizes().get(0), .0001);
    }

    @Test
    void repeatedTemplatesGetFreshAxesAndDynamicRepeatCounts() {
        Style style = new Style();
        style.gridTemplateColumns = "[Header] repeat(auto-fit, 40px) [Footer]";
        var template = new GridSyntax(style);
        var small = template.axis(true, 100, 10, false);
        var large = template.axis(true, 200, 10, false);
        assertNotSame(small, large);
        assertEquals(2, small.tracks.size());
        assertEquals(4, large.tracks.size());
        assertTrue(small.names.containsKey("Header"));
        assertFalse(small.names.containsKey("header"));
        small.tracks.clear();
        assertEquals(4, large.tracks.size(), "mutable placement state must not be shared");
        assertEquals(2, template.axis(true, 100, 10, false).tracks.size());
    }
}
