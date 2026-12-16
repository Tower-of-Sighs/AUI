package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.style.GridTemplate;
import com.sighs.apricitylayout.api.style.GridTemplate.*;
import com.sighs.apricityui.style.ShorthandParser;
import com.sighs.apricityui.style.Style;

import java.util.*;

import static com.sighs.apricitylayout.api.style.GridTemplate.AUTO;
import static com.sighs.apricitylayout.api.style.GridTemplate.AUTO_LINE;
import static com.sighs.apricitylayout.api.style.GridTemplate.AUTO_TRACK;

/** Compiles CSS track lists and named lines before passing them to ApricityLayout. */
final class GridSyntax {
    static GridTemplate compile(Style style) {
        var builder = GridTemplate.builder()
                .columns(parseAxis(style.gridTemplateColumns))
                .rows(parseAxis(style.gridTemplateRows))
                .autoColumns(parseImplicitTracks(style.gridAutoColumns))
                .autoRows(parseImplicitTracks(style.gridAutoRows))
                .columnLines(parseLine(style.gridColumnStart), parseLine(style.gridColumnEnd))
                .rowLines(parseLine(style.gridRowStart), parseLine(style.gridRowEnd));
        var areas = ShorthandParser.parseGridTemplateAreas(style.gridTemplateAreas);
        if (areas != null) builder.areas(areas.rectangles(), areas.rows(), areas.columns());
        return builder.build();
    }

    private static TrackBreadth parseTrackBreadth(String raw) {
        String value = raw.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "auto" -> AUTO;
            case "min-content" -> new TrackBreadth(TrackSizingKind.MIN, null, 0);
            case "max-content" -> new TrackBreadth(TrackSizingKind.MAX, null, 0);
            default ->
                    value.endsWith("fr") ? new TrackBreadth(TrackSizingKind.FR, null, Double.parseDouble(value.substring(0, value.length() - 2)))
                            : new TrackBreadth(TrackSizingKind.LENGTH, CssLength.parse(value).toLength(), 0);
        };
    }

    private static <T> Map<String, T> syntaxCache() {
        return new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, T> eldest) {
                return size() > 512;
            }
        };
    }

    private static final class ParsedSyntax {
        final Map<String, AxisTemplate> axes = syntaxCache();
        final Map<String, GridTrack> tracks = syntaxCache();
        final Map<String, GridLine> lines = syntaxCache();
        final Map<String, List<GridTrack>> implicit = syntaxCache();
    }

    // Share immutable syntax, never mutable GridAxis sizes/placement/auto-fit state.
    private static final ThreadLocal<ParsedSyntax> PARSED_SYNTAX = ThreadLocal.withInitial(ParsedSyntax::new);

    private static GridTrack parseTrack(String raw) {
        if (raw.length() > 4096) return parseTrackUncached(raw);
        return PARSED_SYNTAX.get().tracks.computeIfAbsent(raw, GridSyntax::parseTrackUncached);
    }

    private static GridTrack parseTrackUncached(String raw) {
        String lower = raw.toLowerCase(Locale.ROOT);
        if ("auto".equals(lower)) return AUTO_TRACK;
        if (lower.startsWith("minmax(")) {
            List<String> args = ShorthandParser.parseGridFunctionArgumentsCached(raw);
            return new GridTrack(parseTrackBreadth(args.get(0)), parseTrackBreadth(args.get(1)), null);
        }
        if (lower.startsWith("fit-content("))
            return new GridTrack(AUTO, new TrackBreadth(TrackSizingKind.MAX, null, 0), CssLength.parse(ShorthandParser.parseGridFunctionArgumentsCached(raw).get(0)).toLength());
        TrackBreadth b = parseTrackBreadth(raw);
        return new GridTrack(b.kind() == TrackSizingKind.FR ? AUTO : b, b, null);
    }

    private static List<GridTrack> parseImplicitTracks(String raw) {
        // Even cached syntax is valid only if its relative lengths are valid in the current context.
        if (!ShorthandParser.isValidGridTrackList(raw, false)) return List.of(AUTO_TRACK);
        if (raw.length() > 4096) return parseImplicitTracksUncached(raw);
        return PARSED_SYNTAX.get().implicit.computeIfAbsent(raw, GridSyntax::parseImplicitTracksUncached);
    }

    private static List<GridTrack> parseImplicitTracksUncached(String raw) {
        ArrayList<GridTrack> tracks = new ArrayList<>();
        for (String token : ShorthandParser.splitGridTokensCached(raw)) tracks.add(parseTrack(token));
        return tracks.isEmpty() ? List.of(AUTO_TRACK) : List.copyOf(tracks);
    }

    private static AxisTemplate parseAxis(String raw) {
        if (!ShorthandParser.isValidGridTrackList(raw, true) || "none".equalsIgnoreCase(raw.trim()))
            return AxisTemplate.builder().build();
        if (raw.length() > 4096) return parseAxisUncached(raw);
        return PARSED_SYNTAX.get().axes.computeIfAbsent(raw, GridSyntax::parseAxisUncached);
    }

    private static AxisTemplate parseAxisUncached(String raw) {
        List<String> tokens = ShorthandParser.splitGridTokensCached(raw);
        boolean subgrid = "subgrid".equalsIgnoreCase(tokens.get(0));
        return parseParts(subgrid ? tokens.subList(1, tokens.size()) : tokens, subgrid);
    }

    private static AxisTemplate parseParts(List<String> tokens, boolean subgrid) {
        AxisTemplate.Builder builder = subgrid ? AxisTemplate.subgridBuilder() : AxisTemplate.builder();
        for (String token : tokens) {
            if (token.startsWith("[")) {
                builder.lineNames(ShorthandParser.splitGridTokensCached(token.substring(1, token.length() - 1)));
            } else if (token.toLowerCase(Locale.ROOT).startsWith("repeat(")) {
                List<String> args = ShorthandParser.parseGridFunctionArgumentsCached(token);
                AxisTemplate pattern = parseParts(ShorthandParser.splitGridTokensCached(args.get(1)), subgrid);
                Integer count = ShorthandParser.parseGridInteger(args.get(0));
                if (count != null) builder.repeat(count, pattern);
                else builder.autoRepeat("auto-fit".equalsIgnoreCase(args.get(0)), pattern);
            } else {
                builder.track(parseTrack(token));
            }
        }
        return builder.build();
    }

    private static GridLine parseLine(String raw) {
        if (raw == null) return AUTO_LINE;
        if (raw.length() > 4096) return parseLineUncached(raw);
        return PARSED_SYNTAX.get().lines.computeIfAbsent(raw, GridSyntax::parseLineUncached);
    }

    private static GridLine parseLineUncached(String raw) {
        boolean span = false;
        int number = 0;
        String name = null;
        for (String token : ShorthandParser.splitGridTokensCached(raw)) {
            if ("auto".equalsIgnoreCase(token)) return AUTO_LINE;
            if ("span".equalsIgnoreCase(token)) span = true;
            else if (ShorthandParser.parseGridInteger(token) != null) number = ShorthandParser.parseGridInteger(token);
            else name = token;
        }
        if (number == 0 && name == null && !span) return AUTO_LINE;
        return new GridLine(span, number == 0 ? 1 : number, name, false);
    }

}
