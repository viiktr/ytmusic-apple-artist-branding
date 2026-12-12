/*
 * Project overlay for Morphe extensions.
 * Target app version: YouTube Music 9.47.53 (version code 94753240).
 */
package app.morphe.extension.music.patches.appleartistlogo;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.os.Handler;
import android.os.Looper;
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
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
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
    private static final Object LOCK = new Object();

    /*
     * SharedPreferences keeps listeners weakly, so retain this listener in a
     * static field. Register lazily from the first route callback, after the
     * extension has been loaded by Morphe.
     */
    private static boolean settingListenerRegistered;
    private static volatile String lastObservedRoute;
    private static final SharedPreferences.OnSharedPreferenceChangeListener SETTING_LISTENER =
            (preferences, key) -> {
                if (key == null || ENABLED_KEY.equals(key)) {
                    onSettingChanged(preferences.getBoolean(ENABLED_KEY, true));
                }
            };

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
    // Route metadata is cleared before YTM publishes the next route ID. Keep the
    // previous artist identity/cache during that gap so player/playlist detours
    // do not destroy the state needed when the artist page is revisited.
    private static boolean routeTransitionPending;
    // YTM can bind browse data/header before the route ID is published.
    // Keep only callbacks observed after route-clear and replay them at route-set.
    private static WeakReference<Object> pendingBrowseResponse;
    private static WeakReference<Object> pendingArtistPresenter;
    private static WeakReference<Object> pendingAlternateArtistPresenter;
    private static List<String> activeCatalogueTitles = Collections.emptyList();
    // Prevent an early presenter bind from resolving before track-title evidence arrives.
    private static boolean catalogueExtractionPending;
    private static long lookupGeneration = -1L;
    private static WeakReference<ImageView> activeLogoView;
    private static WeakReference<TextView> activeLogoTitle;
    private static WeakReference<View> activeLogoHost;
    private static String activeLogoArtistName;
    private static WeakReference<ViewGroup> activeLogoParent;
    // Keep the decoded wordmark and its exact artwork anchor across temporary header detaches.
    private static final Map<String, Bitmap> cachedLogoBitmaps = new LinkedHashMap<>();
    private static WeakReference<View> activeHeroArtwork;
    private static WeakReference<View> lifecycleHost;
    private static View.OnAttachStateChangeListener headerAttachListener;
    private static long lifecycleGeneration = -1L;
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
        setProgress(ARTIST_KEY, "Waiting for an artist page");
        setProgress(ARTIST_ID_KEY, "Waiting for an artist route");
        setProgress(APPLE_KEY, "Not started");
        setProgress(DISPLAY_KEY, "Waiting");
        setDiagnosticStatus("Waiting for an artist route.");
        ensureSettingListenerRegistered();
        try { clearActiveBrowseId(); } catch (Throwable error) { Log.e(TAG, "route-clear callback failed", error); }
    }

    public static void safeSetActiveBrowseId(String browseId) {
        lastObservedRoute = browseId;
        Log.w(TAG, "DIAG callback=route-set route=" + browseId);
        setProgress(ARTIST_ID_KEY, isArtistBrowseId(browseId)
                ? "Detected: " + browseId.trim() : "Awaiting UC ID from route arguments");
        setDiagnosticStatus("Route detected: " + browseId);
        ensureSettingListenerRegistered();
        try { setActiveBrowseId(browseId); }
        catch (Throwable error) { Log.e(TAG, "route callback failed", error); }
    }

    /** Separate range-safe hook for route arguments; avoids DEX 35c register limits. */
    public static void safeTraceRouteArguments(Map<?, ?> routeArguments) {
        if (isArtistBrowseId(lastObservedRoute)) return;
        Set<String> channelIds = new LinkedHashSet<>();
        collectArtistChannelIds(routeArguments, channelIds, 0);
        String selected = channelIds.size() == 1 ? channelIds.iterator().next() : null;
        String argumentSummary = routeArguments == null ? "null"
                : "keys=" + routeArguments.keySet();
        Log.w(TAG, "DIAG route arguments route=" + lastObservedRoute
                + " " + argumentSummary + " UC-candidates=" + channelIds);
        setProgress(ARTIST_ID_KEY, selected != null
                ? "Detected from route args: " + selected
                : "Awaiting unique UC ID; route=" + String.valueOf(lastObservedRoute)
                    + "; candidates=" + channelIds.size());
        setDiagnosticStatus("Route=" + lastObservedRoute + "; " + argumentSummary
                + "; UC candidates=" + channelIds);
        if (selected != null) {
            try { setActiveBrowseId(selected); }
            catch (Throwable error) { Log.e(TAG, "route-argument identity callback failed", error); }
        }
    }

    /** Bounded scan of YTM's route-argument map; only a unique UC channel ID is accepted. */
    private static void collectArtistChannelIds(Object value, Set<String> output, int depth) {
        if (value == null || depth > 5 || output.size() > 8) return;
        if (value instanceof CharSequence) {
            String candidate = value.toString().trim();
            if (candidate.matches("UC[A-Za-z0-9_-]{22}")) output.add(candidate);
            return;
        }
        if (value instanceof Map<?, ?>) {
            Map<?, ?> map = (Map<?, ?>) value;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                collectArtistChannelIds(entry.getKey(), output, depth + 1);
                collectArtistChannelIds(entry.getValue(), output, depth + 1);
                if (output.size() > 8) return;
            }
        } else if (value instanceof Iterable<?>) {
            for (Object item : (Iterable<?>) value) {
                collectArtistChannelIds(item, output, depth + 1);
                if (output.size() > 8) return;
            }
        } else if (value.getClass().isArray()) {
            int length = Math.min(java.lang.reflect.Array.getLength(value), 128);
            for (int i = 0; i < length; i++) {
                collectArtistChannelIds(java.lang.reflect.Array.get(value, i), output, depth + 1);
                if (output.size() > 8) return;
            }
        }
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
            TextView title = presenter == null ? null : readTextViewField(presenter, "G");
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

    private static final Object LITHO_TRACE_LOCK = new Object();
    private static final LinkedHashMap<String, String> RECENT_LITHO_EVENTS = new LinkedHashMap<>();
    private static final String LITHO_TRACE_KEY = "morphe_apple_artist_logos_progress_litho";

    /**
     * Litho render hook. Persist a bounded, de-duplicated component trace so it
     * can be copied from Appearance without requiring logcat/ADB.
     */
    public static void safeOnTreeNodeResultLoaded(CharSequence identifier, List<?> elements) {
        try {
            String id = identifier == null ? "null" : identifier.toString();
            if (id.length() > 180) id = id.substring(0, 180) + "…";
            StringBuilder sample = new StringBuilder();
            if (elements != null) {
                int limit = Math.min(elements.size(), 4);
                for (int index = 0; index < limit; index++) {
                    Object element = elements.get(index);
                    String type = element == null ? "null" : element.getClass().getSimpleName();
                    String value;
                    try {
                        value = String.valueOf(element);
                    } catch (Throwable ignored) {
                        value = type;
                    }
                    if (value.length() > 90) value = value.substring(0, 90) + "…";
                    if (sample.length() > 0) sample.append(" | ");
                    sample.append(index).append(":").append(type).append("=").append(value)
                            .append("{").append(describeLithoElement(element, id.contains("music_list_item"))).append("}");
                }
            }
            String event = id + " [count=" + (elements == null ? -1 : elements.size())
                    + "] [" + sample + "]";
            String key = id + "#" + (elements == null ? -1 : elements.size());
            synchronized (LITHO_TRACE_LOCK) {
                RECENT_LITHO_EVENTS.remove(key);
                RECENT_LITHO_EVENTS.put(key, event);
                while (RECENT_LITHO_EVENTS.size() > 16) {
                    RECENT_LITHO_EVENTS.remove(RECENT_LITHO_EVENTS.keySet().iterator().next());
                }
                StringBuilder report = new StringBuilder();
                for (String line : RECENT_LITHO_EVENTS.values()) {
                    if (report.length() > 0) report.append("\\n");
                    report.append(line);
                }
                if (report.length() > 5200) {
                    report.delete(0, report.length() - 5200);
                }
                setProgress(LITHO_TRACE_KEY, report.toString());
            }
            Log.w(TAG, "DIAG callback=litho-element " + event);
            // Only the dedicated primary-text container represents a list
            // item's displayed title. Scanning the parent music_list_item tree
            // also sees menus, quick actions, accessibility labels and controls
            // (the ABBA device trace exposed those as false catalogue entries).
            // Restrict catalogue evidence to this title-only component key.
            if (id.contains("music_list_item_primary_text_container_key_")
                    && elements != null && !elements.isEmpty()) {
                final String componentId = id;
                final ArrayList<Object> captured = new ArrayList<>(elements);
                CATALOGUE_WORKER.execute(() -> runWorkerSafely(
                        () -> mergeRenderedTrackTitles(componentId, captured)));
            }
        } catch (Throwable error) {
            Log.e(TAG, "Litho element trace failed", error);
        }
    }

    private static void mergeRenderedTrackTitles(String componentId, List<?> elements) {
        LinkedHashSet<String> found = new LinkedHashSet<>();
        for (Object element : elements) {
            collectRenderedTrackText(element, 0,
                    new java.util.IdentityHashMap<Object, Boolean>(), found, new int[]{0});
            if (found.size() >= 80) break;
        }
        if (found.isEmpty()) {
            Log.i(TAG, "Litho track-row callback had no readable title strings: " + componentId);
            return;
        }

        final long generation;
        final int mergedCount;
        synchronized (LOCK) {
            if (activeBrowseId == null || !isArtistBrowseId(activeBrowseId)
                    || activeBrowseResponse == null
                    || responseGeneration != routeGeneration
                    || !activeBrowseId.equals(responseBrowseId)) {
                Log.i(TAG, "ignoring Litho track rows outside an active artist browse response");
                return;
            }
            LinkedHashSet<String> merged = new LinkedHashSet<>(activeCatalogueTitles);
            merged.addAll(found);
            activeCatalogueTitles = Collections.unmodifiableList(new ArrayList<>(merged));
            catalogueExtractionPending = false;
            lookupGeneration = -1L;
            generation = routeGeneration;
            mergedCount = merged.size();
        }
        StringBuilder sample = new StringBuilder();
        int shown = 0;
        for (String title : found) {
            if (shown++ >= 8) break;
            if (sample.length() > 0) sample.append(" | ");
            sample.append(title);
        }
        setProgress(CATALOGUE_KEY, "Litho track rows from " + componentId
                + "; candidates=" + found.size() + "; total=" + mergedCount
                + "; sample=" + sample);
        Log.i(TAG, "Litho catalogue titles captured: component=" + componentId
                + "; candidates=" + found.size() + "; sample=" + sample);
        maybeResolveAndRender(generation);
    }

    /** Walk only the backing model of rendered music-list elements; hard-bounded. */
    private static void collectRenderedTrackText(Object value, int depth,
            java.util.IdentityHashMap<Object, Boolean> seen, Set<String> output, int[] nodes) {
        if (value == null || depth > 7 || nodes[0]++ >= 900 || output.size() >= 80
                || seen.put(value, Boolean.TRUE) != null) return;
        if (value instanceof CharSequence) {
            String text = value.toString().trim().replace('\n', ' ').replace('\r', ' ');
            if (isRenderedTrackTitleCandidate(text)) output.add(text);
            return;
        }
        if (value instanceof Number || value instanceof Boolean || value instanceof Character
                || value instanceof Enum<?> || value instanceof Class<?>) return;
        if (value instanceof Map<?, ?>) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                collectRenderedTrackText(entry.getValue(), depth + 1, seen, output, nodes);
                if (nodes[0] >= 900 || output.size() >= 80) break;
            }
            return;
        }
        if (value instanceof Iterable<?>) {
            int index = 0;
            for (Object child : (Iterable<?>) value) {
                if (index++ >= 40 || nodes[0] >= 900 || output.size() >= 80) break;
                collectRenderedTrackText(child, depth + 1, seen, output, nodes);
            }
            return;
        }
        if (value.getClass().isArray()) {
            int length = Math.min(java.lang.reflect.Array.getLength(value), 40);
            for (int i = 0; i < length && nodes[0] < 900 && output.size() < 80; i++) {
                collectRenderedTrackText(java.lang.reflect.Array.get(value, i),
                        depth + 1, seen, output, nodes);
            }
            return;
        }
        for (Class<?> type = value.getClass(); type != null && type != Object.class
                && nodes[0] < 900 && output.size() < 80; type = type.getSuperclass()) {
            String className = type.getName();
            if (className.startsWith("java.") || className.startsWith("android.")
                    || className.startsWith("androidx.") || className.startsWith("kotlin.")) continue;
            for (Field field : type.getDeclaredFields()) {
                if (nodes[0] >= 900 || output.size() >= 80) break;
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) || field.isSynthetic()
                        || "unknownFields".equals(field.getName())
                        || field.getName().startsWith("memoized")) continue;
                try {
                    field.setAccessible(true);
                    collectRenderedTrackText(field.get(value), depth + 1, seen, output, nodes);
                } catch (Throwable ignored) {
                    // Inaccessible fields are not evidence.
                }
            }
        }
    }

    private static boolean isRenderedTrackTitleCandidate(String text) {
        if (text == null || text.length() < 3 || text.length() > 100) return false;
        if (text.matches("UC[A-Za-z0-9_-]{22}|[A-Za-z0-9_-]{11}|MPRE[A-Za-z0-9_-]{4,}")) return false;
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")
                || lower.contains("показвания") || lower.contains("бързо набиране")
                || lower.equals("samples") || lower.equals("action menu")
                || lower.equals("menu") || lower.equals("true") || lower.equals("false")) return false;
        int letters = 0;
        for (int i = 0; i < text.length(); i++) if (Character.isLetter(text.charAt(i))) letters++;
        return letters >= 3;
    }

    /**
     * Bounded Litho model trace. For music-list components, follow the lazy
     * wrapper into its backing model and retain short text values so the real
     * title field can be identified. Other components remain content-free.
     */
    private static String describeLithoElement(Object element, boolean includeText) {
        StringBuilder out = new StringBuilder();
        java.util.IdentityHashMap<Object, Boolean> seen = new java.util.IdentityHashMap<>();
        appendLithoValue(element, "root", 0, includeText, seen, out, new int[]{0});
        return out.length() == 0 ? "no-instance-fields" : out.toString();
    }

    private static void appendLithoValue(Object value, String path, int depth, boolean includeText,
                                         java.util.IdentityHashMap<Object, Boolean> seen,
                                         StringBuilder out, int[] budget) {
        if (budget[0] >= 36 || out.length() >= 1800) return;
        if (value == null) {
            appendLithoField(out, path + "=null"); budget[0]++; return;
        }
        if (value instanceof CharSequence) {
            CharSequence text = (CharSequence) value;
            String rendered = includeText ? text.toString().replace("\\n", " ").replace("\\r", " ") : "";
            if (rendered.length() > 72) rendered = rendered.substring(0, 72) + "…";
            appendLithoField(out, path + "=str[" + text.length() + "]"
                    + (includeText && text.length() > 0 ? ":\"" + rendered + "\"" : ""));
            budget[0]++; return;
        }
        if (value instanceof Number || value instanceof Boolean || value instanceof Character
                || value instanceof Enum<?>) {
            appendLithoField(out, path + "=" + value.getClass().getSimpleName()); budget[0]++; return;
        }
        if (depth >= 4 || seen.put(value, Boolean.TRUE) != null) {
            appendLithoField(out, path + "=" + value.getClass().getSimpleName()); budget[0]++; return;
        }
        if (value instanceof Iterable<?>) {
            int index = 0;
            for (Object item : (Iterable<?>) value) {
                if (index >= 4 || budget[0] >= 36) break;
                appendLithoValue(item, path + "[" + index + "]", depth + 1, includeText, seen, out, budget);
                index++;
            }
            return;
        }
        if (value instanceof Map<?, ?>) {
            int index = 0;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (index >= 4 || budget[0] >= 36) break;
                appendLithoValue(entry.getValue(), path + "{v" + index + "}", depth + 1,
                        includeText, seen, out, budget);
                index++;
            }
            return;
        }
        if (value.getClass().isArray()) {
            int length = Math.min(java.lang.reflect.Array.getLength(value), 4);
            for (int i = 0; i < length && budget[0] < 36; i++) {
                appendLithoValue(java.lang.reflect.Array.get(value, i), path + "[" + i + "]",
                        depth + 1, includeText, seen, out, budget);
            }
            return;
        }
        for (Class<?> type = value.getClass(); type != null && type != Object.class && budget[0] < 36;
                type = type.getSuperclass()) {
            if (type.getName().startsWith("java.") || type.getName().startsWith("android.")) continue;
            for (Field field : type.getDeclaredFields()) {
                if (budget[0] >= 36 || out.length() >= 1800) break;
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) continue;
                try {
                    field.setAccessible(true);
                    Object child = field.get(value);
                    appendLithoValue(child, path + "." + field.getName(), depth + 1,
                            includeText, seen, out, budget);
                } catch (Throwable ignored) {
                    appendLithoField(out, path + "." + field.getName() + "=inaccessible");
                    budget[0]++;
                }
            }
        }
    }

    private static void appendLithoField(StringBuilder out, String field) {
        if (out.length() > 0) out.append(",");
        if (out.length() + field.length() > 1800) return;
        out.append(field);
    }

    public static void safeOnBrowseResponseBound(Object responseWrapper) {
        Log.w(TAG, "DIAG callback=browse-response wrapper="
                + (responseWrapper == null ? "null" : responseWrapper.getClass().getName()));
        try { onBrowseResponseBound(responseWrapper); } catch (Throwable error) { Log.e(TAG, "browse-response callback failed", error); }
    }


    private static final String STATUS_KEY = "morphe_apple_artist_logos_status";
    private static final String ARTIST_KEY = "morphe_apple_artist_logos_progress_artist";
    private static final String ARTIST_ID_KEY = "morphe_apple_artist_logos_progress_id";
    private static final String APPLE_KEY = "morphe_apple_artist_logos_progress_apple";
    private static final String DISPLAY_KEY = "morphe_apple_artist_logos_progress_display";
    private static final String CATALOGUE_KEY = "morphe_apple_artist_logos_progress_catalogue";
    private static volatile String diagnosticStatus = "Waiting for an artist page.";

    /** Persist a small set of independent stages for the live Appearance status panel. */
    private static void setProgress(String key, String value) {
        try {
            Setting.preferences.preferences.edit().putString(key, value == null ? "—" : value).apply();
        } catch (Throwable error) {
            Log.w(TAG, "could not persist progress field " + key, error);
        }
    }

    private static void setDiagnosticStatus(String status) {
        diagnosticStatus = status == null ? "Unknown status." : status;
        setProgress(STATUS_KEY, diagnosticStatus);
        Log.w(TAG, "STATUS " + diagnosticStatus);
    }

    public static String getDiagnosticStatus() {
        return diagnosticStatus;
    }

    /** Entry trace for the alternate Ljcc presenter. */
    public static void safeTraceAlternateArtistHeaderEntered(Object presenter) {
        setDiagnosticStatus("Ljcc alternate header entered: "
                + (presenter == null ? "null" : presenter.getClass().getName()));
    }

    /**
     * Resolve the alternate presenter fields at runtime, then send the discovered
     * views through the same route/lookup/overlay pipeline used by Ljcn.
     */
    public static void safeOnAlternateArtistHeaderBound(Object presenter) {
        if (presenter == null) {
            setDiagnosticStatus("error: Ljcc presenter is null.");
            return;
        }
        try {
            ViewGroup host = null;
            TextView presenterTitle = null;
            String hostField = null;
            String titleField = null;
            int bestChildren = -1;
            float bestTextSize = -1f;
            Class<?> type = presenter.getClass();
            while (type != null && type != Object.class) {
                for (Field field : type.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
                    try {
                        field.setAccessible(true);
                        Object value = field.get(presenter);
                        if (value instanceof ViewGroup) {
                            ViewGroup candidate = (ViewGroup) value;
                            if (candidate.getChildCount() > bestChildren) {
                                host = candidate;
                                hostField = field.getName();
                                bestChildren = candidate.getChildCount();
                            }
                        } else if (value instanceof TextView) {
                            TextView candidate = (TextView) value;
                            CharSequence text = candidate.getText();
                            if (text != null && !text.toString().trim().isEmpty()
                                    && candidate.getTextSize() > bestTextSize) {
                                presenterTitle = candidate;
                                titleField = field.getName();
                                bestTextSize = candidate.getTextSize();
                            }
                        }
                    } catch (Throwable ignored) {
                        // Obfuscated presenter fields may be inaccessible or not initialized.
                    }
                }
                type = type.getSuperclass();
            }
            if (host == null || presenterTitle == null) {
                setDiagnosticStatus("Ljcc header unresolved: host=" + (host != null)
                        + ", title=" + (presenterTitle != null) + ", class=" + presenter.getClass().getName());
                return;
            }

            // Never search the full window: it also contains the mini-player,
            // which can show the same artist name and is not the hero title.
            // Keep the candidate inside the presenter-owned hero host only.
            String artistName = presenterTitle.getText().toString().trim();
            if (!isDescendantOf(presenterTitle, host)) {
                TextView visibleTitle = findVisibleArtistTitle(host, artistName);
                if (visibleTitle == null || !isDescendantOf(visibleTitle, host)) {
                    setDiagnosticStatus("Ljcc hero title not found inside presenter host; skipping.");
                    return;
                }
                presenterTitle = visibleTitle;
                titleField = titleField + " -> host-only title search";
            }
            setDiagnosticStatus("Ljcc title selected: " + artistName
                    + "; titleField=" + titleField
                    + "; titleBounds=" + presenterTitle.getWidth() + "x" + presenterTitle.getHeight()
                    + "; titleY=" + screenY(presenterTitle)
                    + "; presenterHost=" + hostField);
            bindResolvedHeaderViews(presenter, host, presenterTitle, "Ljcc");
        } catch (Throwable error) {
            setDiagnosticStatus("error: Ljcc header " + error.getClass().getSimpleName());
            Log.e(TAG, "alternate artist-header callback failed", error);
        }
    }

    private static TextView findVisibleArtistTitle(ViewGroup root, String artistName) {
        if (root == null || artistName == null || artistName.trim().isEmpty()) return null;
        return findVisibleArtistTitleInView(root, artistName.trim(), null);
    }

    private static TextView findVisibleArtistTitleInView(View view, String artistName, TextView best) {
        if (view == null || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0.01f) return best;
        if (view instanceof TextView) {
            TextView candidate = (TextView) view;
            CharSequence value = candidate.getText();
            Rect visibleBounds = new Rect();
            if (value != null && artistName.equals(value.toString().trim())
                    && candidate.getWidth() > 0 && candidate.getHeight() > 0
                    && candidate.getGlobalVisibleRect(visibleBounds)) {
                if (best == null) {
                    best = candidate;
                } else {
                    Rect bestBounds = new Rect();
                    best.getGlobalVisibleRect(bestBounds);
                    if (visibleBounds.top > bestBounds.top) best = candidate;
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                best = findVisibleArtistTitleInView(group.getChildAt(i), artistName, best);
            }
        }
        return best;
    }

    private static int screenY(View view) {
        if (view == null) return -1;
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        return location[1];
    }

    /** Retained diagnostic entry point for older test builds. */
    public static void safeTraceAlternateHeaderBound(Object presenter) {
        safeOnAlternateArtistHeaderBound(presenter);
    }

    public static void safeOnArtistHeaderBound(Object presenter) {
        Log.w(TAG, "DIAG callback=artist-header presenter="
                + (presenter == null ? "null" : presenter.getClass().getName()));
        setDiagnosticStatus("Ljcn artist-header callback received.");
        try { onArtistHeaderBound(presenter, "G"); } catch (Throwable error) { Log.e(TAG, "artist-header callback failed", error); }
    }


    /** Called at the beginning of each YTM route metadata update. */
    public static void clearActiveBrowseId() {
        // This hook runs at the start of *every* YTM route metadata update,
        // including transitions to the mini-player/full player and playlists.
        // Do not discard the artist identity or decoded logo here: the next
        // route callback may be a temporary non-artist destination. The actual
        // identity change is committed by setActiveBrowseId().
        // A playlist/player detour does not change the artist identity. Keep a
        // still-valid overlay attached to its original artist header so a return
        // to that page does not flash the artist name or depend on a second bind.
        // If YTM has already repurposed the header, remove it safely.
        ImageView visibleLogo = activeLogoView == null ? null : activeLogoView.get();
        View logoHost = activeLogoHost == null ? null : activeLogoHost.get();
        ViewGroup logoParent = activeLogoParent == null ? null : activeLogoParent.get();
        TextView logoTitle = activeLogoTitle == null ? null : activeLogoTitle.get();
        // A non-null weak reference is not proof that the overlay survived a
        // player/playlist transition. YTM can detach/recycle the hero while the
        // Java object remains reachable. Preserve only a genuinely attached,
        // laid-out overlay in the same live host.
        boolean preserveCurrentLogo = visibleLogo != null && visibleLogo.isAttachedToWindow()
                && visibleLogo.getVisibility() == View.VISIBLE
                && visibleLogo.getWidth() > 0 && visibleLogo.getHeight() > 0
                && logoHost != null && logoHost.isAttachedToWindow()
                && logoParent == logoHost && logoParent.isAttachedToWindow()
                && logoTitle != null && logoTitle.isAttachedToWindow()
                && logoTitle.getParent() != null
                && activeLogoArtistName != null
                && activeLogoArtistName.equals(logoTitle.getText() == null
                    ? "" : logoTitle.getText().toString().trim());
        if (!preserveCurrentLogo) removeActiveLogo();

        // The hero ImageView can be recycled or moved when YTM switches routes.
        // Resolve it again from the returning header rather than using stale bounds.
        activeHeroArtwork = null;
        synchronized (LOCK) {
            routeTransitionPending = true;
        }
        Log.i(TAG, "route transition started; preserving valid visible wordmark="
                + preserveCurrentLogo + "; retaining artist identity and bitmap");
    }

    /** Called immediately after YTM stores the newly parsed route ID. */
    public static void setActiveBrowseId(String browseId) {
        final String nextBrowseId = isArtistIdentityKey(browseId) ? browseId.trim() : null;

        // A non-artist destination (player, playlist, library, etc.) is a
        // temporary detour. Keep the last artist identity so returning to that
        // same artist can reuse its bitmap and header binding.
        if (nextBrowseId == null) {
            synchronized (LOCK) { routeTransitionPending = true; }
            Log.i(TAG, "non-artist route; preserving last artist identity and cached wordmark");
            return;
        }

        final BoundHeader existingHeader;
        final Bitmap existingBitmap;
        final long existingGeneration;
        final boolean existingLogoVisible;
        final Object pendingPresenter;
        final Object pendingAlternatePresenter;
        synchronized (LOCK) {
            boolean sameArtist = nextBrowseId.equals(activeBrowseId);
            routeTransitionPending = false;
            pendingPresenter = pendingArtistPresenter == null ? null : pendingArtistPresenter.get();
            pendingAlternatePresenter = pendingAlternateArtistPresenter == null
                    ? null : pendingAlternateArtistPresenter.get();
            pendingArtistPresenter = null;
            pendingAlternateArtistPresenter = null;

            if (sameArtist) {
                // A response captured during a temporary player/playlist detour
                // is not necessarily the artist's browse catalogue.
                pendingBrowseResponse = null;
            }

            if (sameArtist && lastBoundHeader != null
                    && lastBoundHeader.generation == routeGeneration) {
                existingHeader = lastBoundHeader;
                existingBitmap = cachedLogoBitmaps.get(artistBitmapCacheKey(lastBoundHeader.artistName));
                existingGeneration = routeGeneration;
                ImageView currentLogo = activeLogoView == null ? null : activeLogoView.get();
                View currentHost = activeLogoHost == null ? null : activeLogoHost.get();
                ViewGroup currentParent = activeLogoParent == null ? null : activeLogoParent.get();
                existingLogoVisible = currentLogo != null && currentLogo.isAttachedToWindow()
                        && currentLogo.getVisibility() == View.VISIBLE
                        && currentLogo.getWidth() > 0 && currentLogo.getHeight() > 0
                        && currentHost != null && currentHost.isAttachedToWindow()
                        && currentParent == currentHost && currentParent.isAttachedToWindow();
            } else {
                existingHeader = null;
                existingBitmap = null;
                existingGeneration = routeGeneration;
                existingLogoVisible = false;
            }
        }

        if (existingHeader != null) {
            Log.i(TAG, "same artist route restored; preserving cached logo and refreshing presenter binding");
            // Do not replay a response captured while the user was on a playlist
            // or player screen as though it were the artist's catalogue response.
            if (pendingPresenter != null) onArtistHeaderBound(pendingPresenter);
            if (pendingAlternatePresenter != null) safeOnAlternateArtistHeaderBound(pendingAlternatePresenter);
            if (pendingPresenter == null && pendingAlternatePresenter == null && !existingLogoVisible) {
                if (existingBitmap != null) renderBitmapOnCurrentHeader(existingHeader, existingBitmap);
                else maybeResolveAndRender(existingGeneration);
            }
            return;
        }

        removeActiveLogo();
        Object pendingResponse = null;
        synchronized (LOCK) {
            // Advance the generation only for a genuine artist identity change,
            // not for the transient clear/set pair around player navigation.
            routeGeneration++;
            activeBrowseId = nextBrowseId;
            lastBoundHeader = null;
            activeHeroArtwork = null;
            setProgress(ARTIST_ID_KEY, activeBrowseId.startsWith("NAME:")
                    ? "Using exact artist-name fallback: " + activeBrowseId
                    : "Detected: " + activeBrowseId);
            activeBrowseResponse = null;
            responseBrowseId = null;
            responseGeneration = 0L;
            responseSequence++;
            activeCatalogueTitles = Collections.emptyList();
            catalogueExtractionPending = false;
            lookupGeneration = -1L;
            pendingResponse = pendingBrowseResponse == null ? null : pendingBrowseResponse.get();
            pendingBrowseResponse = null;
            Log.i(TAG, "new artist identity captured: " + activeBrowseId
                    + ", replayBrowse=" + (pendingResponse != null)
                    + ", replayHeader=" + (pendingPresenter != null));
        }
        if (pendingResponse != null) onBrowseResponseBound(pendingResponse);
        if (pendingPresenter != null) onArtistHeaderBound(pendingPresenter);
        if (pendingAlternatePresenter != null) safeOnAlternateArtistHeaderBound(pendingAlternatePresenter);
    }

    /**
     * Injected after BrowseController copies the parsed response wrapper into
     * BrowseModel.response. In this target version the wrapper is Lwed and its
     * field "a" contains the Lalts browse-response protobuf.
     */
    public static void onBrowseResponseBound(Object responseWrapper) {
        if (responseWrapper == null) return;
        Object rawResponse = readObjectField(responseWrapper, "a");
        final Object response = rawResponse == null ? responseWrapper : rawResponse;

        final String browseId;
        final long generation;
        final long sequence;
        synchronized (LOCK) {
            if (routeTransitionPending || activeBrowseId == null) {
                // The page-event route is often only FEmusic_library_landing.
                // Keep the response and inspect its canonical URL for the actual
                // artist channel ID; do not mistake related-artist UC IDs for it.
                pendingBrowseResponse = new WeakReference<>(responseWrapper);
                generation = routeGeneration;
                Log.w(TAG, "browse response queued for canonical artist identity scan; payload="
                        + response.getClass().getName());
                CATALOGUE_WORKER.execute(() -> runWorkerSafely(() -> {
                    ArtistBrowseIdIntrospector.Result identity =
                            ArtistBrowseIdIntrospector.extract(response);
                    boolean stillCurrent;
                    synchronized (LOCK) {
                        stillCurrent = generation == routeGeneration
                                && (routeTransitionPending || activeBrowseId == null)
                                && pendingBrowseResponse != null
                                && pendingBrowseResponse.get() == responseWrapper;
                    }
                    if (!stillCurrent) return;

                    if (identity.browseId != null) {
                        Log.i(TAG, "canonical artist identity found; nodes="
                                + identity.nodesScanned + ", canonicalURLs="
                                + identity.canonicalUrlCount);
                        setProgress(ARTIST_ID_KEY, "Detected from canonical artist URL: "
                                + identity.browseId);
                        setDiagnosticStatus("Artist ID recovered from browse response canonical URL.");
                        synchronized (LOCK) {
                            if (generation != routeGeneration
                                    || (!routeTransitionPending && activeBrowseId != null)) return;
                            // Ensure setActiveBrowseId replays this exact root response.
                            pendingBrowseResponse = new WeakReference<>(responseWrapper);
                        }
                        setActiveBrowseId(identity.browseId);
                    } else {
                        setProgress(ARTIST_ID_KEY, "Awaiting canonical artist URL; matches="
                                + identity.canonicalUrlCount);
                        setDiagnosticStatus("Browse response identity scan found no unique canonical /channel/UC URL; "
                                + "matches=" + identity.canonicalUrlCount
                                + "; nodes=" + identity.nodesScanned);
                    }
                }));
                return;
            }
            browseId = activeBrowseId;
            generation = routeGeneration;
            activeBrowseResponse = new WeakReference<>(response);
            responseBrowseId = browseId;
            responseGeneration = generation;
            sequence = ++responseSequence;
            activeCatalogueTitles = Collections.emptyList();
            catalogueExtractionPending = true;
        }
        Log.i(TAG, "browse response captured; payload=" + response.getClass().getName());

        // Protobuf traversal is bounded and runs away from YTM's UI callback.
        final Object capturedResponse = response;
        CATALOGUE_WORKER.execute(() -> runWorkerSafely(() -> {
            List<String> titles = Collections.emptyList();
            try {
                titles = ArtistCatalogueIntrospector.extract(capturedResponse);
            } catch (Throwable error) {
                Log.e(TAG, "artist catalogue extraction failed", error);
            }
            // Content-free structural trace: class/field names, collection sizes and coarse string shapes only.
            try {
                String schema = ArtistResponseSchemaTracer.trace(capturedResponse);
                for (String chunk : ArtistResponseSchemaTracer.chunks(schema, 3000)) {
                    Log.i(TAG, "SCHEMA " + chunk);
                }
                // Deep, content-free trace of just the located browse sections (shelves/rows).
                String sectionSchema = ArtistResponseSchemaTracer.traceSections(
                        ArtistCatalogueIntrospector.locateSections(capturedResponse));
                if (sectionSchema.length() > 14000) {
                    sectionSchema = sectionSchema.substring(0, 14000) + "\\n…[truncated]";
                }
                setProgress("morphe_apple_artist_logos_progress_section_schema", sectionSchema);
                for (String chunk : ArtistResponseSchemaTracer.chunks(sectionSchema, 3000)) {
                    Log.i(TAG, "SECTIONS " + chunk);
                }
            } catch (Throwable error) {
                Log.w(TAG, "schema trace failed", error);
            }
            String extractionDiagnostics = ArtistCatalogueIntrospector.getLastDiagnostics();
            Log.i(TAG, "catalogue extraction finished; candidateTitles=" + titles.size()
                    + "; " + extractionDiagnostics);
            setProgress(CATALOGUE_KEY, extractionDiagnostics);
            if (titles.isEmpty()) {
                Log.w(TAG, "catalogue extraction produced no track-title candidates; BitChord verification will refuse an unverified name-only match");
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
        onArtistHeaderBound(presenter, "G");
    }

    /**
     * Read-only inventory of exact artist-name TextViews in the current window.
     * This distinguishes YTM's expanded hero title from its compact toolbar copy
     * without hiding or modifying either view.
     */
    private static void recordArtistTitleHierarchy(View host, String artistName) {
        if (host == null || artistName == null || artistName.isEmpty()) return;
        View root = host.getRootView();
        Runnable inspect = () -> {
            try {
                ArrayList<View> pending = new ArrayList<>();
                pending.add(root);
                Rect hostBounds = new Rect();
                host.getGlobalVisibleRect(hostBounds);
                StringBuilder report = new StringBuilder();
                int matches = 0;
                int visibleMatches = 0;
                int heroMatches = 0;
                int visibleHeroMatches = 0;
                for (int index = 0; index < pending.size() && index < 1800; index++) {
                    View view = pending.get(index);
                    if (view instanceof TextView) {
                        CharSequence value = ((TextView) view).getText();
                        if (value != null && artistName.equals(value.toString().trim())) {
                            int[] location = new int[2];
                            view.getLocationOnScreen(location);
                            Rect visibleBounds = new Rect();
                            boolean hasVisibleBounds = view.getGlobalVisibleRect(visibleBounds);
                            boolean onScreen = view.getVisibility() == View.VISIBLE
                                    && view.getAlpha() > 0.01f && hasVisibleBounds
                                    && visibleBounds.width() > 0 && visibleBounds.height() > 0;
                            boolean inHero = isDescendantOf(view, host);
                            if (onScreen) visibleMatches++;
                            if (inHero) heroMatches++;
                            if (onScreen && inHero) visibleHeroMatches++;
                            String parent = view.getParent() == null ? "none"
                                    : view.getParent().getClass().getSimpleName();
                            String id = "no-id";
                            try {
                                if (view.getId() != View.NO_ID) {
                                    id = view.getResources().getResourceEntryName(view.getId());
                                }
                            } catch (Throwable ignored) {
                                id = "id-" + view.getId();
                            }
                            StringBuilder ancestors = new StringBuilder();
                            android.view.ViewParent ancestor = view.getParent();
                            for (int depth = 0; ancestor instanceof View && depth < 3; depth++) {
                                if (ancestors.length() > 0) ancestors.append("/");
                                ancestors.append(ancestor.getClass().getSimpleName());
                                ancestor = ancestor.getParent();
                            }
                            if (report.length() > 0) report.append(" | ");
                            report.append("#").append(matches)
                                    .append(":").append(view.getClass().getSimpleName())
                                    .append(" parent=").append(parent)
                                    .append(" chain=").append(ancestors)
                                    .append(" id=").append(id)
                                    .append(" y=").append(location[1])
                                    .append(" size=").append(view.getWidth()).append("x").append(view.getHeight())
                                    .append(" visibility=").append(view.getVisibility())
                                    .append(" alpha=").append(String.format(java.util.Locale.US, "%.2f", view.getAlpha()))
                                    .append(" shown=").append(view.isShown())
                                    .append(" onScreen=").append(onScreen);
                            if (hasVisibleBounds) {
                                report.append(" rect=").append(visibleBounds.left).append(",")
                                        .append(visibleBounds.top).append("-")
                                        .append(visibleBounds.right).append(",").append(visibleBounds.bottom);
                            }
                            report.append(" inHero=").append(inHero);
                            matches++;
                            if (matches >= 12) break;
                        }
                    }
                    if (view instanceof ViewGroup) {
                        ViewGroup group = (ViewGroup) view;
                        for (int child = 0; child < group.getChildCount() && pending.size() < 1800; child++) {
                            pending.add(group.getChildAt(child));
                        }
                    }
                }
                String value = "artist=" + artistName
                        + "; root=" + root.getWidth() + "x" + root.getHeight()
                        + "; hero=" + host.getClass().getSimpleName()
                        + "@" + hostBounds.toShortString()
                        + "; exact=" + matches
                        + "; visible=" + visibleMatches
                        + "; inHero=" + heroMatches
                        + "; visibleInHero=" + visibleHeroMatches
                        + "; " + (report.length() == 0 ? "none found" : report);
                if (value.length() > 4200) value = value.substring(0, 4200);
                setProgress("morphe_apple_artist_logos_progress_titles", value);
                Log.w(TAG, "DIAG artist-title hierarchy " + value);
            } catch (Throwable error) {
                Log.w(TAG, "artist-title hierarchy trace failed", error);
            }
        };
        if (!root.post(inspect)) inspect.run();
    }

    private static void onArtistHeaderBound(Object presenter, String titleField) {
        if (presenter == null) return;
        View host = readViewField(presenter, "f");
        TextView presenterTitle = readTextViewField(presenter, titleField);

        // Ljcn.G is the title view identified in the target APK presenter field table. Do not
        // replace it with a heuristic match from the host hierarchy: that host
        // contains multiple text views and can include title-like labels layered
        // over the hero artwork. A duplicate match is not proof of title identity.
        if (!(host instanceof ViewGroup) || presenterTitle == null
                || !isDescendantOf(presenterTitle, host)) {
            setDiagnosticStatus("Ljcn presenter title rejected: host="
                    + (host instanceof ViewGroup)
                    + "; titleField=" + (presenterTitle != null)
                    + "; titleInsideHost=" + (presenterTitle != null && isDescendantOf(presenterTitle, host))
                    + ". No logo placed.");
            Log.w(TAG, "DIAG Ljcn presenter title rejected; refusing hierarchy fallback");
            return;
        }

        String artistName = presenterTitle.getText() == null
                ? "" : presenterTitle.getText().toString().trim();
        int[] screen = new int[2];
        presenterTitle.getLocationOnScreen(screen);
        String resourceName = "no-id";
        try {
            if (presenterTitle.getId() != View.NO_ID) {
                resourceName = presenterTitle.getResources().getResourceEntryName(presenterTitle.getId());
            }
        } catch (Throwable ignored) {
            resourceName = "unresolved-id-" + presenterTitle.getId();
        }

        Log.w(TAG, "DIAG Ljcn authoritative-title field=" + titleField
                + " view=" + presenterTitle.getClass().getName()
                + " id=" + resourceName
                + " text=" + artistName
                + " screen=" + screen[0] + "," + screen[1]
                + " size=" + presenterTitle.getWidth() + "x" + presenterTitle.getHeight());
        setDiagnosticStatus("Ljcn presenter title: " + artistName
                + "; id=" + resourceName
                + "; screenY=" + screen[1]
                + "; size=" + presenterTitle.getWidth() + "x" + presenterTitle.getHeight());
        bindResolvedHeaderViews(presenter, host, presenterTitle, "Ljcn");
    }

    /** Shared binding path; both presenter variants retain the existing overlay renderer. */
    private static void bindResolvedHeaderViews(Object presenter, View host, TextView title, String source) {
        if (presenter == null || !(host instanceof ViewGroup) || title == null
                || title.getText() == null || title.getText().toString().trim().isEmpty()) {
            setDiagnosticStatus(source + " header fields unresolved: host="
                    + (host instanceof ViewGroup) + ", title=" + (title != null));
            return;
        }

        final String browseId;
        final long generation;
        final Object queuedResponse;
        final boolean waitingForRoute;
        String artistName = title.getText().toString().trim();
        recordArtistTitleHierarchy(host, artistName);
        // Prefer the independently verified Justice cross-service identity even
        // when YTM has already published a different or recommendation-derived UC ID.
        if ("justice".equalsIgnoreCase(artistName)) {
            String verifiedJusticeId = knownArtistBrowseId(artistName, routeGeneration);
            String currentId;
            synchronized (LOCK) { currentId = activeBrowseId; }
            if (!verifiedJusticeId.equals(currentId)) {
                Log.i(TAG, "overriding unverified route identity with verified Justice channel ID");
                setActiveBrowseId(verifiedJusticeId);
            }
        }
        synchronized (LOCK) {
            browseId = activeBrowseId;
            generation = routeGeneration;
            waitingForRoute = routeTransitionPending;
            if (browseId == null || waitingForRoute) {
                if ("Ljcc".equals(source)) pendingAlternateArtistPresenter = new WeakReference<>(presenter);
                else pendingArtistPresenter = new WeakReference<>(presenter);
                queuedResponse = pendingBrowseResponse == null ? null : pendingBrowseResponse.get();
            } else {
                queuedResponse = null;
            }
        }
        if (waitingForRoute) {
            setDiagnosticStatus(source + " header queued until YTM publishes the destination artist route.");
            return;
        }
        if (browseId == null) {
            setDiagnosticStatus(source + " header queued: resolving channel ID against exact artist title.");
            if (queuedResponse != null) {
                final String queuedArtistName = artistName;
                final Object responseForIdentity = queuedResponse;
                CATALOGUE_WORKER.execute(() -> runWorkerSafely(() -> {
                    ArtistBrowseIdIntrospector.Result identity =
                            ArtistBrowseIdIntrospector.extract(responseForIdentity, queuedArtistName);
                    synchronized (LOCK) {
                        if (generation != routeGeneration || activeBrowseId != null
                                || pendingBrowseResponse == null
                                || pendingBrowseResponse.get() != responseForIdentity) return;
                    }
                    if (identity.browseId != null) {
                        Log.i(TAG, "artist-scoped channel identity recovered; artist="
                                + queuedArtistName + "; scopedCandidates=" + identity.artistScopedCount
                                + "; nodes=" + identity.nodesScanned);
                        setProgress(ARTIST_ID_KEY, "Detected from artist-title subtree: " + identity.browseId);
                        setDiagnosticStatus("Artist channel ID recovered from the matching title/navigation subtree.");
                        setActiveBrowseId(identity.browseId);
                    } else {
                        setProgress(ARTIST_ID_KEY, "No unique UC ID beside artist title; using exact-name fallback.");
                        setDiagnosticStatus("No UC channel ID was exposed for " + queuedArtistName
                                + "; trying a unique exact Apple artist-name match instead.");
                        setActiveBrowseId(knownArtistBrowseId(queuedArtistName, generation));
                    }
                }));
            } else {
                // The presenter callback itself identifies an artist page. When
                // YTM exposes no UC ID or browse response, use a generation-scoped
                // name key; Apple lookup still requires a unique exact artist match.
                setProgress(ARTIST_ID_KEY, "No UC ID or browse response; using exact-name fallback.");
                setDiagnosticStatus("Artist page detected without a UC ID; trying exact Apple artist name: "
                        + artistName);
                setActiveBrowseId(knownArtistBrowseId(artistName, generation));
            }
            return;
        }


        Log.i(TAG, source + " artist header captured; root=" + host.getClass().getName()
                + ", titleView=" + title.getClass().getName());
        setProgress(ARTIST_KEY, artistName);
        setDiagnosticStatus(source + " header found: artist=" + artistName
                + "; host=" + host.getClass().getSimpleName()
                + "; titleBounds=" + title.getWidth() + "x" + title.getHeight());

        final BoundHeader currentHeader;
        synchronized (LOCK) {
            if (generation != routeGeneration || !browseId.equals(activeBrowseId)) return;
            currentHeader = new BoundHeader(
                    browseId, generation, new WeakReference<>(host),
                    new WeakReference<>(title), artistName
            );
            lastBoundHeader = currentHeader;
        }
        ensureHeaderAttachListener(host, generation);

        // A returning artist may reuse the same attached header without an
        // attach-state transition. Reapply that artist's cached bitmap on every
        // fresh presenter bind instead of relying exclusively on onViewAttached.
        final Bitmap cachedBitmap;
        synchronized (LOCK) {
            cachedBitmap = cachedLogoBitmaps.get(artistBitmapCacheKey(artistName));
        }
        if (cachedBitmap != null) {
            boolean posted = host.post(() -> {
                if (isCurrentBinding(browseId, generation, host, title)) {
                    renderLogo(currentHeader, title, cachedBitmap);
                    return;
                }
                // A cached hit must not become a dead end when a presenter rebind
                // supersedes this callback before it reaches the UI thread.
                retryHeaderAfterCachedRender(generation);
            });
            if (posted) {
                setProgress(DISPLAY_KEY, "Restoring cached logo for returning artist…");
                setDiagnosticStatus("Restoring cached Apple logo on presenter rebind: " + artistName);
                return;
            }
            // View.post() can fail when its view/handler is no longer usable.
            retryHeaderAfterCachedRender(generation);
        }

        host.post(() -> {
            if (isCurrentBinding(browseId, generation, host, title)
                    && (activeLogoView == null || activeLogoView.get() == null)) {
                title.setVisibility(View.VISIBLE);
                setArtistTitleVisibility(host, artistName, View.VISIBLE);
            }
        });
        maybeResolveAndRender(generation);
    }

    /**
     * YTM can detach and later reuse the same artist header view while navigating
     * between artist pages. A ViewOverlay is cleared with its host on detach, so
     * release the lookup gate then resolve/render again when that header reattaches.
     */
    private static void ensureHeaderAttachListener(View host, long generation) {
        synchronized (LOCK) {
            View previous = lifecycleHost == null ? null : lifecycleHost.get();
            if (previous == host && headerAttachListener != null
                    && lifecycleGeneration == generation) return;
            if (previous != null && headerAttachListener != null) {
                previous.removeOnAttachStateChangeListener(headerAttachListener);
            }
            lifecycleHost = new WeakReference<>(host);
            lifecycleGeneration = generation;
            headerAttachListener = new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) {
                    if (view != host) return;
                    // Let the reused collapsing header finish its attach/layout pass
                    // before measuring the hero artwork for the returning artist.
                    view.postOnAnimation(() -> view.postOnAnimation(() -> {
                        if (!isCurrentHostForGeneration(host, generation)) return;
                        BoundHeader header;
                        Bitmap cached;
                        synchronized (LOCK) {
                            header = lastBoundHeader;
                            cached = header == null ? null : cachedLogoBitmaps.get(artistBitmapCacheKey(header.artistName));
                        }
                        if (header != null && cached != null) {
                            View headerHost = header.host.get();
                            TextView headerTitle = header.title.get();
                            if (headerHost == host && headerTitle != null
                                    && isCurrentBinding(header.browseId, generation, host, headerTitle)) {
                                renderLogo(header, headerTitle, cached);
                                return;
                            }
                        }
                        maybeResolveAndRender(generation);
                    }));
                }

                @Override public void onViewDetachedFromWindow(View view) {
                    if (view != host) return;
                    if (isCurrentHostForGeneration(host, generation)) {
                        removeActiveLogo();
                        releaseLookup(generation);
                    }
                }
            };
            host.addOnAttachStateChangeListener(headerAttachListener);
        }
    }

    private static boolean isCurrentHostForGeneration(View host, long generation) {
        synchronized (LOCK) {
            return generation == routeGeneration && lastBoundHeader != null
                    && lastBoundHeader.generation == generation
                    && lastBoundHeader.host.get() == host;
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
        return browseId.trim().matches("UC[A-Za-z0-9_-]{22}");
    }

    /** Internal fallback identity; only used after an exact artist-title match. */
    private static boolean isArtistIdentityKey(String value) {
        return isArtistBrowseId(value)
                || (value != null && value.trim().matches("NAME:[a-f0-9]+"));
    }

    /**
     * Stable across leaving and reopening the same artist page. The resolver
     * still requires an exact, unambiguous Apple artist match before showing a logo.
     */
    private static String artistNameFallbackKey(String artistName, long generation) {
        String normalized = artistName == null ? "" : artistName.trim().toLowerCase(java.util.Locale.ROOT);
        return "NAME:" + Integer.toHexString(normalized.hashCode());
    }

    /**
     * Bitmap reuse follows the exact artist title, not YTM's route token. YTM can
     * expose a UC channel ID on one visit and only the artist-title fallback on
     * the next visit to the same page (notably after artist-to-artist navigation).
     * This key is used only for a bitmap already obtained from the resolver's
     * exact, unambiguous Apple artist match.
     */
    private static String artistBitmapCacheKey(String artistName) {
        String normalized = artistName == null ? "" : artistName.trim().toLowerCase(java.util.Locale.ROOT);
        // Keep the full normalized identity: String.hashCode() can collide and
        // must never let one artist inherit another artist's wordmark.
        return "ARTIST:" + normalized;
    }

    /** Known cross-service identity for the French electronic duo Justice. */
    private static String knownArtistBrowseId(String artistName, long generation) {
        if (artistName != null && "justice".equalsIgnoreCase(artistName.trim())) {
            return "UCcJLC91v0A0iD-CMUWdZkig";
        }
        return artistNameFallbackKey(artistName, generation);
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
                Rect visibleBounds = new Rect();
                if (text != null && artistName.equals(text.toString().trim())
                        && candidate.getWidth() > 0 && candidate.getHeight() > 0
                        && candidate.isAttachedToWindow()
                        && candidate.getGlobalVisibleRect(visibleBounds)
                        && visibleBounds.width() > 0 && visibleBounds.height() > 0) {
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
            setProgress(DISPLAY_KEY, "Disabled in Appearance");
            setDiagnosticStatus("Artist logos disabled in Appearance settings.");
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
            } else if (activeBrowseResponse == null || responseGeneration != generation
                    || !activeBrowseId.equals(responseBrowseId)) {
                // Artist header factories can run before BrowseController publishes the
                // parsed response. Do not spend the route's one lookup on an empty
                // catalogue; onBrowseResponseBound will retry after extraction completes.
                gate = "waiting for artist browse response";
            } else if (catalogueExtractionPending) {
                gate = "waiting for artist catalogue extraction";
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
        Log.i(TAG, "resolve started; artist=" + header.artistName
                + ", catalogueTitles=" + titles.size());
        setProgress(APPLE_KEY, "Searching Apple Music…");
        setProgress(DISPLAY_KEY, "Waiting for Apple result");
        setDiagnosticStatus("Apple lookup started: " + header.artistName);

        LOGO_WORKER.execute(() -> runWorkerSafely(() -> {
            AppleArtistLogoResolver.Result result =
                    LOGO_RESOLVER.resolve(header.browseId, header.artistName, titles);
            if (result == null || result.logoUrl == null || result.logoUrl.isEmpty()) {
                String resolverReason = LOGO_RESOLVER.getLastDiagnostic();
                Log.w(TAG, "Apple resolver returned no logo; artist=" + header.artistName
                        + "; reason=" + resolverReason);
                restoreArtistTitle(header);
                setProgress(APPLE_KEY, "No logo: " + resolverReason);
                setProgress(DISPLAY_KEY, "Not displayed — artist name remains visible");
                setDiagnosticStatus("Apple lookup failed for " + header.artistName + ": " + resolverReason);
                releaseLookup(generation);
                return;
            }
            setProgress(APPLE_KEY, "Verified logo found");
            setProgress(DISPLAY_KEY, "Downloading logo image…");
            setDiagnosticStatus("Apple logo found; downloading image: " + header.artistName);
            Bitmap bitmap = downloadLogo(result.logoUrl);
            if (bitmap == null) {
                Log.w(TAG, "logo image download/decode failed");
                restoreArtistTitle(header);
                setProgress(DISPLAY_KEY, "Failed — artist name remains visible");
                setDiagnosticStatus("Apple logo found, but image download/decode failed.");
                releaseLookup(generation);
                return;
            }

            synchronized (LOCK) {
                if (header.generation == routeGeneration && header.browseId.equals(activeBrowseId)) {
                    cachedLogoBitmaps.put(artistBitmapCacheKey(header.artistName), bitmap);
                    while (cachedLogoBitmaps.size() > 12) {
                        String oldest = cachedLogoBitmaps.keySet().iterator().next();
                        cachedLogoBitmaps.remove(oldest);
                    }
                }
            }
            View host = header.host.get();
            TextView title = header.title.get();
            if (host == null || title == null || !isCurrentBinding(header.browseId,
                    header.generation, host, title)) {
                Log.w(TAG, "logo lookup completed after presenter rebind; retargeting decoded bitmap");
                setProgress(DISPLAY_KEY, "Logo found — restoring on current artist header…");
                setDiagnosticStatus("Logo downloaded; presenter changed during lookup, applying to its current binding.");
                renderBitmapOnCurrentHeader(header, bitmap);
                return;
            }

            boolean posted = host.post(() -> {
                if (!isArtistLogosEnabled()
                        || !isCurrentBinding(header.browseId, header.generation, host, title)
                        || title.getParent() == null) {
                    Log.w(TAG, "logo presenter changed before UI render; retargeting decoded bitmap");
                    setDiagnosticStatus("Logo downloaded; UI binding changed, retrying on current artist header.");
                    renderBitmapOnCurrentHeader(header, bitmap);
                    return;
                }
                renderLogo(header, title, bitmap);
            });
            if (!posted) {
                Log.w(TAG, "logo host rejected UI post; retargeting decoded bitmap");
                setDiagnosticStatus("Logo downloaded; host rejected post, retrying current artist header.");
                renderBitmapOnCurrentHeader(header, bitmap);
            }
        }));
    }

    /**
     * A logo lookup can finish after YouTube Music has rebound the same artist
     * presenter (for example, returning from the player or a playlist). The
     * result belongs to the artist, not to the obsolete TextView instance.
     * Re-target the decoded bitmap to the latest header for this route.
     */
    private static void renderBitmapOnCurrentHeader(BoundHeader previous, Bitmap bitmap) {
        if (previous == null || bitmap == null) return;
        final BoundHeader target;
        synchronized (LOCK) {
            if (previous.generation != routeGeneration
                    || !previous.browseId.equals(activeBrowseId)
                    || lastBoundHeader == null
                    || lastBoundHeader.generation != previous.generation) {
                return;
            }
            target = lastBoundHeader;
        }

        if (!AppleCatalogueMatcher.artistKey(previous.artistName)
                .equals(AppleCatalogueMatcher.artistKey(target.artistName))) {
            releaseLookup(previous.generation);
            maybeResolveAndRender(previous.generation);
            return;
        }

        View host = target.host.get();
        TextView title = target.title.get();
        if (host == null || title == null) {
            releaseLookup(previous.generation);
            return;
        }

        boolean posted = host.post(() -> host.postOnAnimation(() -> host.postOnAnimation(() -> {
            if (isArtistLogosEnabled() && host.isAttachedToWindow()
                    && title.isAttachedToWindow() && isCurrentBinding(target.browseId, target.generation, host, title)
                    && title.getParent() != null) {
                renderLogo(target, title, bitmap);
                return;
            }

            // Only chase a replacement when the presenter actually rebound.
            // If this exact binding is still current but not renderable, release
            // the gate so the next real bind/layout can retry without a loop.
            BoundHeader latest;
            synchronized (LOCK) {
                latest = lastBoundHeader;
            }
            if (latest != null && latest != target
                    && latest.generation == target.generation
                    && latest.browseId.equals(target.browseId)
                    && AppleCatalogueMatcher.artistKey(latest.artistName)
                        .equals(AppleCatalogueMatcher.artistKey(target.artistName))) {
                renderBitmapOnCurrentHeader(target, bitmap);
            } else {
                // This binding is still the latest one but is not renderable
                // (for example, its title view was detached). Do not spin a
                // lookup loop against the same dead view; the next real bind or
                // attach callback will retry from the decoded-bitmap cache.
                releaseLookup(target.generation);
            }
        })));
        if (!posted) {
            // The host is no longer able to accept UI work. Keep the decoded
            // bitmap cached and wait for the next presenter bind/attach.
            releaseLookup(target.generation);
        }
    }

    /** Retry the current header if a cached-render callback could not be applied. */
    private static void retryHeaderAfterCachedRender(long generation) {
        releaseLookup(generation);
        maybeResolveAndRender(generation);
    }

    /** Called by the Morphe switch when the user changes the feature state. */
    public static void onSettingChanged(boolean enabled) {
        if (!enabled) {
            removeActiveLogo();
            synchronized (LOCK) {
                lookupGeneration = -1L;
            }
            Log.i(TAG, "artist logos disabled in Morphe settings");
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
            setDiagnosticStatus("error: background task " + error.getClass().getSimpleName());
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

    /**
     * Render into the exact parent of the presenter-bound artist title.
     *
     * The overlay now shares the title's immediate parent, so Android applies
     * the same ancestor scrolling, scaling and collapsing-header transforms to
     * both. This avoids reconstructing coordinates in the distant hero host.
     */
    /**
     * The title TextView is not a reliable logo anchor: in the immersive artist
     * header it can sit over the portrait itself. The verified Ljcn host is
     * Lizx.f/header_info_container, a FrameLayout layered over the hero image.
     * Anchor the wordmark to the largest visible hero ImageView and add it to
     * that host's overlay, below the text/action region.
     */
    private static final class HeroImageAnchor {
        final ViewGroup overlayHost;
        final View artwork;
        final Rect bounds;

        HeroImageAnchor(ViewGroup overlayHost, View artwork, Rect bounds) {
            this.overlayHost = overlayHost;
            this.artwork = artwork;
            this.bounds = bounds;
        }
    }

    /**
     * Find the largest visible hero artwork and use its immediate ViewGroup
     * parent as the overlay host. The wordmark and artwork therefore share
     * the same scrolling/collapsing coordinate space.
     */
    private static HeroImageAnchor findHeroImageAnchor(ViewGroup host, View title) {
        View preferred = activeHeroArtwork == null ? null : activeHeroArtwork.get();
        if (preferred != null && preferred instanceof ImageView
                && preferred.isAttachedToWindow()
                && preferred.getVisibility() == View.VISIBLE && preferred.getAlpha() > 0.01f
                && preferred.getWidth() > 0 && preferred.getHeight() > 0
                && preferred.getParent() instanceof ViewGroup && isDescendantOf(preferred, host)
                && preferred.getWidth() > host.getWidth() / 3
                && preferred.getHeight() > host.getHeight() / 4) {
            Rect visible = new Rect();
            Rect bounds = new Rect(0, 0, preferred.getWidth(), preferred.getHeight());
            host.offsetDescendantRectToMyCoords(preferred, bounds);
            if (preferred.getGlobalVisibleRect(visible)
                    && bounds.intersect(0, 0, host.getWidth(), host.getHeight())
                    && bounds.width() > host.getWidth() / 3
                    && bounds.height() > host.getHeight() / 4) {
                return new HeroImageAnchor(host, preferred, bounds);
            }
        }
        ArrayList<View> pending = new ArrayList<>();
        pending.add(host);
        View bestImage = null;
        long bestScore = Long.MAX_VALUE;
        Rect titleBounds = new Rect(0, 0, title.getWidth(), title.getHeight());
        host.offsetDescendantRectToMyCoords(title, titleBounds);
        int titleCenterY = titleBounds.centerY();
        int maxTitleDistance = Math.max(title.getHeight() * 3, host.getHeight() / 5);
        for (int index = 0; index < pending.size() && index < 600; index++) {
            View view = pending.get(index);
            if (view instanceof ImageView && view != host
                    && view.isAttachedToWindow()
                    && view.getVisibility() == View.VISIBLE && view.getAlpha() > 0.01f
                    && view.getWidth() > host.getWidth() / 3
                    && view.getHeight() > host.getHeight() / 5
                    && view.getParent() instanceof ViewGroup && isDescendantOf(view, host)) {
                Rect visible = new Rect();
                Rect candidateBounds = new Rect(0, 0, view.getWidth(), view.getHeight());
                host.offsetDescendantRectToMyCoords(view, candidateBounds);
                int verticalDistance = Math.max(0,
                        Math.max(candidateBounds.top - titleBounds.bottom,
                                titleBounds.top - candidateBounds.bottom));
                if (verticalDistance <= maxTitleDistance
                        && view.getGlobalVisibleRect(visible)
                        && visible.width() > 0 && visible.height() > 0
                        && visible.width() > host.getWidth() / 3
                        && visible.height() > host.getHeight() / 5) {
                    long score = (long) verticalDistance * 100000L
                            + Math.abs(candidateBounds.centerY() - titleCenterY);
                    if (score < bestScore) {
                        bestImage = view;
                        bestScore = score;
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

        if (bestImage != null && bestImage.getParent() instanceof ViewGroup
                && isDescendantOf(bestImage, host)) {
            // Use one coordinate system for both the measured artwork rectangle
            // and the ViewOverlay. Mixing a nested image-parent rectangle with a
            // different overlay host can shift or enlarge the logo after rebinding.
            Rect bounds = new Rect(0, 0, bestImage.getWidth(), bestImage.getHeight());
            host.offsetDescendantRectToMyCoords(bestImage, bounds);
            if (bounds.intersect(0, 0, host.getWidth(), host.getHeight())
                    && bounds.width() > host.getWidth() / 3
                    && bounds.height() > host.getHeight() / 4) {
                return new HeroImageAnchor(host, bestImage, bounds);
            }
        }

        // Never substitute the whole presenter/header host for the artwork:
        // its bounds can be much larger than the hero image after YTM reuses a
        // header across artists. Waiting for a real artwork anchor is safer than
        // drawing an oversized wordmark outside the artwork container.
        return new HeroImageAnchor(host, null, new Rect());
    }

    private static void renderLogo(BoundHeader header, TextView title, Bitmap bitmap) {
        View hostView = header.host.get();
        if (!(hostView instanceof ViewGroup) || !isDescendantOf(title, hostView)) {
            Log.w(TAG, "logo placement skipped: presenter title is outside its hero host");
            setDiagnosticStatus("Image loaded, but presenter title is outside its hero host.");
            releaseLookup(header.generation);
            return;
        }
        ViewGroup heroHost = (ViewGroup) hostView;

        ImageView image = new ImageView(title.getContext());
        image.setImageDrawable(new BitmapDrawable(title.getResources(), bitmap));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setContentDescription(title.getText());
        image.setFocusable(false);
        image.setClickable(false);

        Runnable place = () -> {
            if (!isArtistLogosEnabled()
                    || !isCurrentBinding(header.browseId, header.generation, heroHost, title)
                    || heroHost.getWidth() <= 0 || heroHost.getHeight() <= 0
                    || title.getWidth() <= 0 || title.getHeight() <= 0
                    || bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0) {
                Log.w(TAG, "logo placement skipped: hero host or title binding is not ready");
                setDiagnosticStatus("Image loaded, but hero host or title binding was not ready.");
                releaseLookup(header.generation);
                return;
            }

            HeroImageAnchor anchor = findHeroImageAnchor(heroHost, title);
            if (anchor.artwork == null || anchor.bounds.width() <= 0 || anchor.bounds.height() <= 0) {
                setDiagnosticStatus("Logo ready, but waiting for the actual hero artwork view; artist text remains visible.");
                setProgress(DISPLAY_KEY, "Waiting for hero artwork anchor");
                releaseLookup(header.generation);
                return;
            }
            activeHeroArtwork = new WeakReference<>(anchor.artwork);
            ViewGroup overlayHost = anchor.overlayHost;
            Rect hero = anchor.bounds;
            float heroWidth = hero.width();
            float heroHeight = hero.height();
            float bitmapRatio = (float) bitmap.getWidth() / (float) bitmap.getHeight();
            // Keep the wordmark in the lower-left portion of the hero image,
            // away from faces typically centered in the artwork.
            float maxWidth = heroWidth * 0.72f;
            float maxHeight = heroHeight * 0.20f;
            float logoWidth = Math.min(maxWidth, maxHeight * bitmapRatio);
            float logoHeight = logoWidth / bitmapRatio;
            if (logoWidth < 1f || logoHeight < 1f) {
                setDiagnosticStatus("Image loaded, but hero image bounds were too small.");
                releaseLookup(header.generation);
                return;
            }

            // Keep the earlier vertical position: the lower adjustment covered
            // the listening statistics on some artist headers.
            int left = Math.round(hero.left + (heroWidth - logoWidth) / 2f);
            int bottom = Math.round(hero.bottom - heroHeight * 0.10f);
            int right = Math.round(left + logoWidth);
            int top = Math.round(bottom - logoHeight);
            image.layout(left, top, right, bottom);

            // Keep rendering idempotent: remove the previously tracked overlay
            // before attaching its replacement. A presenter can bind repeatedly
            // without a detach/attach transition, including for the same artist.
            ImageView previousImage = activeLogoView == null ? null : activeLogoView.get();
            ViewGroup previousParent = activeLogoParent == null ? null : activeLogoParent.get();
            View previousHost = activeLogoHost == null ? null : activeLogoHost.get();
            String previousArtist = activeLogoArtistName;
            if (previousImage != null) {
                ViewGroup removalParent = previousParent != null ? previousParent : overlayHost;
                removalParent.getOverlay().remove(previousImage);
            }
            if (previousHost != null && previousArtist != null
                    && (previousHost != heroHost || !previousArtist.equals(header.artistName))) {
                setArtistTitleVisibility(previousHost, previousArtist, View.VISIBLE);
            }

            overlayHost.getOverlay().add(image);

            // The presenter field can be a stale/secondary title TextView.
            // Hide the actual visible artist-name TextView found inside this
            // hero host, falling back to the presenter field only if needed.
            // YTM can keep multiple title TextViews alive in a reused header.
            // Hide every exact artist-name copy, not just the first visible match.
            setArtistTitleVisibility(heroHost, header.artistName, View.INVISIBLE);
            setCompactToolbarArtistTitleVisibility(heroHost, header.artistName, View.INVISIBLE);

            activeLogoView = new WeakReference<>(image);
            activeLogoTitle = new WeakReference<>(title);
            activeLogoHost = new WeakReference<>(heroHost);
            activeLogoArtistName = header.artistName;
            activeLogoParent = new WeakReference<>(overlayHost);
            setProgress(DISPLAY_KEY, "Displayed in hero-image overlay");
            setDiagnosticStatus("Displayed Apple artist logo in artwork-parent overlay: " + header.artistName
                    + "; heroBounds=" + hero + "; logoBounds=" + left + "," + top + ","
                    + (right - left) + "x" + (bottom - top));
            Log.w(TAG, "DIAG artwork-parent-overlay artist=" + header.artistName
                    + " overlayHost=" + overlayHost.getClass().getName()
                    + " heroBounds=" + hero + " logoBounds=" + left + "," + top
                    + "," + (right - left) + "x" + (bottom - top));
        };

        if (heroHost.getWidth() > 0 && heroHost.getHeight() > 0
                && title.getWidth() > 0 && title.getHeight() > 0) {
            place.run();
            return;
        }

        final View.OnLayoutChangeListener[] listener = new View.OnLayoutChangeListener[1];
        listener[0] = (view, left, top, right, bottom,
                       oldLeft, oldTop, oldRight, oldBottom) -> {
            if (heroHost.getWidth() <= 0 || heroHost.getHeight() <= 0
                    || title.getWidth() <= 0 || title.getHeight() <= 0) return;
            heroHost.removeOnLayoutChangeListener(listener[0]);
            place.run();
        };
        heroHost.addOnLayoutChangeListener(listener[0]);
        if (heroHost.getWidth() > 0 && heroHost.getHeight() > 0
                && title.getWidth() > 0 && title.getHeight() > 0) {
            heroHost.removeOnLayoutChangeListener(listener[0]);
            place.run();
        }
    }

    private static void restoreArtistTitle(BoundHeader header) {
        if (header == null) return;
        View host = header.host.get();
        TextView presenterTitle = header.title.get();
        if (host == null) return;
        Runnable restore = () -> {
            if (!isCurrentBinding(header.browseId, header.generation, host, presenterTitle)) return;
            if (presenterTitle != null) presenterTitle.setVisibility(View.VISIBLE);
            setArtistTitleVisibility(host, header.artistName, View.VISIBLE);
            setCompactToolbarArtistTitleVisibility(host, header.artistName, View.VISIBLE);
        };
        if (!host.post(restore)) restore.run();
    }

    /**
     * YTM's compact collapsing-toolbar title is outside the hero presenter host.
     * Hide only an exact artist-name match in the narrow top app-bar band; this
     * avoids touching same-named labels in shelves, tabs, or the mini-player.
     */
    private static void setCompactToolbarArtistTitleVisibility(
            View heroHost, String artistName, int visibility) {
        if (heroHost == null || artistName == null || artistName.trim().isEmpty()) return;
        View root = heroHost.getRootView();
        Rect hostRect = new Rect();
        heroHost.getGlobalVisibleRect(hostRect);
        if (hostRect.isEmpty()) return;
        int band = Math.round(160f * heroHost.getResources().getDisplayMetrics().density);
        int topLimit = hostRect.top + band;
        ArrayList<View> pending = new ArrayList<>();
        pending.add(root);
        for (int index = 0; index < pending.size() && index < 900; index++) {
            View view = pending.get(index);
            if (view instanceof TextView && !isDescendantOf(view, heroHost)) {
                CharSequence text = ((TextView) view).getText();
                int[] location = new int[2];
                view.getLocationOnScreen(location);
                int viewTop = location[1];
                int viewBottom = viewTop + view.getHeight();
                Rect visibleBounds = new Rect();
                boolean currentlyVisible = view.getVisibility() == View.VISIBLE
                        && view.getGlobalVisibleRect(visibleBounds)
                        && visibleBounds.width() > 0 && visibleBounds.height() > 0;
                boolean inToolbarBand = view.getWidth() > 0 && view.getHeight() > 0
                        && viewTop <= topLimit && viewBottom >= hostRect.top - band;
                if (text != null && artistName.equals(text.toString().trim())
                        && inToolbarBand
                        && (currentlyVisible || visibility == View.VISIBLE)) {
                    view.setVisibility(visibility);
                }
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int child = 0; child < group.getChildCount() && pending.size() < 900; child++) {
                    pending.add(group.getChildAt(child));
                }
            }
        }
    }

    private static void setArtistTitleVisibility(View root, String artistName, int visibility) {
        if (root == null || artistName == null || artistName.trim().isEmpty()) return;
        ArrayList<View> pending = new ArrayList<>();
        pending.add(root);
        for (int index = 0; index < pending.size() && index < 600; index++) {
            View view = pending.get(index);
            if (view instanceof TextView) {
                CharSequence text = ((TextView) view).getText();
                if (text != null && artistName.equals(text.toString().trim())) view.setVisibility(visibility);
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int child = 0; child < group.getChildCount() && pending.size() < 600; child++) {
                    pending.add(group.getChildAt(child));
                }
            }
        }
    }

    private static void removeActiveLogo() {
        final ImageView image = activeLogoView == null ? null : activeLogoView.get();
        final TextView title = activeLogoTitle == null ? null : activeLogoTitle.get();
        final View host = activeLogoHost == null ? null : activeLogoHost.get();
        final String artistName = activeLogoArtistName;
        final ViewGroup parent = activeLogoParent == null ? null : activeLogoParent.get();
        activeLogoView = null;
        activeLogoTitle = null;
        activeLogoHost = null;
        activeLogoArtistName = null;
        activeLogoParent = null;

        if (image == null && title == null && host == null) return;

        // Route callbacks are not guaranteed to run on Android's main thread.
        // Remove the old overlay on main immediately when possible, so a returning
        // artist cannot render before its previous overlay has been cleared.
        Runnable cleanup = () -> {
            if (image != null && parent != null) parent.getOverlay().remove(image);
            if (host != null && artistName != null) {
                // Do not let delayed cleanup from the previous route reveal text
                // over a newer logo rendered into the same reused header.
                ImageView currentImage = activeLogoView == null ? null : activeLogoView.get();
                View currentHost = activeLogoHost == null ? null : activeLogoHost.get();
                boolean ownedByCurrentLogo = currentImage != null && currentHost == host
                        && artistName.equals(activeLogoArtistName);
                if (!ownedByCurrentLogo) {
                    setArtistTitleVisibility(host, artistName, View.VISIBLE);
                    setCompactToolbarArtistTitleVisibility(host, artistName, View.VISIBLE);
                }
            } else if (title != null) {
                title.setVisibility(View.VISIBLE);
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) cleanup.run();
        else new Handler(Looper.getMainLooper()).post(cleanup);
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
