/*
 * Project overlay for Morphe extensions.
 * Target: YouTube Music 9.47.53.4 (94753240).
 */
package app.morphe.extension.music.patches.appleartistlogo;

/**
 * Minimal route bridge injected into the current-page metadata handler.
 *
 * The visual presenter hook is deliberately a separate next integration step:
 * it must be keyed to this route state and must never infer an artist from a
 * stale browse ID.
 */
@SuppressWarnings("unused")
public final class AppleArtistLogoPatch {
    private static volatile String activeBrowseId;

    private AppleArtistLogoPatch() {
    }

    /** Called at the beginning of each route metadata update. */
    public static void clearActiveBrowseId() {
        activeBrowseId = null;
    }

    /** Called immediately after YTM stores the newly parsed route ID. */
    public static void setActiveBrowseId(String browseId) {
        activeBrowseId = browseId;
    }

    /** True only for a YouTube artist channel browse ID. */
    public static boolean isArtistChannelRoute() {
        String browseId = activeBrowseId;
        return browseId != null && browseId.startsWith("UC") && browseId.length() > 2;
    }

    /** Package-private diagnostic accessor for extension-side tests. */
    static String activeBrowseIdForTests() {
        return activeBrowseId;
    }
}
