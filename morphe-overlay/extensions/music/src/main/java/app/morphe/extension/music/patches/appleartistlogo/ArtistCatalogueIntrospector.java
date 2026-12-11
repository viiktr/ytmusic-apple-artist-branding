package app.morphe.extension.music.patches.appleartistlogo;

import android.util.Log;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Bounded, reflection-only inspection of the generated browse protobuf.
 *
 * The target app's protobuf classes are obfuscated, so this deliberately does
 * not depend on their class or field names. It accepts a title only from the
 * smallest message subtree that also contains a YouTube video ID. This is a
 * conservative bridge until a captured artist-response fixture can pin the
 * exact renderer path.
 */
final class ArtistCatalogueIntrospector {
    private static final String TAG = "AppleArtistLogo";
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final int MAX_NODES = 6000;
    private static final int MAX_DEPTH = 18;
    private static final int MAX_TITLES = 300;

    private ArtistCatalogueIntrospector() { }

    static List<String> extract(Object response) {
        if (response == null) return Collections.emptyList();
        State state = new State();
        scan(response, 0, state);
        Log.i(TAG, "protobuf scan: nodes=" + state.nodes + ", generatedMessages="
                + state.generatedMessages + ", inaccessibleFields=" + state.inaccessibleFields
                + ", videoIdBranches=" + state.videoIdBranches + ", titleCandidates=" + state.titles.size());
        return new ArrayList<>(state.titles);
    }

    private static NodeResult scan(Object value, int depth, State state) {
        if (value == null || depth > MAX_DEPTH || state.nodes++ >= MAX_NODES) {
            return NodeResult.EMPTY;
        }
        if (value instanceof CharSequence) {
            String text = value.toString().trim();
            if (text.isEmpty()) return NodeResult.EMPTY;
            boolean video = VIDEO_ID.matcher(text).matches();
            return new NodeResult(video, video ? Collections.<String>emptyList()
                    : Collections.singletonList(text), false);
        }
        if (value instanceof Number || value instanceof Boolean || value instanceof Character
                || value instanceof Enum<?>) return NodeResult.EMPTY;
        if (state.visited.put(value, Boolean.TRUE) != null) return NodeResult.EMPTY;

        List<String> localStrings = new ArrayList<>();
        List<NodeResult> children = new ArrayList<>();
        boolean hasVideo = false;

        if (value instanceof Iterable<?>) {
            for (Object child : (Iterable<?>) value) {
                NodeResult result = scan(child, depth + 1, state);
                children.add(result);
                hasVideo |= result.hasVideo;
            }
        } else if (value.getClass().isArray()) {
            int length = Math.min(Array.getLength(value), MAX_TITLES * 8);
            for (int i = 0; i < length; i++) {
                NodeResult result = scan(Array.get(value, i), depth + 1, state);
                children.add(result);
                hasVideo |= result.hasVideo;
            }
        } else if (isGeneratedMessage(value.getClass())) {
            state.generatedMessages++;
            for (Class<?> type = value.getClass(); type != null && isGeneratedLayer(type);
                    type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
                    try {
                        field.setAccessible(true);
                        Object child = field.get(value);
                        if (child instanceof String || child instanceof CharSequence) {
                            String text = child.toString().trim();
                            if (!text.isEmpty()) {
                                if (VIDEO_ID.matcher(text).matches()) { hasVideo = true; state.videoIdBranches++; }
                                else localStrings.add(text);
                            }
                        } else if (child != null) {
                            NodeResult result = scan(child, depth + 1, state);
                            children.add(result);
                            hasVideo |= result.hasVideo;
                        }
                    } catch (Throwable ignored) {
                        state.inaccessibleFields++;
                        // Hidden/inaccessible implementation fields are skipped.
                    }
                }
            }
        } else {
            return NodeResult.EMPTY;
        }

        int childVideoBranches = 0;
        for (NodeResult child : children) if (child.hasVideo) childVideoBranches++;
        // A renderer row can keep videoId and title in sibling submessages.
        // Stop at the smallest common parent; a list containing multiple rows
        // is not treated as one track.
        if (hasVideo && childVideoBranches <= 1) {
            LinkedHashSet<String> candidates = new LinkedHashSet<>(localStrings);
            for (NodeResult child : children) candidates.addAll(child.texts);
            for (String candidate : candidates) {
                if (isPlausibleTrackTitle(candidate)) {
                    state.titles.add(candidate);
                    if (state.titles.size() >= MAX_TITLES) break;
                }
            }
        }

        List<String> all = new ArrayList<>(localStrings);
        for (NodeResult child : children) all.addAll(child.texts);
        return new NodeResult(hasVideo, all, true);
    }

    private static boolean isGeneratedMessage(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if ("com.google.protobuf.GeneratedMessageLite".equals(current.getName())
                    || "com.google.protobuf.GeneratedMessageV3".equals(current.getName())) return true;
        }
        return false;
    }

    private static boolean isGeneratedLayer(Class<?> type) {
        String name = type.getName();
        return name.startsWith("com.google.protobuf.")
                || isGeneratedMessage(type) || type.getName().matches("[a-zA-Z_$][a-zA-Z0-9_$]*");
    }

    private static boolean isPlausibleTrackTitle(String value) {
        String text = value.trim();
        if (text.length() < 2 || text.length() > 120) return false;
        if (text.startsWith("UC") || text.startsWith("http://") || text.startsWith("https://")) return false;
        if (text.matches("[A-Za-z0-9_-]{11}")) return false;
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        String[] labels = {"play all", "shuffle", "radio", "subscribe", "subscribed",
                "videos", "albums", "singles", "related artists", "popular", "latest release",
                "music videos", "more from"};
        for (String label : labels) if (lower.equals(label)) return false;
        return !text.contains("\n") && !text.contains("\r");
    }

    private static final class State {
        int nodes;
        int generatedMessages;
        int inaccessibleFields;
        int videoIdBranches;
        final IdentityHashMap<Object, Boolean> visited = new IdentityHashMap<>();
        final LinkedHashSet<String> titles = new LinkedHashSet<>();
    }

    private static final class NodeResult {
        static final NodeResult EMPTY = new NodeResult(false, Collections.<String>emptyList(), false);
        final boolean hasVideo;
        final List<String> texts;
        @SuppressWarnings("unused") final boolean traversed;

        NodeResult(boolean hasVideo, List<String> texts, boolean traversed) {
            this.hasVideo = hasVideo;
            this.texts = texts;
            this.traversed = traversed;
        }
    }
}
