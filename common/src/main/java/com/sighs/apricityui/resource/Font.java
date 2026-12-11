package com.sighs.apricityui.resource;

import com.sighs.apricityui.ApricityUI;

import java.awt.*;
import java.awt.font.FontRenderContext;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

public class Font {
    private static final float BASE_FONT_SIZE = 48.0f;
    private static final Map<String, java.awt.Font> FONTS = Collections.synchronizedMap(new HashMap<>());
    private static final String DEFAULT_KEY = "default";
    private static final int SINGLE_FAMILY_CACHE_LIMIT = 128;
    private static final int BASE_FONT_CHAIN_CACHE_LIMIT = 64;
    private static final int RUN_PLAN_CACHE_LIMIT = 512;
    private static final Map<String, Optional<java.awt.Font>> SINGLE_FAMILY_CACHE = createLruCache(SINGLE_FAMILY_CACHE_LIMIT);
    private static final Map<String, List<java.awt.Font>> BASE_FONT_CHAIN_CACHE = createLruCache(BASE_FONT_CHAIN_CACHE_LIMIT);
    private static final Map<String, List<java.awt.Font>> SINGLE_FAMILY_CHAIN_CACHE = createLruCache(BASE_FONT_CHAIN_CACHE_LIMIT);
    private static final Map<DerivedFontKey, java.awt.Font> DERIVED_FONT_CACHE = new ConcurrentHashMap<>();
    private static final Map<RunPlanKey, List<FontRun>> RUN_PLAN_CACHE = createLruCache(RUN_PLAN_CACHE_LIMIT);
    private static final int NORMALIZED_CHAIN_CACHE_LIMIT = 1024;
    private static final Map<String, String> NORMALIZED_CHAIN_CACHE = createLruCache(NORMALIZED_CHAIN_CACHE_LIMIT);
    private static final Set<String> UNAVAILABLE_FAMILIES = ConcurrentHashMap.newKeySet();
    private static final AtomicLong METRICS_REVISION = new AtomicLong(1L);
    private static final Map<String, String> GENERIC_FAMILY_MAPPING = Map.ofEntries(
            Map.entry("serif", java.awt.Font.SERIF),
            Map.entry("sans-serif", java.awt.Font.SANS_SERIF),
            Map.entry("monospace", java.awt.Font.MONOSPACED),
            Map.entry("ui-serif", java.awt.Font.SERIF),
            Map.entry("ui-sans-serif", java.awt.Font.SANS_SERIF),
            Map.entry("ui-monospace", java.awt.Font.MONOSPACED),
            Map.entry("ui-rounded", java.awt.Font.SANS_SERIF),
            Map.entry("cursive", java.awt.Font.SANS_SERIF),
            Map.entry("fantasy", java.awt.Font.SANS_SERIF),
            Map.entry("system-ui", java.awt.Font.DIALOG),
            Map.entry("emoji", java.awt.Font.DIALOG),
            Map.entry("math", java.awt.Font.SERIF),
            Map.entry("fangsong", java.awt.Font.SERIF)
    );

    /**
     * 逐码点选字体的复用暂存表。原实现每次 {@code planFontRuns} 都 new 一个
     * {@code HashMap<Integer,Font>}，而打开页面/重排时每行都会调用一次，累计分配可观。
     * 这里以「归一化族链 + 样式 + 度量版本」为失效判据：命中时连逐个字体试
     * {@code canDisplay} 的那轮循环也一并省掉。暂存的是**链内索引**而不是 Font 实例，
     * 因为链内字体是按字号派生的，只有索引能跨字号复用。
     */
    private static final ThreadLocal<CodepointScratch> CODE_POINT_SCRATCH =
            ThreadLocal.withInitial(CodepointScratch::new);

    static {
        // 默认把一个系统字体注册为 fallback
        FONTS.put(DEFAULT_KEY, new java.awt.Font("Microsoft YaHei", java.awt.Font.PLAIN, (int) BASE_FONT_SIZE));
    }

    public static boolean registerFont(String key, InputStream stream) {
        if (key == null || key.isBlank() || stream == null) {
            ApricityUI.LOGGER.warn("[AUI Font] invalid font registration request family={} streamPresent={}", key, stream != null);
            return false;
        }
        try {
            registerDecodedFont(key, decodeBaseFont(stream.readAllBytes()));
            return true;
        } catch (FontFormatException | IOException e) {
            ApricityUI.LOGGER.error("[AUI Font] failed to decode font family={}", key, e);
            return false;
        }
    }

    /**
     * Decodes font bytes into a base-size AWT font without touching any global font state.
     * Safe on a worker thread; the caller publishes the result with
     * {@link #registerDecodedFont(String, java.awt.Font)} on the main thread.
     */
    public static java.awt.Font decodeBaseFont(byte[] bytes) throws FontFormatException, IOException {
        if (bytes == null || bytes.length == 0) throw new FontFormatException("empty font resource");
        java.awt.Font base = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, new ByteArrayInputStream(bytes));
        return base.deriveFont(java.awt.Font.PLAIN, BASE_FONT_SIZE);
    }

    /**
     * Outcome of publishing a decoded font. {@code replaced} is the previous font mapped to the
     * family (null when the family was new), so the caller can drop glyphs built from it instead
     * of clearing the whole cache. {@code changed} is false when the mapping is already identical.
     */
    public record Registration(java.awt.Font replaced, boolean changed) {
        static final Registration UNCHANGED = new Registration(null, false);
    }

    /**
     * Publishes an already decoded font under {@code key}. Must run on the main thread.
     */
    public static Registration registerDecodedFont(String key, java.awt.Font decoded) {
        String cleanKey = cleanFamilyName(key);
        if (cleanKey.isEmpty() || decoded == null) return Registration.UNCHANGED;
        java.awt.Font previous = FONTS.get(cleanKey);
        if (previous == decoded) return new Registration(previous, false);
        registerResolvedFont(cleanKey, decoded);
        return new Registration(previous, true);
    }

    public static boolean registerFont(String key, File fontFile) {
        if (key == null || key.isBlank() || fontFile == null || !fontFile.exists()) {
            ApricityUI.LOGGER.warn("[AUI Font] font file is missing family={} file={}", key, fontFile);
            return false;
        }
        try {
            java.awt.Font base = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, fontFile);
            registerDecodedFont(key, base.deriveFont(java.awt.Font.PLAIN, BASE_FONT_SIZE));
            return true;
        } catch (Exception e) {
            ApricityUI.LOGGER.error("[AUI Font] failed to load font family={} file={}", key, fontFile, e);
            return false;
        }
    }

    public static boolean registerFont(String key, Path path) {
        if (key == null || key.isBlank() || path == null || !Files.exists(path)) {
            ApricityUI.LOGGER.warn("[AUI Font] font path is missing family={} path={}", key, path);
            return false;
        }
        return registerFont(key, path.toFile());
    }

    public static java.awt.Font getBaseFont(String key) {
        if (key == null || key.isBlank()) return FONTS.get(DEFAULT_KEY);
        java.awt.Font font = FONTS.get(key);
        if (font != null) return font;

        String cleanKey = cleanFamilyName(key);
        font = FONTS.get(cleanKey);
        if (font != null) return font;

        font = FONTS.get(toLookupKey(cleanKey));
        return font != null ? font : FONTS.get(DEFAULT_KEY);
    }

    public static boolean isRegistered(String key) {
        String cleanKey = cleanFamilyName(key);
        return !cleanKey.isEmpty() && (FONTS.containsKey(cleanKey) || FONTS.containsKey(toLookupKey(cleanKey)));
    }

    public static java.awt.Font resolveBaseFont(String rawFamilyChain) {
        List<java.awt.Font> chain = resolveBaseFontChain(rawFamilyChain);
        return chain.isEmpty() ? FONTS.get(DEFAULT_KEY) : chain.get(0);
    }

    public static List<java.awt.Font> resolveBaseFontChain(String rawFamilyChain) {
        String cacheKey = normalizeFamilyChain(rawFamilyChain);
        List<java.awt.Font> cached = BASE_FONT_CHAIN_CACHE.get(cacheKey);
        if (cached != null) return cached;

        ArrayList<java.awt.Font> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String family : parseFontFamilies(rawFamilyChain)) {
            for (java.awt.Font font : resolveSingleFamilyChain(family)) {
                if (font == null) continue;
                String key = font.getFontName(Locale.ROOT) + "|" + font.getFamily(Locale.ROOT);
                if (seen.add(key)) {
                    result.add(font);
                }
            }
        }

        java.awt.Font fallback = FONTS.get(DEFAULT_KEY);
        if (fallback != null) {
            String key = fallback.getFontName(Locale.ROOT) + "|" + fallback.getFamily(Locale.ROOT);
            if (seen.add(key)) {
                result.add(fallback);
            }
        }
        // 符号/表情字形兜底：声明字体链（含默认字体）通常没有 U+2190-21FF、U+2700-27BF 这类
        // 符号——ore 主题的 ↻ / ✎ 就是，浏览器会走系统级字体回退，这里显式把系统符号字体挂到
        // 链尾。字形按链顺序取第一个命中的字体，所以只在前面都没有该字形时才生效。
        addInstalledFont(result, "Segoe UI Symbol");
        addInstalledFont(result, "Segoe UI Emoji");
        List<java.awt.Font> immutable = List.copyOf(result);
        BASE_FONT_CHAIN_CACHE.put(cacheKey, immutable);
        return immutable;
    }

    public static List<FontRun> planFontRuns(String rawFamilyChain, int fontStyle, float size, String content) {
        if (content == null || content.isEmpty()) return List.of();
        RunPlanKey cacheKey = new RunPlanKey(normalizeFamilyChain(rawFamilyChain), fontStyle, Float.floatToIntBits(size), content);
        List<FontRun> cached = RUN_PLAN_CACHE.get(cacheKey);
        if (cached != null) return cached;

        List<java.awt.Font> baseFonts = resolveBaseFontChain(rawFamilyChain);
        if (baseFonts.isEmpty()) return List.of();

        ArrayList<java.awt.Font> fonts = new ArrayList<>(baseFonts.size());
        for (java.awt.Font font : baseFonts) {
            fonts.add(deriveCachedFont(font, fontStyle, size));
        }

        ArrayList<FontRun> runs = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        java.awt.Font currentFont = null;
        String chainKey = cacheKey.familyChain();
        long revision = METRICS_REVISION.get();
        CodepointScratch scratch = CODE_POINT_SCRATCH.get();
        if (!scratch.matches(chainKey, fontStyle, revision)) {
            scratch.fontIndexByCodePoint.clear();
            scratch.chainKey = chainKey;
            scratch.styleBits = fontStyle;
            scratch.revision = revision;
        }

        for (int i = 0; i < content.length(); ) {
            int cp = content.codePointAt(i);
            Integer cachedIndex = scratch.fontIndexByCodePoint.get(cp);
            if (cachedIndex == null || cachedIndex >= fonts.size()) {
                // 与 pickDisplayFont 同语义：取第一个能显示的字体，都不能显示时用链尾兜底。
                int index = fonts.size() - 1;
                for (int candidate = 0; candidate < fonts.size(); candidate++) {
                    java.awt.Font candidateFont = fonts.get(candidate);
                    if (candidateFont != null && candidateFont.canDisplay(cp)) {
                        index = candidate;
                        break;
                    }
                }
                cachedIndex = index;
                scratch.fontIndexByCodePoint.put(cp, cachedIndex);
            }
            java.awt.Font font = fonts.get(cachedIndex);
            String glyph = new String(Character.toChars(cp));

            if (currentFont != null && currentFont.equals(font)) {
                current.append(glyph);
            } else {
                if (currentFont != null && current.length() > 0) {
                    runs.add(new FontRun(currentFont, current.toString()));
                }
                current.setLength(0);
                current.append(glyph);
                currentFont = font;
            }
            i += Character.charCount(cp);
        }

        if (currentFont != null && current.length() > 0) {
            runs.add(new FontRun(currentFont, current.toString()));
        }
        List<FontRun> immutable = List.copyOf(runs);
        RUN_PLAN_CACHE.put(cacheKey, immutable);
        return immutable;
    }

    public static List<String> parseFontFamilies(String raw) {
        if (raw == null || raw.isBlank()) return List.of();

        ArrayList<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else {
                    current.append(c);
                }
                continue;
            }

            if (c == '\'' || c == '"') {
                quote = c;
                continue;
            }
            if (c == ',') {
                appendFamily(result, current);
                current.setLength(0);
                continue;
            }
            current.append(c);
        }
        appendFamily(result, current);
        return result;
    }

    public static float getBaseFontSize() {
        return BASE_FONT_SIZE;
    }

    public static long getMetricsRevision() {
        return METRICS_REVISION.get();
    }

    public static void clear() {
        FONTS.clear();
        UNAVAILABLE_FAMILIES.clear();
        clearResolutionCaches();
        FONTS.put(DEFAULT_KEY, new java.awt.Font("Microsoft YaHei", java.awt.Font.PLAIN, (int) BASE_FONT_SIZE));
        METRICS_REVISION.incrementAndGet();
    }

    /**
     * Clears reload-sensitive font caches while keeping already registered web fonts available
     * until the asynchronous stylesheet font loads finish.
     */
    public static void prepareReload() {
        UNAVAILABLE_FAMILIES.clear();
        clearResolutionCaches();
        if (!FONTS.containsKey(DEFAULT_KEY)) {
            FONTS.put(DEFAULT_KEY, new java.awt.Font("Microsoft YaHei", java.awt.Font.PLAIN, (int) BASE_FONT_SIZE));
        }
        METRICS_REVISION.incrementAndGet();
    }

    private static java.awt.Font resolveSingleFamily(String family) {
        if (family == null || family.isBlank()) return null;

        String cleanFamily = cleanFamilyName(family);
        Optional<java.awt.Font> cached = SINGLE_FAMILY_CACHE.get(cleanFamily);
        if (cached != null) return cached.orElse(null);

        java.awt.Font alias = resolveKnownWebFontAlias(cleanFamily);
        if (alias != null) {
            SINGLE_FAMILY_CACHE.put(cleanFamily, Optional.of(alias));
            return alias;
        }

        java.awt.Font registered = FONTS.get(cleanFamily);
        if (registered == null) {
            registered = FONTS.get(toLookupKey(cleanFamily));
        }
        if (registered != null) {
            SINGLE_FAMILY_CACHE.put(cleanFamily, Optional.of(registered));
            return registered;
        }

        java.awt.Font genericResolved = resolveGenericFamily(cleanFamily);
        if (genericResolved != null) {
            SINGLE_FAMILY_CACHE.put(cleanFamily, Optional.of(genericResolved));
            return genericResolved;
        }

        String genericMapped = GENERIC_FAMILY_MAPPING.get(cleanFamily.toLowerCase(Locale.ROOT));
        if (genericMapped != null) {
            java.awt.Font resolved = new java.awt.Font(genericMapped, java.awt.Font.PLAIN, (int) BASE_FONT_SIZE);
            SINGLE_FAMILY_CACHE.put(cleanFamily, Optional.of(resolved));
            return resolved;
        }

        java.awt.Font systemFont = new java.awt.Font(cleanFamily, java.awt.Font.PLAIN, (int) BASE_FONT_SIZE);
        if (!java.awt.Font.DIALOG.equalsIgnoreCase(systemFont.getFamily(Locale.ROOT))
                || isDialogFamily(cleanFamily)) {
            SINGLE_FAMILY_CACHE.put(cleanFamily, Optional.of(systemFont));
            return systemFont;
        }
        SINGLE_FAMILY_CACHE.put(cleanFamily, Optional.empty());
        if (UNAVAILABLE_FAMILIES.add(cleanFamily)) {
            ApricityUI.LOGGER.warn("[AUI Font] font family unavailable, using fallback family={}", cleanFamily);
        }
        return null;
    }

    private static java.awt.Font resolveKnownWebFontAlias(String family) {
        String normalized = cleanFamilyName(family).toLowerCase(Locale.ROOT);
        if ("chakra petch".equals(normalized)) {
            return resolveInstalledFont("Chakra Petch");
        }
        if ("rajdhani".equals(normalized)) {
            return resolveInstalledFont("Rajdhani");
        }
        return null;
    }

    private static List<java.awt.Font> resolveSingleFamilyChain(String family) {
        if (family == null || family.isBlank()) return List.of();

        String cleanFamily = cleanFamilyName(family);
        List<java.awt.Font> cached = SINGLE_FAMILY_CHAIN_CACHE.get(cleanFamily);
        if (cached != null) return cached;

        java.awt.Font primary = resolveSingleFamily(cleanFamily);
        if (primary == null) {
            SINGLE_FAMILY_CHAIN_CACHE.put(cleanFamily, List.of());
            return List.of();
        }

        ArrayList<java.awt.Font> chain = new ArrayList<>();
        chain.add(primary);

        if (isSansGeneric(cleanFamily)) {
            addInstalledFont(chain, "Noto Sans SC");
            addInstalledFont(chain, "Segoe UI Symbol");
            addInstalledFont(chain, "Segoe UI Emoji");
        }

        List<java.awt.Font> immutable = List.copyOf(chain);
        SINGLE_FAMILY_CHAIN_CACHE.put(cleanFamily, immutable);
        return immutable;
    }

    public static double measureFontRuns(List<FontRun> runs,
                                         Function<java.awt.Font, FontMetrics> metricsProvider,
                                         double letterSpacing,
                                         boolean includeTrailingSpacing) {
        if (runs == null || runs.isEmpty() || metricsProvider == null) return 0;

        double width = 0;
        int glyphCount = 0;
        boolean spaced = Math.abs(letterSpacing) > 1e-6;
        for (FontRun run : runs) {
            if (run == null || run.font() == null || run.text() == null || run.text().isEmpty()) continue;
            FontMetrics metrics = metricsProvider.apply(run.font());
            if (metrics == null) continue;

            if (!spaced) {
                width += metrics.stringWidth(run.text());
                continue;
            }

            for (int offset = 0; offset < run.text().length(); ) {
                int codePoint = run.text().codePointAt(offset);
                width += metrics.stringWidth(new String(Character.toChars(codePoint)));
                glyphCount++;
                offset += Character.charCount(codePoint);
            }
        }

        if (spaced && glyphCount > 0) {
            int spacingCount = includeTrailingSpacing ? glyphCount : glyphCount - 1;
            width += letterSpacing * Math.max(0, spacingCount);
        }
        return Math.max(0, width);
    }

    /**
     * Measures web-font advances with the fractional metrics used by browsers.
     */
    public static double measureFontRuns(List<FontRun> runs,
                                         FontRenderContext renderContext,
                                         double letterSpacing,
                                         boolean includeTrailingSpacing) {
        if (runs == null || runs.isEmpty() || renderContext == null) return 0;

        double width = 0;
        int glyphCount = 0;
        boolean spaced = Math.abs(letterSpacing) > 1e-6;
        for (FontRun run : runs) {
            if (run == null || run.font() == null || run.text() == null || run.text().isEmpty()) continue;
            if (!spaced) {
                width += run.font().getStringBounds(run.text(), renderContext).getWidth();
                continue;
            }
            for (int offset = 0; offset < run.text().length(); ) {
                int codePoint = run.text().codePointAt(offset);
                String glyph = new String(Character.toChars(codePoint));
                width += run.font().getStringBounds(glyph, renderContext).getWidth();
                glyphCount++;
                offset += Character.charCount(codePoint);
            }
        }
        if (spaced && glyphCount > 0) {
            int spacingCount = includeTrailingSpacing ? glyphCount : glyphCount - 1;
            width += letterSpacing * Math.max(0, spacingCount);
        }
        return Math.max(0, width);
    }

    private static java.awt.Font resolveGenericFamily(String family) {
        String normalized = cleanFamilyName(family).toLowerCase(Locale.ROOT);
        if (!isSansGeneric(normalized)) {
            return null;
        }

        java.awt.Font browserSans = resolveInstalledFont("Sans Serif Collection");
        if (browserSans != null) return browserSans;

        java.awt.Font arial = resolveInstalledFont("Arial");
        if (arial != null) return arial;

        return new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, (int) BASE_FONT_SIZE);
    }

    private static boolean isSansGeneric(String family) {
        String normalized = cleanFamilyName(family).toLowerCase(Locale.ROOT);
        return normalized.equals("sans-serif")
                || normalized.equals("ui-sans-serif")
                || normalized.equals("ui-rounded")
                || normalized.equals("cursive")
                || normalized.equals("fantasy");
    }

    private static java.awt.Font resolveInstalledFont(String family) {
        if (family == null || family.isBlank()) return null;
        java.awt.Font font = new java.awt.Font(family, java.awt.Font.PLAIN, (int) BASE_FONT_SIZE);
        return java.awt.Font.DIALOG.equalsIgnoreCase(font.getFamily(Locale.ROOT)) ? null : font;
    }

    private static void addInstalledFont(List<java.awt.Font> fonts, String family) {
        java.awt.Font font = resolveInstalledFont(family);
        if (font == null) return;
        String key = font.getFontName(Locale.ROOT) + "|" + font.getFamily(Locale.ROOT);
        for (java.awt.Font existing : fonts) {
            if (existing == null) continue;
            String existingKey = existing.getFontName(Locale.ROOT) + "|" + existing.getFamily(Locale.ROOT);
            if (existingKey.equals(key)) return;
        }
        fonts.add(font);
    }

    private static void registerResolvedFont(String key, java.awt.Font derived) {
        String cleanKey = cleanFamilyName(key);
        if (cleanKey.isEmpty() || derived == null) return;
        FONTS.put(cleanKey, derived);
        FONTS.put(toLookupKey(cleanKey), derived);
        clearResolutionCaches();
        METRICS_REVISION.incrementAndGet();
    }

    private static boolean isDialogFamily(String family) {
        String normalized = cleanFamilyName(family).toLowerCase(Locale.ROOT);
        return normalized.equals("dialog") || normalized.equals("dialoginput");
    }

    private static void appendFamily(List<String> result, StringBuilder current) {
        String family = cleanFamilyName(current == null ? null : current.toString());
        if (!family.isEmpty()) result.add(family);
    }

    private static String cleanFamilyName(String key) {
        if (key == null) return "";
        String clean = key.trim();
        if (clean.length() >= 2) {
            char first = clean.charAt(0);
            char last = clean.charAt(clean.length() - 1);
            if ((first == '\'' && last == '\'') || (first == '"' && last == '"')) {
                clean = clean.substring(1, clean.length() - 1).trim();
            }
        }
        return clean.replace("\"", "").replace("'", "").trim();
    }

    private static String toLookupKey(String family) {
        return cleanFamilyName(family).toLowerCase(Locale.ROOT);
    }

    private static java.awt.Font deriveCachedFont(java.awt.Font font, int fontStyle, float size) {
        if (font == null) return null;
        DerivedFontKey key = new DerivedFontKey(font, fontStyle, Float.floatToIntBits(size));
        return DERIVED_FONT_CACHE.computeIfAbsent(key, unused -> font.deriveFont(fontStyle, size));
    }

    private static void clearResolutionCaches() {
        SINGLE_FAMILY_CACHE.clear();
        SINGLE_FAMILY_CHAIN_CACHE.clear();
        BASE_FONT_CHAIN_CACHE.clear();
        DERIVED_FONT_CACHE.clear();
        RUN_PLAN_CACHE.clear();
    }

    private static String normalizeFamilyChain(String rawFamilyChain) {
        if (rawFamilyChain == null) return "";
        // 归一化是 planFontRuns/resolveBaseFontChain 每次调用算 key 的必经之路，
        // 其中的 parseFontFamilies（StringBuilder+逐 family 清洗）在逐帧测量路径上
        // 累计了几十 MB 分配。输入是样式表里的稳定字符串集合，缓存之。
        String cached = NORMALIZED_CHAIN_CACHE.get(rawFamilyChain);
        if (cached != null) return cached;
        List<String> families = parseFontFamilies(rawFamilyChain);
        String normalized = families.isEmpty() ? "" : String.join(",", families);
        NORMALIZED_CHAIN_CACHE.put(rawFamilyChain, normalized);
        return normalized;
    }

    private static <K, V> Map<K, V> createLruCache(int maxSize) {
        return Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > maxSize;
            }
        });
    }

    private static final class CodepointScratch {
        final HashMap<Integer, Integer> fontIndexByCodePoint = new HashMap<>();
        String chainKey;
        int styleBits;
        long revision = Long.MIN_VALUE;

        boolean matches(String chainKey, int styleBits, long revision) {
            return this.revision == revision
                    && this.styleBits == styleBits
                    && Objects.equals(this.chainKey, chainKey);
        }
    }

    public record FontRun(java.awt.Font font, String text) {
    }

    private record DerivedFontKey(java.awt.Font base, int style, int sizeBits) {
        @Override
        public boolean equals(Object other) {
            return other instanceof DerivedFontKey key && base == key.base
                    && style == key.style && sizeBits == key.sizeBits;
        }

        @Override
        public int hashCode() {
            return 31 * (31 * System.identityHashCode(base) + style) + sizeBits;
        }
    }

    private record RunPlanKey(String familyChain, int style, int sizeBits, String content) {
    }
}
