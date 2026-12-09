package dev.viiktr.ytmusicbranding;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ActiveArtistRouteTest {
    @Test
    void acceptsOnlyNonEmptyUcChannelIds() {
        ActiveArtistRoute route = new ActiveArtistRoute();

        route.publishBrowseId("UCabcdefghijklmnopqrstuv");
        assertTrue(route.isArtistChannelRoute());

        route.publishBrowseId("FEmusic_immersive");
        assertFalse(route.isArtistChannelRoute());

        route.publishBrowseId("UC");
        assertFalse(route.isArtistChannelRoute());

        route.publishBrowseId(null);
        assertFalse(route.isArtistChannelRoute());
    }

    @Test
    void beginningANewRouteUpdateInvalidatesThePreviousArtist() {
        ActiveArtistRoute route = new ActiveArtistRoute();
        route.publishBrowseId("UCabcdefghijklmnopqrstuv");
        assertTrue(route.isArtistChannelRoute());

        route.beginRouteUpdate();

        assertNull(route.currentBrowseId());
        assertFalse(route.isArtistChannelRoute());
    }
}
