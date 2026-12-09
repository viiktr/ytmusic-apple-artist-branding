/*
 * Project overlay for Morphe extensions.
 * Target: YouTube Music 9.47.53.4 (94753240).
 */
package app.morphe.extension.music.patches.appleartistlogo;

import android.view.View;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;

/**
 * Route and presenter bridge for the Apple artist wordmark feature.
 *
 * The bridge deliberately does not start a network lookup yet: artist track
 * catalogue extraction is still being verified. It records only a presenter
 * bound while its UC... page route is current. Every route event advances the
 * generation so future asynchronous logo results can be rejected after nav.
 */
@SuppressWarnings("unused")
public final class AppleArtistLogoPatch {
    private static final Object LOCK = new Object();

    private static String activeBrowseId;
    private static long routeGeneration;
    private static BoundHeader lastBoundHeader;\n    private static WeakReference<Object> activeBrowseResponse;\n    private static String responseBrowseId;\n    private static long responseGeneration;

    private AppleArtistLogoPatch() {
    }

    /** Called at the beginning of each YTM route metadata update. */
    public static void clearActiveBrowseId() {
        synchronized (LOCK) {
            routeGeneration++;
            activeBrowseId = null;
            lastBoundHeader = null;
        }
    }

    /** Called immediately after YTM stores the newly parsed route ID. */
    public static void setActiveBrowseId(String browseId) {
        synchronized (LOCK) {
            activeBrowseId = isArtistBrowseId(browseId) ? browseId.trim() : null;
            // Do not advance generation here: clear+publish are one route event.
        }
    }

    /**
     * Injected after Ljcn.il(...) has finished binding the Lanxw model.
     * Reflection is intentionally defensive because YTM obfuscates its fields.
     */
    public static void onArtistHeaderBound(Object presenter) {
        if (presenter == null) return;

        final String browseId;
        final long generation;
        synchronized (LOCK) {
            browseId = activeBrowseId;
            generation = routeGeneration;
            if (browseId == null) {
                lastBoundHeader = null;
                return;
            }
        }

        View host = readViewField(presenter, "f");
        String artistName = readTextField(presenter, "g");
        if (host == null || artistName == null || artistName.trim().isEmpty()) {
            return;
        }

        synchronized (LOCK) {
            if (generation != routeGeneration || !browseId.equals(activeBrowseId)) {
                return;
            }
            lastBoundHeader = new BoundHeader(
                    browseId,
                    generation,
                    new WeakReference<>(host),
                    artistName.trim()
            );
        }
    }

    /** True only for a YouTube artist channel browse ID. */
    public static boolean isArtistChannelRoute() {
        synchronized (LOCK) {
            return activeBrowseId != null;
        }
    }

    /** Used by the next resolver stage to reject stale presenter work. */
    public static boolean isCurrentBinding(String browseId, long generation, View host) {
        synchronized (LOCK) {
            if (browseId == null || host == null || generation != routeGeneration
                    || !browseId.equals(activeBrowseId) || lastBoundHeader == null) {
                return false;
            }
            return lastBoundHeader.generation == generation
                    && browseId.equals(lastBoundHeader.browseId)
                    && lastBoundHeader.host.get() == host;
        }
    }

    private static boolean isArtistBrowseId(String browseId) {
        if (browseId == null) return false;
        String value = browseId.trim();
        return value.length() > 2 && value.startsWith("UC");
    }

    private static Object readObjectField(Object instance, String fieldName) {
        try {
            Class<?> type = instance.getClass();
            while (type != null) {
                try {
                    Field field = type.getDeclaredField(fieldName);
                    field.setAccessible(true);
                    return field.get(instance);
                } catch (NoSuchFieldException ignored) {
                    type = type.getSuperclass();
                }
            }
        } catch (Throwable ignored) {
            // A changed wrapper layout must disable response capture, not crash YTM.
        }
        return null;
    }

    private static View readViewField(Object presenter, String fieldName) {
        try {
            Class<?> type = presenter.getClass();
            while (type != null) {
                try {
                    Field field = type.getDeclaredField(fieldName);
                    field.setAccessible(true);
                    Object value = field.get(presenter);
                    return value instanceof View ? (View) value : null;
                } catch (NoSuchFieldException ignored) {
                    type = type.getSuperclass();
                }
            }
        } catch (Throwable ignored) {
            // A changed presenter layout must disable the feature, not crash YTM.
        }
        return null;
    }

    private static String readTextField(Object presenter, String fieldName) {
        try {
            Class<?> type = presenter.getClass();
            while (type != null) {
                try {
                    Field field = type.getDeclaredField(fieldName);
                    field.setAccessible(true);
                    Object value = field.get(presenter);
                    return value instanceof TextView ? ((TextView) value).getText().toString() : null;
                } catch (NoSuchFieldException ignored) {
                    type = type.getSuperclass();
                }
            }
        } catch (Throwable ignored) {
            // Safe no-op on a version mismatch.
        }
        return null;
    }

    private static final class BoundHeader {
        final String browseId;
        final long generation;
        final WeakReference<View> host;
        final String artistName;

        BoundHeader(String browseId, long generation, WeakReference<View> host, String artistName) {
            this.browseId = browseId;
            this.generation = generation;
            this.host = host;
            this.artistName = artistName;
        }
    }
}
