/*
 * Project overlay for Morphe extensions.
 * Target: YouTube Music 9.47.53.4 (94753240).
 */
package app.morphe.extension.music.patches.appleartistlogo;

import android.view.View;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Route, browse-response and presenter bridge for the Apple artist wordmark feature.
 *
 * The bridge captures the artist-page response object and header binding, but
 * does not yet extract catalogue titles or start an Apple lookup.
 */
@SuppressWarnings("unused")
public final class AppleArtistLogoPatch {
    private static final Object LOCK = new Object();

    private static String activeBrowseId;
    private static long routeGeneration;
    private static BoundHeader lastBoundHeader;
    private static WeakReference<Object> activeBrowseResponse;
    private static String responseBrowseId;
    private static long responseGeneration;
    private static List<String> activeCatalogueTitles = Collections.emptyList();
    private static final ExecutorService CATALOGUE_WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ytm-artist-catalogue");
        thread.setDaemon(true);
        return thread;
    });

    private AppleArtistLogoPatch() {
    }

    /** Called at the beginning of each YTM route metadata update. */
    public static void clearActiveBrowseId() {
        synchronized (LOCK) {
            routeGeneration++;
            activeBrowseId = null;
            lastBoundHeader = null;
            activeBrowseResponse = null;
            responseBrowseId = null;
            responseGeneration = 0L;
            activeCatalogueTitles = Collections.emptyList();
        }
    }

    /** Called immediately after YTM stores the newly parsed route ID. */
    public static void setActiveBrowseId(String browseId) {
        synchronized (LOCK) {
            activeBrowseId = isArtistBrowseId(browseId) ? browseId.trim() : null;
            activeBrowseResponse = null;
            responseBrowseId = null;
            responseGeneration = 0L;
            activeCatalogueTitles = Collections.emptyList();
            // clear+publish are one route event; do not advance generation twice.
        }
    }

    /**
     * Injected after BrowseController copies the parsed response wrapper into
     * BrowseModel.response. In this target version the wrapper is Lwed and its
     * field "a" contains the Lalts browse-response protobuf.
     */
    public static void onBrowseResponseBound(Object responseWrapper) {
        if (responseWrapper == null) return;
        Object response = readObjectField(responseWrapper, "a");
        if (response == null) response = responseWrapper;
        final String browseId;
        final long generation;
        synchronized (LOCK) {
            if (activeBrowseId == null) return;
            browseId = activeBrowseId;
            generation = routeGeneration;
            activeBrowseResponse = new WeakReference<>(response);
            responseBrowseId = browseId;
            responseGeneration = generation;
            activeCatalogueTitles = Collections.emptyList();
        }

        // Protobuf traversal is bounded and runs away from YTM's UI callback.
        CATALOGUE_WORKER.execute(() -> {
            List<String> titles = ArtistCatalogueIntrospector.extract(response);
            if (titles.isEmpty()) return;
            synchronized (LOCK) {
                if (generation == routeGeneration && browseId.equals(activeBrowseId)
                        && browseId.equals(responseBrowseId)
                        && responseGeneration == generation) {
                    activeCatalogueTitles = Collections.unmodifiableList(new ArrayList<>(titles));
                }
            }
        });
    }

    /** Returns a snapshot of extracted track titles for the current artist route. */
    public static List<String> getCurrentCatalogueTitles() {
        synchronized (LOCK) {
            if (activeBrowseId == null || responseGeneration != routeGeneration
                    || !activeBrowseId.equals(responseBrowseId)) return Collections.emptyList();
            return new ArrayList<>(activeCatalogueTitles);
        }
    }

    /** Returns the current artist browse response, or null after navigation. */
    public static Object getCurrentBrowseResponse() {
        synchronized (LOCK) {
            if (activeBrowseResponse == null || activeBrowseId == null
                    || responseGeneration != routeGeneration
                    || !activeBrowseId.equals(responseBrowseId)) return null;
            return activeBrowseResponse.get();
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
