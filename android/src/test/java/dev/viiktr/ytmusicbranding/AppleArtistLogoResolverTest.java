package dev.viiktr.ytmusicbranding;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AppleArtistLogoResolverTest {
    private final AppleArtistLogoResolver resolver = new AppleArtistLogoResolver();

    @Test
    void missingHydrationMarkerIsAStableNoLogoResult() throws Exception {
        AppleArtistLogoResolver.Result result =
                resolver.parseArtistPage(42L, "https://music.apple.com/us/artist/42", "<html></html>");

        assertNotNull(result);
        assertEquals("42", result.artistId);
        assertNull(result.logoUrl);
        assertEquals(1f, result.aspectRatio);
    }

    @Test
    void incompleteHydrationScriptIsTreatedAsMalformed() throws Exception {
        AppleArtistLogoResolver.Result result = resolver.parseArtistPage(
                42L,
                "https://music.apple.com/us/artist/42",
                "<script id=\\"serialized-server-data\\">[broken</script>");

        assertNull(result);
    }

    @Test
    void extractsTransparentArtistLogoAndPreservesAspectRatio() throws Exception {
        String payload = "[{\\"artistLogo\\":{\\"dictionary\\":{" +
                "\\"url\\":\\"https://is1-ssl.mzstatic.com/image/{w}x{h}bb.png\\"," +
                "\\"width\\":800,\\"height\\":200}}}]";
        String html = "<html><script id=\\"serialized-server-data\\">" +
                payload + "</script></html>";

        AppleArtistLogoResolver.Result result = resolver.parseArtistPage(
                42L, "https://music.apple.com/us/artist/42", html);

        assertNotNull(result);
        assertEquals("https://is1-ssl.mzstatic.com/image/1200x300bb.png", result.logoUrl);
        assertEquals(4f, result.aspectRatio);
    }
}
