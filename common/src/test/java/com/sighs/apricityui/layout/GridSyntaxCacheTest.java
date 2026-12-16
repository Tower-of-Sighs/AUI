package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.geometry.GridLayoutResult;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.GridStyle;
import com.sighs.apricitylayout.api.style.GridTemplate;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Length;
import com.sighs.apricityui.style.ShorthandParser;
import com.sighs.apricityui.style.Style;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GridSyntaxCacheTest {
    private final LayoutTree<String> tree = new LayoutTree<>();
    private final NodeId grid = tree.createNode("grid");

    private void setGrid(GridTemplate template) {
        tree.setStyle(grid, LayoutStyle.builder().display(Display.GRID).template(template).build());
    }

    private GridLayoutResult layout(int width, int viewportWidth) {
        tree.compute(grid, LayoutConstraints.exact(width, 60), LayoutEnvironment.of(viewportWidth, 600));
        return tree.getGridLayout(grid);
    }

    private NodeId item(NodeId parent, String start, String end) {
        Style style = new Style();
        style.gridColumnStart = start;
        style.gridColumnEnd = end;
        var child = tree.createNode("item");
        tree.setStyle(child, LayoutStyle.builder().template(GridSyntax.compile(style)).build());
        tree.appendChild(parent, child);
        return child;
    }

    @Test
    void cachedTokensAndArgumentsAreImmutable() {
        String raw = "[Header] repeat(2, minmax(20px, 1fr)) [Footer]";
        List<String> tokens = ShorthandParser.splitGridTokensCached(raw);
        assertSame(tokens, ShorthandParser.splitGridTokensCached(raw));
        assertEquals("[Header]", tokens.get(0));
        assertThrows(UnsupportedOperationException.class, tokens::clear);
        assertEquals(3, tokens.size());
        String function = "minmax(20px, 1fr)";
        List<String> args = ShorthandParser.parseGridFunctionArgumentsCached(function);
        assertSame(args, ShorthandParser.parseGridFunctionArgumentsCached(function));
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
        var template = GridSyntax.compile(style);
        assertSame(template.axis(true), GridSyntax.compile(style).axis(true));
        setGrid(template);
        tree.appendChild(grid, tree.createNode("child"));
        assertEquals(100d, layout(500, 1000).columnSizes().get(0), .0001);
        assertEquals(200d, layout(500, 2000).columnSizes().get(0), .0001);
    }

    @Test
    void repeatedTemplatesRepositionCaseSensitiveLinesOnResize() {
        Style style = new Style();
        style.gridTemplateColumns = "[Header] repeat(auto-fit, 40px) [header]";
        tree.setStyle(grid, LayoutStyle.builder().display(Display.GRID).template(GridSyntax.compile(style))
                .grid(GridStyle.builder().columnGap(Length.px(10)).build()).build());
        var child = item(grid, "Header", "header");
        var small = layout(100, 500);
        assertEquals(List.of(40d, 40d), small.columnSizes());
        assertEquals(90d, tree.getLayout(child).borderBox().width());
        assertEquals(List.of(40d, 40d, 40d, 40d), layout(200, 500).columnSizes());
        assertEquals(190d, tree.getLayout(child).borderBox().width());
        assertEquals(small.columnSizes(), layout(100, 500).columnSizes());
        assertEquals(90d, tree.getLayout(child).borderBox().width());
    }

    @Test
    void parserPassesStructuredNamesPlacementAreasAndImplicitTracksToLayoutEngine() {
        Style style = new Style();
        style.gridTemplateColumns = "[edge] repeat(2, [cell] 40px) [finish]";
        style.gridAutoRows = "12px 20px";
        style.gridColumnStart = "cell 2";
        style.gridColumnEnd = "span 2";
        style.gridTemplateAreas = "\"head head\" \"side body\"";
        GridTemplate template = GridSyntax.compile(style);

        assertEquals(2, template.implicit(false).size());
        assertEquals("cell", template.line(true, false).name());
        assertEquals(2, template.line(true, false).number());
        assertTrue(template.line(true, true).span());
        assertEquals(2, template.areaRows());
        assertEquals(2, template.areaColumns());
        assertTrue(template.areas().containsKey("body"));

        style.gridTemplateColumns = "5px";
        style.gridTemplateAreas = "none";
        setGrid(template);
        var child = item(grid, "cell 2", "finish");
        var result = layout(100, 500);
        assertEquals(List.of(40d, 40d), result.columnSizes());
        assertEquals(2, result.rowSizes().size());
        assertEquals(40d, tree.getLayout(child).borderBox().x());
        assertEquals(40d, tree.getLayout(child).borderBox().width());
    }

    @Test
    void emptyLineNameGroupsInSubgridSyntaxSurviveStructuredCompilation() {
        Style style = new Style();
        style.gridTemplateColumns = "repeat(3, 40px)";
        setGrid(GridSyntax.compile(style));
        style.gridColumnEnd = "span 3";
        style.gridTemplateColumns = "subgrid [before] repeat(2, [cell] []) [after]";
        GridTemplate template = GridSyntax.compile(style);
        assertTrue(template.subgrid(true));
        var subgrid = tree.createNode("subgrid");
        tree.setStyle(subgrid, LayoutStyle.builder().display(Display.GRID).template(template).build());
        tree.appendChild(grid, subgrid);
        var child = item(subgrid, "cell", "cell 2");
        layout(120, 500);
        assertEquals(40d, tree.getLayout(child).borderBox().x());
        assertEquals(80d, tree.getLayout(child).borderBox().width());
    }

    @Test
    void dotOnlyAreaTemplatesRetainTheirExplicitTrackDimensions() {
        Style style = new Style();
        style.gridTemplateAreas = "\". . .\" \". . .\"";
        GridTemplate template = GridSyntax.compile(style);
        assertTrue(template.areas().isEmpty());
        assertEquals(2, template.areaRows());
        assertEquals(3, template.areaColumns());
        setGrid(template);
        var result = layout(120, 500);
        assertEquals(3, result.columnSizes().size());
        assertEquals(2, result.rowSizes().size());
    }

    @Test
    void invalidSyntaxDoesNotProduceTracksSubgridsOrAreaDimensions() {
        Style style = new Style();
        style.gridTemplateColumns = "subgrid repeat(auto-fit, [cell])";
        style.gridTemplateRows = "repeat(2, repeat(3, 10px))";
        style.gridTemplateAreas = "'A A' 'B'";
        GridTemplate template = GridSyntax.compile(style);
        assertFalse(template.subgrid(true));
        setGrid(template);
        var result = layout(200, 500);
        assertTrue(result.columnSizes().isEmpty());
        assertTrue(result.rowSizes().isEmpty());
        assertEquals(0, template.areaRows());
        assertEquals(0, template.areaColumns());
    }

    @Test
    void cachedAxisIsValidatedAgainAfterViewportChanges() {
        Style style = new Style();
        style.gridTemplateColumns = "repeat(2, calc(10vw - 100px))";
        try {
            Size.setViewportOverride(2000, 500);
            setGrid(GridSyntax.compile(style));
            assertEquals(List.of(100d, 100d), layout(500, 2000).columnSizes());
            Size.setViewportOverride(500, 500);
            setGrid(GridSyntax.compile(style));
            assertTrue(layout(500, 500).columnSizes().isEmpty());
        } finally {
            Size.clearViewportOverride();
        }
    }
}
