package app.morphe.extension.music.patches.appleartistlogo;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recovers an artist channel ID from the artist's own title/navigation subtree.
 * Related-artist IDs elsewhere in the browse response are not accepted.
 */
final class ArtistBrowseIdIntrospector {
    private static final Pattern CANONICAL_CHANNEL_URL = Pattern.compile(
            "(?i)(?:https?://)?(?:music\\.)?(?:www\\.)?youtube\\.com/channel/(UC[A-Za-z0-9_-]{22})(?:[/?#]|$)");
    private static final Pattern CHANNEL_ID = Pattern.compile("UC[A-Za-z0-9_-]{22}");
    private static final int MAX_NODES = 12000;
    private static final int MAX_DEPTH = 22;

    private ArtistBrowseIdIntrospector() { }

    static Result extract(Object response) {
        return extract(response, null);
    }

    static Result extract(Object response, String artistName) {
        if (response == null) return new Result(null, 0, 0, 0);
        State state = new State(artistName);
        Node result = scan(response, 0, state);
        Set<String> candidates = new LinkedHashSet<>(state.canonicalIds);
        if (result != null) candidates.addAll(result.artistScopedIds);
        String selected = candidates.size() == 1 ? candidates.iterator().next() : null;
        return new Result(selected, candidates.size(), state.nodes, result == null ? 0 : result.artistScopedIds.size());
    }

    private static Node scan(Object value, int depth, State state) {
        if (value == null || depth > MAX_DEPTH || state.nodes++ >= MAX_NODES) return Node.EMPTY;
        if (value instanceof CharSequence) {
            String text = value.toString().trim();
            boolean name = state.artistKey != null && text.equalsIgnoreCase(state.artistName);
            Set<String> ids = new LinkedHashSet<>();
            Matcher url = CANONICAL_CHANNEL_URL.matcher(text);
            while (url.find()) {
                ids.add(url.group(1));
                state.canonicalIds.add(url.group(1));
            }
            if (CHANNEL_ID.matcher(text).matches()) ids.add(text);
            return new Node(name, ids, Collections.<String>emptySet());
        }
        if (value instanceof Number || value instanceof Boolean
                || value instanceof Character || value instanceof Enum<?>) return Node.EMPTY;
        if (state.visited.put(value, Boolean.TRUE) != null) return Node.EMPTY;

        Set<String> ids = new LinkedHashSet<>();
        Set<String> scoped = new LinkedHashSet<>();
        boolean hasName = false;
        if (value instanceof Map<?, ?>) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                Node keyNode = scan(entry.getKey(), depth + 1, state);
                Node valueNode = scan(entry.getValue(), depth + 1, state);
                hasName |= keyNode.hasArtistName || valueNode.hasArtistName;
                ids.addAll(keyNode.channelIds);
                ids.addAll(valueNode.channelIds);
                scoped.addAll(keyNode.artistScopedIds);
                scoped.addAll(valueNode.artistScopedIds);
                if (state.nodes >= MAX_NODES) break;
            }
        } else if (value instanceof Iterable<?>) {
            for (Object child : (Iterable<?>) value) {
                Node node = scan(child, depth + 1, state);
                hasName |= node.hasArtistName;
                ids.addAll(node.channelIds);
                scoped.addAll(node.artistScopedIds);
                if (state.nodes >= MAX_NODES) break;
            }
        } else if (value.getClass().isArray()) {
            int length = Math.min(Array.getLength(value), 4096);
            for (int i = 0; i < length; i++) {
                Node node = scan(Array.get(value, i), depth + 1, state);
                hasName |= node.hasArtistName;
                ids.addAll(node.channelIds);
                scoped.addAll(node.artistScopedIds);
                if (state.nodes >= MAX_NODES) break;
            }
        } else if (!isFrameworkType(value.getClass())) {
            // YTM browse responses can be obfuscated app-model wrappers rather than
            // GeneratedMessageLite subclasses. The protobuf-only gate returned after
            // one node for such wrappers and never inspected their fields.
            for (Class<?> type = value.getClass(); type != null && !isFrameworkType(type);
                    type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()
                            || field.isSynthetic() || field.getName().equals("unknownFields")
                            || field.getName().startsWith("memoized")) continue;
                    try {
                        field.setAccessible(true);
                        Object child = field.get(value);
                        if (child == null) continue;
                        Node node = scan(child, depth + 1, state);
                        hasName |= node.hasArtistName;
                        ids.addAll(node.channelIds);
                        scoped.addAll(node.artistScopedIds);
                    } catch (Throwable ignored) {
                        // An inaccessible field is not identity evidence.
                    }
                    if (state.nodes >= MAX_NODES) break;
                }
                if (state.nodes >= MAX_NODES) break;
            }
        }
        // A browse ID is accepted only when it shares the smallest available
        // protobuf subtree with the exact visible artist name.
        if (hasName && ids.size() == 1) scoped.add(ids.iterator().next());
        return new Node(hasName, ids, scoped);
    }

    private static boolean isFrameworkType(Class<?> type) {
        String name = type.getName();
        return name.startsWith("java.") || name.startsWith("javax.")
                || name.startsWith("android.") || name.startsWith("androidx.")
                || name.startsWith("kotlin.") || name.startsWith("sun.")
                || name.startsWith("dalvik.") || name.startsWith("libcore.");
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
        final int artistScopedCount;

        Result(String id, int count, int nodes, int scopedCount) {
            browseId = id;
            canonicalUrlCount = count;
            nodesScanned = nodes;
            artistScopedCount = scopedCount;
        }
    }

    private static final class Node {
        static final Node EMPTY = new Node(false, Collections.<String>emptySet(), Collections.<String>emptySet());
        final boolean hasArtistName;
        final Set<String> channelIds;
        final Set<String> artistScopedIds;
        Node(boolean name, Set<String> ids, Set<String> scoped) {
            hasArtistName = name;
            channelIds = ids;
            artistScopedIds = scoped;
        }
    }

    private static final class State {
        final String artistName;
        final String artistKey;
        int nodes;
        final IdentityHashMap<Object, Boolean> visited = new IdentityHashMap<>();
        final Set<String> canonicalIds = new LinkedHashSet<>();
        State(String name) {
            artistName = name == null ? "" : name.trim();
            artistKey = artistName.isEmpty() ? null : artistName.toLowerCase(java.util.Locale.ROOT);
        }
    }
}
