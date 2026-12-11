package dev.viiktr.ytmusicbranding;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AppleArtistLogoResolverTest {
    private final AppleArtistLogoResolver resolver = new AppleArtistLogoResolver();

    @Test
    void missingHydrationMarkerIsRetryable() throws Exception {
        AppleArtistLogoResolver.Result result =
                resolver.parseArtistPage(42L, "https://music.apple.com/us/artist/42", "<html></html>");

        assertNull(result);
    }

    @Test
    void incompleteHydrationScriptIsTreatedAsMalformed() throws Exception {
        AppleArtistLogoResolver.Result result = resolver.parseArtistPage(
                42L,
                "https://music.apple.com/us/artist/42",
                "<script id=\"serialized-server-data\">[broken</script>");

        assertNull(result);
    }

    @Test
    void extractsTransparentArtistLogoAndPreservesAspectRatio() throws Exception {
        String payload = "[{\"artistLogo\":{\"dictionary\":{" +
                "\"url\":\"https://is1-ssl.mzstatic.com/image/{w}x{h}bb.png\"," +
                "\"width\":800,\"height\":200}}}]";
        String html = "<html><script id=\"serialized-server-data\">" +
                payload + "</script></html>";

        AppleArtistLogoResolver.Result result = resolver.parseArtistPage(
                42L, "https://music.apple.com/us/artist/42", html);

        assertNotNull(result);
        assertEquals("https://is1-ssl.mzstatic.com/image/1200x300bb.png", result.logoUrl);
        assertEquals(4f, result.aspectRatio);
    }

    @Test
    void acceptsSingleQuotedHydrationMarkerAndDirectLogoUrl() throws Exception {
        String payload = "{\\\"page\\\":{\\\"artistLogo\\\":{\\\"url\\\":\\\"//is1-ssl.mzstatic.com/image/{w}x{h}bb.png\\\"}}}";
        String html = "<script id='serialized-server-data'>" + payload + "</script>";
        AppleArtistLogoResolver.Result result = resolver.parseArtistPage(
                43L, "https://music.apple.com/us/artist/43", html);
        assertNotNull(result);
        assertEquals("https://is1-ssl.mzstatic.com/image/1200x300bb.png", result.logoUrl);
        assertEquals(4f, result.aspectRatio);
    }

    @Test
    void ignoresUnrelatedUrlsOutsideArtistLogoSubtree() throws Exception {
        String payload = "{\\\"artwork\\\":{\\\"url\\\":\\\"https://example.com/cover.jpg\\\"},"
                + "\\\"artistLogo\\\":{\\\"dictionary\\\":{\\\"src\\\":\\\"https://example.com/logo.png\\\"}}}";
        String html = "<script id=\\\"serialized-server-data\\\">" + payload + "</script>";
        AppleArtistLogoResolver.Result result = resolver.parseArtistPage(
                44L, "https://music.apple.com/us/artist/44", html);
        assertNotNull(result);
        assertEquals("https://example.com/logo.png", result.logoUrl);
    }
}
