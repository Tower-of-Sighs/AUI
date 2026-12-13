package com.sighs.apricityui.resource.async.network;

import com.sighs.apricityui.resource.Image;
import com.sighs.apricityui.resource.ImageFormatSniffer;
import com.sighs.apricityui.resource.async.network.NetworkAsyncHandler.ResourceKind;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkContentTypeAndSniffTest {
    private static final String CDN_URL = "https://cdn.example.com/assets/image-without-extension";

    @Test
    void allowsNonStandardCdnContentTypesForAssets() {
        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                "application/x-www-form-urlencoded", CDN_URL, ResourceKind.ASSET));
        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                "application/octet-stream", CDN_URL, ResourceKind.ASSET));
        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                "text/plain; charset=utf-8", CDN_URL, ResourceKind.ASSET));
        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                "image/png", CDN_URL, ResourceKind.ASSET));
        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                null, CDN_URL, ResourceKind.ASSET));
    }

    @Test
    void rejectsHtmlAndJsonErrorPagesForAssetsButAllowsFetch() {
        assertThrows(IOException.class, () -> NetworkAsyncHandler.validateContentType(
                "text/html; charset=utf-8", CDN_URL, ResourceKind.ASSET));
        assertThrows(IOException.class, () -> NetworkAsyncHandler.validateContentType(
                "application/xhtml+xml", CDN_URL, ResourceKind.ASSET));
        assertThrows(IOException.class, () -> NetworkAsyncHandler.validateContentType(
                "application/json", CDN_URL, ResourceKind.ASSET));
        assertThrows(IOException.class, () -> NetworkAsyncHandler.validateContentType(
                "application/problem+json; charset=utf-8", CDN_URL, ResourceKind.ASSET));

        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                "application/json; charset=utf-8", CDN_URL, ResourceKind.FETCH));
        assertDoesNotThrow(() -> NetworkAsyncHandler.validateContentType(
                "text/html", CDN_URL, ResourceKind.FETCH));
    }

    @Test
    void fetchCacheDoesNotBypassAssetMimeValidationForSameUrl() throws Exception {
        String jsonUrl = "https://cdn.example.com/api/theme.json";
        byte[] jsonPayload = "{\"color\":\"#fff\"}".getBytes(StandardCharsets.UTF_8);
        NetworkAsyncHandler.RemoteDownload jsonEndpoint = (url, kind) -> {
            NetworkAsyncHandler.validateContentType("application/json; charset=utf-8", url, kind);
            return jsonPayload;
        };

        NetworkAsyncHandler.INSTANCE.clearAndBumpGeneration();
        try {
            assertThrows(IOException.class, () ->
                    NetworkAsyncHandler.INSTANCE.fetchBytes(jsonUrl, ResourceKind.ASSET, jsonEndpoint));

            byte[] fetched = NetworkAsyncHandler.INSTANCE.fetchBytes(jsonUrl, ResourceKind.FETCH, jsonEndpoint);
            assertArrayEquals(jsonPayload, fetched);

            assertThrows(IOException.class, () ->
                    NetworkAsyncHandler.INSTANCE.fetchBytes(jsonUrl, ResourceKind.ASSET, jsonEndpoint),
                    "ASSET load must still reject a JSON URL after FETCH cached the same URL");
            assertNotEquals(
                    NetworkAsyncHandler.diskCacheKey(jsonUrl, ResourceKind.ASSET),
                    NetworkAsyncHandler.diskCacheKey(jsonUrl, ResourceKind.FETCH),
                    "ASSET and FETCH disk cache keys must remain isolated");
        } finally {
            NetworkAsyncHandler.INSTANCE.clearAndBumpGeneration();
        }
    }

    @Test
    void sniffsDispatchFormatsAndRejectsHtmlOrJsonErrorPayloads() {
        byte[] gifHeader = "GIF89a".getBytes(StandardCharsets.US_ASCII);
        byte[] aniHeader = "RIFF0000ACON".getBytes(StandardCharsets.US_ASCII);
        byte[] svgPayload = "<?xml version=\"1.0\"?><svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1\" height=\"1\"/>"
                .getBytes(StandardCharsets.UTF_8);
        byte[] pngHeader = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};

        assertTrue(ImageFormatSniffer.isGif(gifHeader));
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
