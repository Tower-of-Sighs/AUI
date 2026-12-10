package com.sighs.apricityui.resource.async.network;

import com.sighs.apricityui.resource.Image;
import com.sighs.apricityui.resource.ImageFormatSniffer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkContentTypeAndSniffTest {
    private static final String CDN_URL = "https://cdn.example.com/assets/image-without-extension";

    @Test
    void allowsNonStandardCdnContentTypesForImageAndFontSubresources() {
        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                "application/x-www-form-urlencoded", CDN_URL, NetworkAsyncHandler.ResourceKind.IMAGE));
        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                "application/octet-stream", CDN_URL, NetworkAsyncHandler.ResourceKind.IMAGE));
        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                "text/plain; charset=utf-8", CDN_URL, NetworkAsyncHandler.ResourceKind.FONT));
        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                "image/png", CDN_URL, NetworkAsyncHandler.ResourceKind.IMAGE));
        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                null, CDN_URL, NetworkAsyncHandler.ResourceKind.IMAGE));
    }

    @Test
    void rejectsHtmlAndJsonErrorPagesForAssetSubresourcesButAllowsFetch() {
        assertThrows(IOException.class, () -> NetworkAsyncHandler.validateContentType(
                "text/html; charset=utf-8", CDN_URL, NetworkAsyncHandler.ResourceKind.IMAGE));
        assertThrows(IOException.class, () -> NetworkAsyncHandler.validateContentType(
                "application/xhtml+xml", CDN_URL, NetworkAsyncHandler.ResourceKind.FONT));
        assertThrows(IOException.class, () -> NetworkAsyncHandler.validateContentType(
                "application/json", CDN_URL, NetworkAsyncHandler.ResourceKind.IMAGE));
        assertThrows(IOException.class, () -> NetworkAsyncHandler.validateContentType(
                "application/problem+json; charset=utf-8", CDN_URL, NetworkAsyncHandler.ResourceKind.STYLESHEET));

        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                "application/json; charset=utf-8", CDN_URL, NetworkAsyncHandler.ResourceKind.FETCH));
        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                "text/html", CDN_URL, NetworkAsyncHandler.ResourceKind.FETCH));
    }

    @Test
    void sniffsCommonImageMagicBytesAndRejectsHtmlOrJsonErrorPayloads() {
        byte[] pngHeader = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] jpegHeader = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        byte[] gifHeader = "GIF89a".getBytes(StandardCharsets.US_ASCII);
        byte[] webpHeader = "RIFF0000WEBP".getBytes(StandardCharsets.US_ASCII);
        byte[] aniHeader = "RIFF0000ACON".getBytes(StandardCharsets.US_ASCII);
        byte[] svgPayload = "<?xml version=\"1.0\"?><svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1\" height=\"1\"/>"
                .getBytes(StandardCharsets.UTF_8);

        assertTrue(ImageFormatSniffer.isPng(pngHeader));
        assertTrue(ImageFormatSniffer.isJpeg(jpegHeader));
        assertTrue(ImageFormatSniffer.isGif(gifHeader));
        assertTrue(ImageFormatSniffer.isWebp(webpHeader));
        assertTrue(ImageFormatSniffer.isAni(aniHeader));
        assertTrue(ImageFormatSniffer.looksLikeSvg(svgPayload));
        assertFalse(ImageFormatSniffer.looksLikeHtmlOrJsonError(pngHeader));
        assertFalse(ImageFormatSniffer.looksLikeHtmlOrJsonError(svgPayload));

        byte[] htmlError = "<!DOCTYPE html><html><body>404</body></html>".getBytes(StandardCharsets.UTF_8);
        byte[] jsonError = "{\"error\":\"not_found\"}".getBytes(StandardCharsets.UTF_8);
        assertTrue(ImageFormatSniffer.looksLikeHtmlOrJsonError(htmlError));
        assertTrue(ImageFormatSniffer.looksLikeHtmlOrJsonError(jsonError));
        assertNull(Image.decode(CDN_URL, htmlError));
        assertNull(Image.decode(CDN_URL, jsonError));
    }
}
