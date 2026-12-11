/*
 * Project overlay for Morphe extensions.
 * Target app version: YouTube Music 9.47.53 (version code 94753240).
 */
package app.morphe.extension.music.patches.appleartistlogo;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;
import android.widget.TextView;

import app.morphe.extension.shared.settings.Setting;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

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
 * Captures the active artist route, extracts catalogue evidence, resolves a
 * verified Apple artist wordmark, and overlays it on the existing title view.
 */
@SuppressWarnings("unused")
public final class AppleArtistLogoPatch {
    private static final String TAG = "AppleArtistLogo";
    private static final String ENABLED_KEY = "morphe_apple_artist_logos_enabled";
    private static final String STATUS_KEY = "morphe_apple_artist_logo_status";
    private static final Object LOCK = new Object();

    /*
     * SharedPreferences keeps listeners weakly, so retain this listener in a
     * static field. Register lazily from the first route callback, after the
     * extension has been loaded by Morphe.
     */
    private static boolean settingListenerRegistered;
    private static final SharedPreferences.OnSharedPreferenceChangeListener SETTING_LISTENER =
            (preferences, key) -> {
                if (key == null || ENABLED_KEY.equals(key)) {
                    onSettingChanged(preferences.getBoolean(ENABLED_KEY, true));
                }
            };

    private static void setDiagnosticStatus(String status) {
        try {
            Setting.preferences.preferences.edit().putString(STATUS_KEY, status).apply();
        } catch (Throwable error) {
            Log.w(TAG, "could not update artist-logo status", error);
        }
    }

    private static boolean isArtistLogosEnabled() {
        try {
            return Setting.preferences.preferences.getBoolean(ENABLED_KEY, true);
        } catch (Throwable error) {
            Log.w(TAG, "could not read artist-logo preference; using enabled default", error);
            return true;
        }
    }

    private static synchronized void ensureSettingListenerRegistered() {
        if (settingListenerRegistered) return;
        try {
            Setting.preferences.preferences.registerOnSharedPreferenceChangeListener(SETTING_LISTENER);
            settingListenerRegistered = true;
            Log.i(TAG, "artist-logo setting listener registered");
        } catch (Throwable error) {
            Log.e(TAG, "could not register artist-logo setting listener", error);
        }
    }

    private static String activeBrowseId;
    private static long routeGeneration;
    private static BoundHeader lastBoundHeader;
    private static WeakReference<Object> activeBrowseResponse;
    private static String responseBrowseId;
    private static long responseGeneration;
    private static long responseSequence;
    // YTM can bind browse data/header before the route ID is published.
    // Keep only callbacks observed after route-clear and replay them at route-set.
    private static WeakReference<Object> pendingBrowseResponse;
    private static WeakReference<Object> pendingArtistPresenter;
    private static List<String> activeCatalogueTitles = Collections.emptyList();
    // Prevent an early presenter bind from resolving before track-title evidence arrives.
    private static boolean catalogueExtractionPending;
    private static long lookupGeneration = -1L;
    private static WeakReference<ImageView> activeLogoView;
    private static WeakReference<TextView> activeLogoTitle;
    private static WeakReference<ViewGroup> activeLogoParent;
    private static final AppleArtistLogoResolver LOGO_RESOLVER = new AppleArtistLogoResolver();
    private static final ExecutorService LOGO_WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ytm-apple-artist-logo");
        thread.setDaemon(true);
        return thread;
    });
    private static final ExecutorService CATALOGUE_WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ytm-artist-catalogue");
        thread.setDaemon(true);
        return thread;
    });

    private AppleArtistLogoPatch() {
    }

    /*
     * Injected callbacks run inside YouTube Music's own methods. Keep an
     * unexpected extension-side failure from escaping into YTM and crashing
     * its route or presenter lifecycle.
     */
    public static void safeClearActiveBrowseId() {
        Log.w(TAG, "DIAG callback=route-clear");
        ensureSettingListenerRegistered();
        try { clearActiveBrowseId(); } catch (Throwable error) { Log.e(TAG, "route-clear callback failed", error); }
    }

    public static void safeSetActiveBrowseId(String browseId) {
        Log.w(TAG, "DIAG callback=route-set browseId=" + browseId);
        ensureSettingListenerRegistered();
        try { setActiveBrowseId(browseId); } catch (Throwable error) { Log.e(TAG, "route callback failed", error); }
    }

    /** Diagnostic entry hook: identifies the actual factory instance and its dispatch state. */
    public static void safeTraceArtistFactoryEntered(Object factory, Object container) {
        try {
            StringBuilder state = new StringBuilder();
            if (factory != null) {
                Class<?> type = factory.getClass();
                while (type != null && type != Object.class && state.length() < 700) {
                    for (Field field : type.getDeclaredFields()) {
                        if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
                        try {
                            field.setAccessible(true);
                            Object value = field.get(factory);
                            String rendered;
                            if (value == null || value instanceof Number || value instanceof Boolean
                                    || value instanceof Character || value instanceof String
                                    || value instanceof Enum<?> || value instanceof Class<?>) {
                                rendered = String.valueOf(value);
                            } else {
                                rendered = value.getClass().getName();
                            }
                            if (state.length() > 0) state.append(",");
                            state.append(field.getName()).append("=").append(rendered);
                            if (state.length() >= 700) break;
                        } catch (Throwable ignored) {
                            if (state.length() > 0) state.append(",");
                            state.append(field.getName()).append("=<inaccessible>");
                        }
                    }
                    type = type.getSuperclass();
                }
            }
            Log.w(TAG, "DIAG callback=artist-factory-enter class="
                    + (factory == null ? "null" : factory.getClass().getName())
                    + " container="
                    + (container == null ? "null" : container.getClass().getName())
                    + " state=[" + state + "]");
        } catch (Throwable error) {
            Log.e(TAG, "artist factory entry trace failed", error);
        }
    }

    /** Logs each Ljbq instance and its constructor switch key. */
    public static void safeTraceFactoryRegistration(Class<?> modelClass, Object factory) {
        try {
            Object key = factory == null ? null : readObjectField(factory, "$cid");
            Log.w(TAG, "DIAG callback=factory-registration model="
                    + (modelClass == null ? "null" : modelClass.getName())
                    + " factory=" + (factory == null ? "null" : factory.getClass().getName())
                    + " cid=" + key);
        } catch (Throwable error) {
            Log.e(TAG, "factory registration trace failed", error);
        }
    }

    public static void safeTraceArtistFactoryConstructed(Object factory) {
        try {
            Object key = factory == null ? null : readObjectField(factory, "$cid");
            Log.w(TAG, "DIAG callback=artist-factory-created class="
                    + (factory == null ? "null" : factory.getClass().getName())
                    + " cid=" + key);
        } catch (Throwable error) {
            Log.e(TAG, "artist factory construction trace failed", error);
        }
    }

    /** Diagnostic factory exit hook: identifies the presenter selected by YTM. */
    public static void safeTraceArtistFactoryReturned(Object presenter) {
        try {
            Log.w(TAG, "DIAG callback=artist-factory-return class="
                    + (presenter == null ? "null" : presenter.getClass().getName()));
        } catch (Throwable error) {
            Log.e(TAG, "artist factory return trace failed", error);
        }
    }

    /** Diagnostic route getter hook; does not mutate route state. */
    public static void safeTraceActiveBrowseIdRead(String browseId) {
        try {
            Log.w(TAG, "DIAG callback=route-getter-read browseId=" + browseId);
        } catch (Throwable error) {
            Log.e(TAG, "route getter trace failed", error);
        }
    }

    /** Diagnostic exit hook: reports the object returned by each synthetic apply() branch. */
    public static void safeTraceBrowseCallbackReturned(Object result) {
        try {
            Log.w(TAG, "DIAG callback=browse-dispatch-return class="
                    + (result == null ? "null" : result.getClass().getName()));
        } catch (Throwable error) {
            Log.e(TAG, "browse-dispatch return trace failed", error);
        }
    }

    /** Diagnostic entry hook: identifies which synthetic apply() branch YTM executes. */
    public static void safeTraceBrowseCallbackEntered(Object callback) {
        try {
            Object dispatchId = callback == null ? null : readObjectField(callback, "$cid");
            Log.w(TAG, "DIAG callback=browse-dispatch-enter class="
                    + (callback == null ? "null" : callback.getClass().getName())
                    + " cid=" + dispatchId);
        } catch (Throwable error) {
            Log.e(TAG, "browse-dispatch entry trace failed", error);
        }
    }

    /** Diagnostic entry hook: distinguishes a dead fingerprint from a callback-order issue. */
    /** Diagnostic exit hook: confirms the exact artist presenter was instantiated. */
    public static void safeTraceArtistPresenterConstructed(Object presenter) {
        try {
            View host = presenter == null ? null : readViewField(presenter, "f");
            TextView title = presenter == null ? null : readTextViewField(presenter, "g");
            Log.w(TAG, "DIAG callback=artist-presenter-constructed class="
                    + (presenter == null ? "null" : presenter.getClass().getName())
                    + " host=" + (host != null) + " title=" + (title != null));
        } catch (Throwable error) {
            Log.e(TAG, "artist-presenter constructor trace failed", error);
        }
    }

    public static void safeTraceArtistHeaderEntered(Object presenter) {
        Log.w(TAG, "DIAG callback=artist-header-enter class="
                + (presenter == null ? "null" : presenter.getClass().getName()));
    }

    public static void safeOnBrowseResponseBound(Object responseWrapper) {
        Log.w(TAG, "DIAG callback=browse-response wrapper="
                + (responseWrapper == null ? "null" : responseWrapper.getClass().getName()));
        try { onBrowseResponseBound(responseWrapper); } catch (Throwable error) { Log.e(TAG, "browse-response callback failed", error); }
    }

    public static void safeOnArtistHeaderBound(Object presenter) {
        Log.w(TAG, "DIAG callback=artist-header presenter="
                + (presenter == null ? "null" : presenter.getClass().getName()));
        try { onArtistHeaderBound(presenter, "g"); } catch (Throwable error) { Log.e(TAG, "artist-header callback failed", error); }
    }


    /** Called at the beginning of each YTM route metadata update. */
    public static void clearActiveBrowseId() {
        removeActiveLogo();
        setDiagnosticStatus("waiting");
        synchronized (LOCK) {
            routeGeneration++;
            activeBrowseId = null;
            lastBoundHeader = null;
            activeBrowseResponse = null;
            responseBrowseId = null;
            responseGeneration = 0L;
            responseSequence++;
            pendingBrowseResponse = null;
            pendingArtistPresenter = null;
            activeCatalogueTitles = Collections.emptyList();
            catalogueExtractionPending = false;
            lookupGeneration = -1L;
        }
    }

    /** Called immediately after YTM stores the newly parsed route ID. */
    public static void setActiveBrowseId(String browseId) {
        removeActiveLogo();
        Object pendingResponse = null;
        Object pendingPresenter = null;
        synchronized (LOCK) {
            activeBrowseId = isArtistBrowseId(browseId) ? browseId.trim() : null;
            activeBrowseResponse = null;
            responseBrowseId = null;
            responseGeneration = 0L;
            responseSequence++;
            activeCatalogueTitles = Collections.emptyList();
            lookupGeneration = -1L;
            if (activeBrowseId != null) {
                pendingResponse = pendingBrowseResponse == null ? null : pendingBrowseResponse.get();
                pendingPresenter = pendingArtistPresenter == null ? null : pendingArtistPresenter.get();
            }
            pendingBrowseResponse = null;
            pendingArtistPresenter = null;
            // clear+publish are one route event; do not advance generation twice.
            Log.i(TAG, "route captured: artist=" + (activeBrowseId != null)
                    + ", replayBrowse=" + (pendingResponse != null)
                    + ", replayHeader=" + (pendingPresenter != null));
        }
        setDiagnosticStatus(activeBrowseId == null ? "waiting" : "route");
        // Re-run callbacks outside LOCK now that the route identity is available.
        if (pendingResponse != null) onBrowseResponseBound(pendingResponse);
        if (pendingPresenter != null) onArtistHeaderBound(pendingPresenter);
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
        final long sequence;
        synchronized (LOCK) {
            if (activeBrowseId == null) {
                pendingBrowseResponse = new WeakReference<>(responseWrapper);
                Log.w(TAG, "browse response queued: route ID not published yet");
                return;
            }
            browseId = activeBrowseId;
            generation = routeGeneration;
            sequence = ++responseSequence;
            activeBrowseResponse = new WeakReference<>(response);
            responseBrowseId = browseId;
            responseGeneration = generation;
            activeCatalogueTitles = Collections.emptyList();
            catalogueExtractionPending = true;
        }
        Log.i(TAG, "browse response captured; payload=" + response.getClass().getName());
        setDiagnosticStatus("browse");

        // Protobuf traversal is bounded and runs away from YTM's UI callback.
        // Capture the resolved protobuf object in an effectively-final reference for the worker.
        final Object capturedResponse = response;
        CATALOGUE_WORKER.execute(() -> runWorkerSafely(() -> {
            List<String> titles = Collections.emptyList();
            try {
                titles = ArtistCatalogueIntrospector.extract(capturedResponse);
            } catch (Throwable error) {
                // Extraction failure should fall back to exact-name matching, not leave
                // the route permanently waiting for catalogue evidence.
                Log.e(TAG, "artist catalogue extraction failed", error);
            }
            Log.i(TAG, "catalogue extraction finished; candidateTitles=" + titles.size());
            setDiagnosticStatus("catalogue");
            if (titles.isEmpty()) {
                Log.w(TAG, "catalogue extraction produced no track-title candidates; using exact artist-name matching only");
            }
            synchronized (LOCK) {
                if (generation == routeGeneration && sequence == responseSequence
                        && browseId.equals(activeBrowseId) && browseId.equals(responseBrowseId)
                        && responseGeneration == generation) {
                    activeCatalogueTitles = Collections.unmodifiableList(new ArrayList<>(titles));
                    catalogueExtractionPending = false;
                }
            }
            maybeResolveAndRender(generation);
        }));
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
        onArtistHeaderBound(presenter, "g");
    }

    private static void onArtistHeaderBound(Object presenter, String titleField) {
        if (presenter == null) return;

        final String browseId;
        final long generation;
        synchronized (LOCK) {
            browseId = activeBrowseId;
            generation = routeGeneration;
            if (browseId == null) {
                pendingArtistPresenter = new WeakReference<>(presenter);
                Log.w(TAG, "artist header queued: route ID not published yet");
                return;
            }
        }

        View host = readViewField(presenter, "f");
        if (host instanceof ViewGroup) dumpHeaderTextViews((ViewGroup) host);
        TextView fieldTitle = readTextViewField(presenter, titleField);
        String artistName = fieldTitle == null ? null : fieldTitle.getText().toString();
        if (!(host instanceof ViewGroup) || artistName == null || artistName.trim().isEmpty()) {
            Log.w(TAG, "artist header fields not resolved; rootViewGroup=" + (host instanceof ViewGroup)
                    + ", fieldTitle=" + (fieldTitle != null));
            return;
        }
        // The target-version presenter field is the actual artist title TextView.
        // It is not guaranteed to be a descendant of header_info_container (the hero
        // overlay host), so do not search only that host's subtree for a duplicate.
        // renderLogo converts the title's screen coordinates into host-local coordinates.
        TextView title = fieldTitle;
        if (title == null) {
            Log.w(TAG, "artist header title field is not a TextView; field=" + titleField);
            return;
        }
        // Presenter binding normally happens before Android's first layout pass.
        // Capture the real title now; rendering waits for its measured bounds below.
        setDiagnosticStatus("header");
        Log.i(TAG, "artist header captured; root=" + host.getClass().getName()
                + ", titleView=" + title.getClass().getName());

        synchronized (LOCK) {
            if (generation != routeGeneration || !browseId.equals(activeBrowseId)) {
                return;
            }
            lastBoundHeader = new BoundHeader(
                    browseId,
                    generation,
                    new WeakReference<>(host),
                    new WeakReference<>(title),
                    artistName.trim()
            );
        }
        maybeResolveAndRender(generation);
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
                    || !browseId.equals(activeBrowseId) || lastBoundHeader == null) return false;
            return lastBoundHeader.generation == generation
                    && browseId.equals(lastBoundHeader.browseId)
                    && lastBoundHeader.host.get() == host;
        }
    }

    private static boolean isCurrentBinding(String browseId, long generation, View host, TextView title) {
        synchronized (LOCK) {
            if (browseId == null || host == null || title == null || generation != routeGeneration
                    || !browseId.equals(activeBrowseId) || lastBoundHeader == null) return false;
            return lastBoundHeader.generation == generation
                    && browseId.equals(lastBoundHeader.browseId)
                    && lastBoundHeader.host.get() == host
                    && lastBoundHeader.title.get() == title;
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

    /** Temporary focused diagnostic: records visible text nodes and their screen bounds. */
    private static void dumpHeaderTextViews(ViewGroup root) {
        try {
            ArrayList<View> pending = new ArrayList<>();
            pending.add(root);
            int logged = 0;
            for (int index = 0; index < pending.size() && index < 600 && logged < 60; index++) {
                View view = pending.get(index);
                if (view instanceof TextView) {
                    TextView textView = (TextView) view;
                    CharSequence value = textView.getText();
                    if (value != null && value.length() > 0) {
                        int[] xy = new int[2];
                        textView.getLocationOnScreen(xy);
                        Log.w(TAG, "DIAG header-text text=" + value.toString().replace('\n', ' ')
                                + " class=" + textView.getClass().getName()
                                + " id=" + textView.getId()
                                + " vis=" + textView.getVisibility()
                                + " alpha=" + textView.getAlpha()
                                + " size=" + textView.getTextSize()
                                + " bounds=" + xy[0] + "," + xy[1] + ","
                                + textView.getWidth() + "x" + textView.getHeight());
                        logged++;
                    }
                }
                if (view instanceof ViewGroup) {
                    ViewGroup group = (ViewGroup) view;
                    for (int child = 0; child < group.getChildCount() && pending.size() < 600; child++) {
                        pending.add(group.getChildAt(child));
                    }
                }
            }
            Log.w(TAG, "DIAG header-text-count=" + logged + " treeNodes=" + pending.size());
        } catch (Throwable error) {
            Log.e(TAG, "header text diagnostic failed", error);
        }
    }

    /** Finds the visible artist-name TextView, preferring the largest matching text. */
    private static TextView findVisibleTitle(ViewGroup root, String artistName) {
        TextView best = null;
        float bestSize = -1f;
        ArrayList<View> pending = new ArrayList<>();
        pending.add(root);
        for (int index = 0; index < pending.size() && index < 600; index++) {
            View view = pending.get(index);
            if (view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0.01f) continue;
            if (view instanceof TextView) {
                TextView candidate = (TextView) view;
                CharSequence text = candidate.getText();
                if (text != null && artistName.equals(text.toString().trim())
                        && candidate.getWidth() > 0 && candidate.getHeight() > 0) {
                    float size = candidate.getTextSize();
                    if (size > bestSize) {
                        best = candidate;
                        bestSize = size;
                    }
                }
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int child = 0; child < group.getChildCount() && pending.size() < 600; child++) {
                    pending.add(group.getChildAt(child));
                }
            }
        }
        return best;
    }

    /** True when child is nested anywhere inside ancestor (including direct children). */
    private static boolean isDescendantOf(View child, View ancestor) {
        if (child == null || ancestor == null || child == ancestor) return false;
        ViewParent parent = child.getParent();
        while (parent != null) {
            if (parent == ancestor) return true;
            parent = parent.getParent();
        }
        return false;
    }

    private static TextView readTextViewField(Object presenter, String fieldName) {
        try {
            Class<?> type = presenter.getClass();
            while (type != null) {
                try {
                    Field field = type.getDeclaredField(fieldName);
                    field.setAccessible(true);
                    Object value = field.get(presenter);
                    return value instanceof TextView ? (TextView) value : null;
                } catch (NoSuchFieldException ignored) {
                    type = type.getSuperclass();
                }
            }
        } catch (Throwable ignored) {
            // Safe no-op on a version mismatch.
        }
        return null;
    }


    /**
     * Start Apple lookup as soon as the artist route and visible header are bound.
     * Browse-response capture is optional: unique exact Apple artist-name matches
     * need no YouTube catalogue evidence. If a response is captured, its extracted
     * titles are still used to disambiguate homonymous Apple artist entries.
     */
    private static void maybeResolveAndRender(long generation) {
        if (!isArtistLogosEnabled()) {
            Log.i(TAG, "resolve gate: feature disabled");
            return;
        }
        final BoundHeader header;
        final List<String> titles;
        final String gate;
        synchronized (LOCK) {
            if (generation != routeGeneration) {
                gate = "stale generation";
            } else if (activeBrowseId == null) {
                gate = "no active artist route";
            } else if (lastBoundHeader == null) {
                gate = "artist header not captured";
            } else if (lastBoundHeader.generation != generation) {
                gate = "artist header belongs to another route";
            } else if (catalogueExtractionPending) {
                gate = "artist catalogue extraction pending";
            } else if (lookupGeneration == generation) {
                gate = "lookup already started for route";
            } else {
                gate = null;
            }
            if (gate != null) {
                Log.i(TAG, "resolve gate: " + gate);
                return;
            }
            lookupGeneration = generation;
            header = lastBoundHeader;
            titles = new ArrayList<>(activeCatalogueTitles);
        }
        setDiagnosticStatus("lookup");
        Log.i(TAG, "resolve started; artist=" + header.artistName
                + ", catalogueTitles=" + titles.size());

        LOGO_WORKER.execute(() -> runWorkerSafely(() -> {
            AppleArtistLogoResolver.Result result =
                    LOGO_RESOLVER.resolve(header.browseId, header.artistName, titles);
            if (result == null || result.logoUrl == null || result.logoUrl.isEmpty()) {
                Log.w(TAG, "Apple resolver returned no logo; artist=" + header.artistName);
                setDiagnosticStatus("no_logo");
                releaseLookup(generation);
                return;
            }
            Bitmap bitmap = downloadLogo(result.logoUrl);
            if (bitmap == null) {
                Log.w(TAG, "logo image download/decode failed");
                setDiagnosticStatus("download_failed");
                releaseLookup(generation);
                return;
            }

            setDiagnosticStatus("loaded");
            View host = header.host.get();
            TextView title = header.title.get();
            if (host == null || title == null || !isCurrentBinding(header.browseId,
                    header.generation, host, title)) {
                Log.w(TAG, "logo discarded: artist header binding became stale");
                releaseLookup(generation);
                return;
            }

            boolean posted = host.post(() -> {
                if (!isArtistLogosEnabled()
                        || !isCurrentBinding(header.browseId, header.generation, host, title)
                        || title.getParent() == null) {
                    Log.w(TAG, "logo discarded on UI thread: setting or header binding changed");
                    releaseLookup(generation);
                    return;
                }
                renderLogo(header, title, bitmap);
            });
            if (!posted) {
                Log.w(TAG, "logo discarded: host view rejected UI post");
                releaseLookup(generation);
            }
        }));
    }

    /** Called by the Morphe switch when the user changes the feature state. */
    public static void onSettingChanged(boolean enabled) {
        if (!enabled) {
            removeActiveLogo();
            synchronized (LOCK) {
                lookupGeneration = -1L;
            }
            Log.i(TAG, "artist logos disabled in Morphe settings");
            setDiagnosticStatus("disabled");
            return;
        }

        final BoundHeader header;
        final long generation;
        synchronized (LOCK) {
            header = lastBoundHeader;
            generation = routeGeneration;
        }
        if (header != null) {
            View host = header.host.get();
            if (host != null) host.post(() -> maybeResolveAndRender(generation));
        }
        Log.i(TAG, "artist logos enabled in Morphe settings");
    }

    /** Allow a later header/response rebind to retry transient lookup or image failures. */
    private static void releaseLookup(long generation) {
        synchronized (LOCK) {
            if (generation == routeGeneration) lookupGeneration = -1L;
        }
    }

    /*
     * These callbacks execute on background executor threads. Android treats an
     * uncaught exception on any app thread as a process-fatal crash, so isolate
     * optional catalogue/branding work from YouTube Music's process lifecycle.
     */
    private static void runWorkerSafely(Runnable task) {
        try {
            task.run();
        } catch (Throwable error) {
            Log.e(TAG, "background artist-logo task failed", error);
        }
    }

    private static Bitmap downloadLogo(String address) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(9000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36");
            connection.connect();
            if (connection.getResponseCode() < 200 || connection.getResponseCode() >= 300) return null;
            try (InputStream input = connection.getInputStream()) {
                return BitmapFactory.decodeStream(input);
            }
        } catch (Exception error) {
            Log.e(TAG, "logo image request failed", error);
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /** Overlay the wordmark in the title's position, using the verified hero host's coordinates. */
    private static void renderLogo(BoundHeader header, TextView title, Bitmap bitmap) {
        View hostView = header.host.get();
        ViewParent titleParent = title.getParent();
        // The presenter host (Lizx.f / header_info_container) is the hero
        // container, but the verified title TextView can live outside it.
        // Anchor the overlay to the title's actual parent so its local bounds
        // are always comparable and the wordmark replaces the title in place.
        if (hostView == null || !(titleParent instanceof ViewGroup)) {
            Log.w(TAG, "logo placement skipped: title parent is not a ViewGroup");
            setDiagnosticStatus("layout_error");
            releaseLookup(header.generation);
            return;
        }
        ViewGroup overlayHost = (ViewGroup) titleParent;

        ImageView image = new ImageView(title.getContext());
        image.setImageDrawable(new BitmapDrawable(title.getResources(), bitmap));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setContentDescription(title.getText());
        image.setFocusable(false);
        image.setClickable(false);

        Runnable place = () -> {
            // The title can be rebound while its first layout pass is pending.
            // Re-check the route and presenter binding on the UI thread.
            if (!isArtistLogosEnabled()
                    || !isCurrentBinding(header.browseId, header.generation, hostView, title)
                    || title.getParent() == null
                    || title.getWidth() <= 0 || title.getHeight() <= 0
                    || overlayHost.getWidth() <= 0 || overlayHost.getHeight() <= 0) {
                Log.w(TAG, "logo placement skipped: header is no longer ready");
                setDiagnosticStatus("layout_error");
                releaseLookup(header.generation);
                return;
            }

            // The overlay is attached to title.getParent(), so its coordinate
            // system is already the title's immediate parent's local coordinate
            // space. Use the title's local position directly. Screen-coordinate
            // subtraction is incorrect when that parent is scrolled or translated:
            // it bakes the parent's visual offset into the overlay a second time.
            int left = Math.round(title.getX());
            int top = Math.round(title.getY());
            int right = left + title.getWidth();
            int bottom = top + title.getHeight();
            Log.i(TAG, "logo placement coordinates: artist=" + header.artistName
                    + ", titleLocal=" + left + "," + top
                    + ", titleSize=" + title.getWidth() + "x" + title.getHeight()
                    + ", overlayHost=" + overlayHost.getClass().getName()
                    + ", hostSize=" + overlayHost.getWidth() + "x" + overlayHost.getHeight());

            if (right <= 0 || bottom <= 0 || left >= overlayHost.getWidth()
                    || top >= overlayHost.getHeight()) {
                Log.w(TAG, "logo discarded: title is outside the hero overlay host");
                releaseLookup(header.generation);
                return;
            }

            image.layout(left, top, right, bottom);
            overlayHost.getOverlay().add(image);
            title.setVisibility(View.INVISIBLE);
            activeLogoView = new WeakReference<>(image);
            activeLogoTitle = new WeakReference<>(title);
            activeLogoParent = new WeakReference<>(overlayHost);
            setDiagnosticStatus("shown");
        };
        if (title.getWidth() > 0 && title.getHeight() > 0
                && overlayHost.getWidth() > 0 && overlayHost.getHeight() > 0) {
            place.run();
            return;
        }

        // A single post is not a layout guarantee: the next queue turn can still
        // precede measure/layout. Wait for the actual title bounds instead of
        // abandoning a successful Apple lookup before the header is laid out.
        final View.OnLayoutChangeListener[] listener = new View.OnLayoutChangeListener[1];
        listener[0] = (view, left, top, right, bottom,
                       oldLeft, oldTop, oldRight, oldBottom) -> {
            if (title.getWidth() <= 0 || title.getHeight() <= 0
                    || overlayHost.getWidth() <= 0 || overlayHost.getHeight() <= 0) return;
            title.removeOnLayoutChangeListener(listener[0]);
            place.run();
        };
        title.addOnLayoutChangeListener(listener[0]);
        if (title.getWidth() > 0 && title.getHeight() > 0
                && overlayHost.getWidth() > 0 && overlayHost.getHeight() > 0) {
            title.removeOnLayoutChangeListener(listener[0]);
            place.run();
        }
    }

    private static void removeActiveLogo() {
        final ImageView image = activeLogoView == null ? null : activeLogoView.get();
        final TextView title = activeLogoTitle == null ? null : activeLogoTitle.get();
        final ViewGroup parent = activeLogoParent == null ? null : activeLogoParent.get();
        activeLogoView = null;
        activeLogoTitle = null;
        activeLogoParent = null;

        if (image == null && title == null) return;

        // Route callbacks are not guaranteed to run on Android's main thread.
        // Perform all ViewOverlay and visibility mutations through View.post().
        Runnable cleanup = () -> {
            if (image != null && parent != null) parent.getOverlay().remove(image);
            if (title != null) title.setVisibility(View.VISIBLE);
        };
        if (parent != null) parent.post(cleanup);
        else if (title != null) title.post(cleanup);
    }

    private static final class BoundHeader {
        final String browseId;
        final long generation;
        final WeakReference<View> host;
        final WeakReference<TextView> title;
        final String artistName;

        BoundHeader(String browseId, long generation, WeakReference<View> host,
                    WeakReference<TextView> title, String artistName) {
            this.browseId = browseId;
            this.generation = generation;
            this.host = host;
            this.title = title;
            this.artistName = artistName;
        }
    }
}
