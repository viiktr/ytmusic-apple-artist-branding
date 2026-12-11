package app.morphe.extension.music.patches.appleartistlogo;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts an artist channel ID only from the canonical channel URL embedded
 * in a YouTube Music browse response. Artist shelves can contain many other
 * UC IDs, so arbitrary browseId strings are deliberately not accepted.
 */
final class ArtistBrowseIdIntrospector {
    private static final Pattern CANONICAL_CHANNEL_URL = Pattern.compile(
            "(?i)(?:https?://)?(?:music\\.)?(?:www\\.)?youtube\\.com/channel/(UC[A-Za-z0-9_-]{22})(?:[/?#]|$)");
    private static final int MAX_NODES = 12000;
    private static final int MAX_DEPTH = 22;

    private ArtistBrowseIdIntrospector() { }

    static Result extract(Object response) {
        if (response == null) return new Result(null, 0, 0);
        State state = new State();
        scan(response, 0, state);
        String selected = state.candidates.size() == 1
                ? state.candidates.iterator().next() : null;
        return new Result(selected, state.candidates.size(), state.nodes);
    }

    private static void scan(Object value, int depth, State state) {
        if (value == null || depth > MAX_DEPTH || state.nodes++ >= MAX_NODES) return;
        if (value instanceof CharSequence) {
            Matcher matcher = CANONICAL_CHANNEL_URL.matcher(value.toString());
            while (matcher.find()) state.candidates.add(matcher.group(1));
            return;
        }
        if (value instanceof Number || value instanceof Boolean
                || value instanceof Character || value instanceof Enum<?>) return;
        if (state.visited.put(value, Boolean.TRUE) != null) return;

        if (value instanceof Iterable<?>) {
            for (Object child : (Iterable<?>) value) {
                scan(child, depth + 1, state);
                if (state.candidates.size() > 8) return;
            }
        } else if (value.getClass().isArray()) {
            int length = Math.min(Array.getLength(value), 4096);
            for (int i = 0; i < length; i++) {
                scan(Array.get(value, i), depth + 1, state);
                if (state.candidates.size() > 8) return;
            }
        } else if (isGeneratedMessage(value.getClass())) {
            for (Class<?> type = value.getClass(); type != null && isGeneratedLayer(type);
                    type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
                    try {
                        field.setAccessible(true);
                        Object child = field.get(value);
                        if (child != null) scan(child, depth + 1, state);
                    } catch (Throwable ignored) {
                        // A hidden protobuf field is not evidence of an artist identity.
                    }
                    if (state.candidates.size() > 8 || state.nodes >= MAX_NODES) return;
                }
            }
        }
    }

    private static boolean isGeneratedMessage(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            String name = current.getName();
            if ("com.google.protobuf.GeneratedMessageLite".equals(name)
                    || "com.google.protobuf.GeneratedMessageV3".equals(name)) return true;
        }
        return false;
    }

    private static boolean isGeneratedLayer(Class<?> type) {
        String name = type.getName();
        return name.startsWith("com.google.protobuf.")
                || isGeneratedMessage(type)
                || name.matches("[a-zA-Z_$][a-zA-Z0-9_$]*");
    }

    static final class Result {
        final String browseId;
        final int canonicalUrlCount;
        final int nodesScanned;

        Result(String id, int count, int nodes) {
            browseId = id;
            canonicalUrlCount = count;
            nodesScanned = nodes;
        }
    }

    private static final class State {
        int nodes;
        final IdentityHashMap<Object, Boolean> visited = new IdentityHashMap<>();
        final Set<String> candidates = new LinkedHashSet<>();
    }
}
