package dev.viiktr.ytmusicbranding;

import java.util.Objects;

/**
 * Tracks the active YouTube Music page route.
 *
 * A route event always advances the generation, including non-artist pages.
 * Async logo lookups must capture a Snapshot and call isCurrent(snapshot)
 * before applying a result. This prevents a result started on one page from
 * being applied after navigation to another page.
 */
public final class ArtistRouteState {
    private String activeArtistBrowseId;
    private long generation;

    /**
     * Called for every page-route event, not only artist routes.
     * Non-artist, null, and malformed route identifiers clear artist state.
     */
    public synchronized Snapshot onPageChanged(String browseId) {
        generation++;
        activeArtistBrowseId = isArtistBrowseId(browseId) ? browseId.trim() : null;
        return snapshot();
    }

    /** Explicit invalidation for presenter unbind or host lifecycle teardown. */
    public synchronized Snapshot clear() {
        generation++;
        activeArtistBrowseId = null;
        return snapshot();
    }

    public synchronized Snapshot snapshot() {
        return new Snapshot(activeArtistBrowseId, generation);
    }

    /** True only while no later page event or clear has occurred. */
    public synchronized boolean isCurrent(Snapshot snapshot) {
        return snapshot != null
                && snapshot.generation == generation
                && Objects.equals(snapshot.artistBrowseId, activeArtistBrowseId);
    }

    public static boolean isArtistBrowseId(String browseId) {
        if (browseId == null) return false;
        String value = browseId.trim();
        return value.length() > 2 && value.startsWith("UC");
    }

    public static final class Snapshot {
        public final String artistBrowseId;
        public final long generation;

        private Snapshot(String artistBrowseId, long generation) {
            this.artistBrowseId = artistBrowseId;
            this.generation = generation;
        }

        public boolean isArtistRoute() {
            return artistBrowseId != null;
        }
    }
}
