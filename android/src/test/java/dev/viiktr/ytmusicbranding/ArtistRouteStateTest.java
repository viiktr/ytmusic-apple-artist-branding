package dev.viiktr.ytmusicbranding;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ArtistRouteStateTest {
    private final ArtistRouteState state = new ArtistRouteState();

    @Test
    void acceptsOnlyNonEmptyUcArtistBrowseIds() {
        assertTrue(ArtistRouteState.isArtistBrowseId("UCabcdefghijklmnopqrstuv"));
        assertTrue(ArtistRouteState.isArtistBrowseId("  UCabcdefghijklmnopqrstuv  "));
        assertFalse(ArtistRouteState.isArtistBrowseId(null));
        assertFalse(ArtistRouteState.isArtistBrowseId(""));
        assertFalse(ArtistRouteState.isArtistBrowseId("UC"));
        assertFalse(ArtistRouteState.isArtistBrowseId("FEmusic_immersive"));
        assertFalse(ArtistRouteState.isArtistBrowseId("PLabcdefghijklmnopqrstuv"));
    }

    @Test
    void nonArtistPageEventInvalidatesPreviousArtistSnapshot() {
        ArtistRouteState.Snapshot artist = state.onPageChanged("UCabcdefghijklmnopqrstuv");
        assertTrue(artist.isArtistRoute());
        assertTrue(state.isCurrent(artist));

        ArtistRouteState.Snapshot otherPage = state.onPageChanged("FEmusic_home");
        assertFalse(otherPage.isArtistRoute());
        assertFalse(state.isCurrent(artist));
        assertTrue(state.isCurrent(otherPage));
    }

    @Test
    void repeatedArtistRouteEventInvalidatesOlderAsyncWork() {
        ArtistRouteState.Snapshot first = state.onPageChanged("UCabcdefghijklmnopqrstuv");
        ArtistRouteState.Snapshot second = state.onPageChanged("UCabcdefghijklmnopqrstuv");

        assertEquals(first.artistBrowseId, second.artistBrowseId);
        assertNotEquals(first.generation, second.generation);
        assertFalse(state.isCurrent(first));
        assertTrue(state.isCurrent(second));
    }

    @Test
    void clearInvalidatesOutstandingLookup() {
        ArtistRouteState.Snapshot pending = state.onPageChanged("UCabcdefghijklmnopqrstuv");
        ArtistRouteState.Snapshot cleared = state.clear();

        assertFalse(cleared.isArtistRoute());
        assertFalse(state.isCurrent(pending));
        assertTrue(state.isCurrent(cleared));
    }
}
