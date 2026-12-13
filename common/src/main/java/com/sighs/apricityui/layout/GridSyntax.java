package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.style.GridTemplate;
import com.sighs.apricityui.style.ShorthandParser;
import com.sighs.apricityui.style.Style;
import java.util.*;

/** Compiles CSS track lists and named lines before passing them to ApricityLayout. */
final class GridSyntax extends GridTemplate {
    private final Style style;
    GridSyntax(Style style) { super(null); this.style = style; }
    @Override public GridAxis axis(boolean horizontal, double available, double gap, boolean minimum) {
        return parseTemplateTracks(horizontal ? style.gridTemplateColumns : style.gridTemplateRows, available, gap, minimum);
    }
    @Override public List<GridTrack> implicit(boolean horizontal) {
        return parseImplicitTracks(horizontal ? style.gridAutoColumns : style.gridAutoRows);
    }
    @Override public GridLine line(boolean horizontal, boolean end) {
        return parseLine(horizontal ? (end ? style.gridColumnEnd : style.gridColumnStart)
                : (end ? style.gridRowEnd : style.gridRowStart));
    }
    @Override public Map<String, int[]> areas() { return ShorthandParser.parseGridTemplateAreas(style.gridTemplateAreas); }
    @Override public int areaRows() {
        return "none".equalsIgnoreCase(style.gridTemplateAreas) ? 0 : ShorthandParser.splitGridTokensCached(style.gridTemplateAreas).size();
    }
    @Override public int areaColumns() {
        String row = ShorthandParser.splitGridTokensCached(style.gridTemplateAreas).get(0);
        return row.substring(1, row.length()-1).trim().split("\\s+").length;
    }
    @Override public boolean subgrid(boolean horizontal) {
        return subgridValue(horizontal ? style.gridTemplateColumns : style.gridTemplateRows);
    }
    @Override public void subgridNames(boolean horizontal, int span, GridAxis axis) {
        List<String> tokens = ShorthandParser.splitGridTokensCached(horizontal ? style.gridTemplateColumns : style.gridTemplateRows);
        int fixedNames = 0;
        for (String token : tokens.subList(1, tokens.size())) {
            if (token.startsWith("[")) fixedNames++;
            else {
                List<String> args = ShorthandParser.parseGridFunctionArgumentsCached(token);
                Integer count = ShorthandParser.parseGridInteger(args.get(0));
                if (count != null) fixedNames += count * ShorthandParser.splitGridTokensCached(args.get(1)).size();
            }
        }
        int line = 0;
        for (String token : tokens.subList(1, tokens.size())) {
            List<String> names;
            int count;
            if (token.startsWith("[")) {
                names = List.of(token);
                count = 1;
            } else {
                List<String> args = ShorthandParser.parseGridFunctionArgumentsCached(token);
                names = ShorthandParser.splitGridTokensCached(args.get(1));
                Integer n = ShorthandParser.parseGridInteger(args.get(0));
                count = n == null ? Math.max(0, (span + 1 - fixedNames) / names.size()) : n;
            }
            for (int n = 0; n < count && line <= span; n++)
                for (String group : names) {
                    if (line > span) break;
                    for (String name : ShorthandParser.splitGridTokensCached(group.substring(1, group.length() - 1)))
                        axis.name(name, line);
                    line++;
                }
        }
    }
    private static boolean subgridValue(String raw) {
        List<String> tokens = ShorthandParser.splitGridTokensCached(raw);
        return !tokens.isEmpty() && "subgrid".equalsIgnoreCase(tokens.get(0));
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

    private static GridAxis parseTemplateTracks(String raw, double available, double gap, boolean minimum) {
        GridAxis axis = new GridAxis();
        axis.fallbackSubgrid = subgridValue(raw);
        if (raw == null || !ShorthandParser.isValidGridTrackList(raw, true) || "none".equalsIgnoreCase(raw) || subgridValue(raw))
            return axis;
        List<String> tokens = ShorthandParser.splitGridTokensCached(raw);
        String autoRepeat = null;
        for (String token : tokens) {
            if (token.toLowerCase(Locale.ROOT).startsWith("repeat(")) {
                List<String> args = ShorthandParser.parseGridFunctionArgumentsCached(token);
                if (args.get(0).toLowerCase(Locale.ROOT).startsWith("auto-")) autoRepeat = token;
            }
        }
        int repetitions = 1;
        if (autoRepeat != null && Double.isFinite(available)) {
            GridAxis rest = new GridAxis(), repeated = new GridAxis();
            for (String token : tokens) {
                if (!token.equals(autoRepeat)) appendTrackToken(rest, token, 1, false);
            }
            appendTrackList(repeated, ShorthandParser.parseGridFunctionArgumentsCached(autoRepeat).get(1));
            repetitions = repeatCount(rest, repeated, available, gap, minimum);
        }
        for (String token : tokens) {
            appendTrackToken(axis, token, repetitions, true);
        }
        axis.explicit = axis.tracks.size();
        return axis;
    }

    private static void appendTrackList(GridAxis axis, String raw) {
        for (String token : ShorthandParser.splitGridTokensCached(raw)) {
            appendTrackToken(axis, token, 1, false);
        }
    }

    private static void appendTrackToken(GridAxis axis, String token, int autoCount, boolean preserveFit) {
        if (token.startsWith("[")) {
            for (String name : ShorthandParser.splitGridTokensCached(token.substring(1, token.length() - 1))) {
                axis.name(name, axis.tracks.size());
            }
        } else if (token.toLowerCase(Locale.ROOT).startsWith("repeat(")) {
            List<String> a = ShorthandParser.parseGridFunctionArgumentsCached(token);
            Integer n = ShorthandParser.parseGridInteger(a.get(0));
            int count = n == null ? autoCount : n;
            boolean fit = preserveFit && "auto-fit".equalsIgnoreCase(a.get(0));
            for (int i = 0; i < count && axis.tracks.size() < MAX_TRACKS; i++) {
                int start = axis.tracks.size();
                appendTrackList(axis, a.get(1));
                if (fit) axis.autoFit.set(start, axis.tracks.size());
            }
        } else if (axis.tracks.size() < MAX_TRACKS) axis.tracks.add(parseTrack(token));
    }

    private static GridLine parseLine(String raw) {
        if (raw == null) return new GridLine(false, 0, null, true);
        if (raw.length() > 4096) return parseLineUncached(raw);
        return PARSED_SYNTAX.get().lines.computeIfAbsent(raw, GridSyntax::parseLineUncached);
    }

    private static GridLine parseLineUncached(String raw) {
        boolean span = false;
        int number = 0;
        String name = null;
        for (String token : ShorthandParser.splitGridTokensCached(raw)) {
            if ("auto".equalsIgnoreCase(token)) return new GridLine(false, 0, null, true);
            if ("span".equalsIgnoreCase(token)) span = true;
            else if (ShorthandParser.parseGridInteger(token) != null) number = ShorthandParser.parseGridInteger(token);
            else name = token;
        }
        return new GridLine(span, number == 0 && (name != null || span) ? 1 : number, name, number == 0 && name == null && !span);
    }

}
