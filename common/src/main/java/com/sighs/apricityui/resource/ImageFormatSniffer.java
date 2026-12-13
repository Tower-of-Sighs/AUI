package com.sighs.apricityui.resource;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Magic-byte sniffers for image format dispatch and HTML/JSON error responses.
 */
public final class ImageFormatSniffer {
    private static final int TEXT_SNIFF_PREFIX_BYTES = 512;

    public static boolean isGif(byte[] data) {
        return data != null
                && data.length >= 6
                && data[0] == 'G'
                && data[1] == 'I'
                && data[2] == 'F'
                && data[3] == '8'
                && (data[4] == '7' || data[4] == '9')
                && data[5] == 'a';
    }

    public static boolean isAni(byte[] data) {
        return data != null
                && data.length >= 12
                && data[0] == 'R'
                && data[1] == 'I'
                && data[2] == 'F'
                && data[3] == 'F'
                && data[8] == 'A'
                && data[9] == 'C'
                && data[10] == 'O'
                && data[11] == 'N';
    }

    public static boolean looksLikeSvg(byte[] data) {
        String prefix = trimmedLowerAsciiPrefix(data);
        if (prefix.isEmpty()) return false;
        if (prefix.startsWith("<svg")) return true;
        return (prefix.startsWith("<?xml") || prefix.startsWith("<!--") || prefix.startsWith("<!doctype svg"))
                && prefix.contains("<svg");
    }

    public static boolean looksLikeHtmlOrJsonError(byte[] data) {
        if (data == null || data.length == 0 || looksLikeSvg(data)) return false;
        String prefix = trimmedLowerAsciiPrefix(data);
        if (prefix.isEmpty()) return false;
        if (prefix.startsWith("<!doctype html")
                || prefix.startsWith("<html")
                || prefix.startsWith("<head")
                || prefix.startsWith("<body")) {
            return true;
        }
        return (prefix.startsWith("{") || prefix.startsWith("[")) && looksLikeJsonObjectOrArray(prefix);
    }

    private static boolean looksLikeJsonObjectOrArray(String prefix) {
        int i = 1;
        while (i < prefix.length() && Character.isWhitespace(prefix.charAt(i))) i++;
        if (i >= prefix.length()) return false;
        char next = prefix.charAt(i);
        return next == '"' || next == '{' || next == '[' || next == '}' || next == ']'
                || next == '-' || Character.isDigit(next)
                || prefix.startsWith("true", i)
                || prefix.startsWith("false", i)
                || prefix.startsWith("null", i);
    }

    private static String trimmedLowerAsciiPrefix(byte[] data) {
        if (data == null || data.length == 0) return "";
        int offset = 0;
        if (data.length >= 3
                && (data[0] & 0xFF) == 0xEF
                && (data[1] & 0xFF) == 0xBB
                && (data[2] & 0xFF) == 0xBF) {
            offset = 3;
        }
        int len = Math.min(data.length - offset, TEXT_SNIFF_PREFIX_BYTES);
        if (len <= 0) return "";
        return new String(data, offset, len, StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
    }
}
