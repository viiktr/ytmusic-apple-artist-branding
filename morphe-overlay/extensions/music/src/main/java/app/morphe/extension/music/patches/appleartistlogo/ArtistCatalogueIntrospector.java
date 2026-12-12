package app.morphe.extension.music.patches.appleartistlogo;

import android.util.Log;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Bounded, reflection-only inspection of the generated browse protobuf.
 *
 * The target app's protobuf classes are obfuscated, so this deliberately does
 * not depend on their class or field names. It accepts a title only from the
 * smallest message subtree that also contains a YouTube catalogue item ID. This is a
 * conservative bridge until a captured artist-response fixture can pin the
 * exact renderer path.
 */
final class ArtistCatalogueIntrospector {
    private static final String TAG = "AppleArtistLogo";
    private static final Pattern CATALOGUE_ITEM_ID = Pattern.compile("(?:[A-Za-z0-9_-]{11}|MPRE[A-Za-z0-9_-]{4,})");
    // The captured artist response has a large continuation/metadata subtree before its
    // catalogue rows. The previous DFS budget stopped before reaching the item-ID
    // fields observed in the breadth-first schema trace.
    private static final int MAX_NODES = 100000;
    // Per-section budget for the structured pass, and a hard cap on elements read from
    // any single collection. The captured response contains collections of 800-5000+
    // metadata elements that are never catalogue rows.
    private static final int SECTION_NODE_BUDGET = 15000;
    private static final int MAX_COLLECTION_ELEMENTS = 600;
    private static final int MAX_DEPTH = 24;
    private static final int MAX_TITLES = 300;
    private static final int MAX_TEXTS_PER_NODE = 1024;
    private static volatile String lastDiagnostics = "Not scanned";

    static String getLastDiagnostics() { return lastDiagnostics; }

    private ArtistCatalogueIntrospector() { }

    static List<String> extract(Object response) {
        if (response == null) return Collections.emptyList();
        State state = new State();
        // Structured pass: scan only the browse sections located by their known protobuf
        // path, each with its own budget, so metadata branches cannot starve the catalogue.
        List<Object> sections = locateSections(response);
        state.sectionsFound = sections.size();
        StringBuilder sectionTrace = new StringBuilder();
        int sectionIndex = 0;
        for (Object section : sections) {
            int nodesBefore = state.nodes;
            int idsBefore = state.catalogueIdBranches;
            int titlesBefore = state.titles.size();
            state.limit = state.nodes + SECTION_NODE_BUDGET;
            scan(section, 1, state);
            if (sectionTrace.length() < 1500) {
                if (sectionTrace.length() > 0) sectionTrace.append(" | ");
                sectionTrace.append("#").append(sectionIndex)
                        .append(":").append(section == null ? "null" : section.getClass().getSimpleName())
                        .append(" nodes+").append(state.nodes - nodesBefore)
                        .append(" ids+").append(state.catalogueIdBranches - idsBefore)
                        .append(" titles+").append(state.titles.size() - titlesBefore);
            }
            sectionIndex++;
        }
        state.sectionTitles = state.titles.size();
        if (state.titles.isEmpty()) {
            // Fallback for pages whose layout differs from the traced one. Root fields are
            // ordered so the section container is read before metadata-heavy branches.
            state.fallbackUsed = true;
            state.visited.clear();
            state.limit = state.nodes + MAX_NODES;
            scan(response, 0, state);
        }
        StringBuilder sample = new StringBuilder();
        int shown = 0;
        for (String title : state.titles) {
            if (shown++ >= 5) break;
            if (sample.length() > 0) sample.append(" | ");
            sample.append("[len=").append(title.length()).append("] \"")
                    .append(title.replace("\\n", " ").replace("\\r", " ")).append("\"");
        }
        lastDiagnostics = "root=" + response.getClass().getName() + ", fields=" + describeRoot(response)
                + ", shape=" + describeShape(response) + ", nodes=" + state.nodes + (state.nodes >= state.limit ? " (scan limit reached)" : "")
                + ", sections=" + state.sectionsFound + ", sectionTitles=" + state.sectionTitles
                + ", fallback=" + state.fallbackUsed + ", messages=" + state.generatedMessages
                + ", wrappers=" + state.wrapperObjects + ", inaccessible=" + state.inaccessibleFields
                + ", strings=" + state.charSequences + ", ByteStrings=" + state.byteStringsDecoded
                + ", item-ID branches=" + state.catalogueIdBranches + ", titles=" + state.titles.size()
                + ", sectionTrace=[" + sectionTrace + "]"
                + (sample.length() == 0 ? "" : "; sample: " + sample)
                + "; rowShape=" + rowShape(sections);
        Log.i(TAG, "browse scan: " + lastDiagnostics);
        return new ArrayList<>(state.titles);
    }

    /** A compact root-field map helps identify the obfuscated response container. */
    private static String describeRoot(Object root) {
        StringBuilder out = new StringBuilder("[");
        int shown = 0;
        for (Class<?> type = root.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) continue;
                if (shown++ >= 10) return out.append("…]").toString();
                if (out.length() > 1) out.append(",");
                out.append(field.getName()).append(":");
                try {
                    field.setAccessible(true);
                    Object child = field.get(root);
                    if (child == null) out.append("null");
                    else {
                        out.append(child.getClass().getSimpleName());
                        if (child instanceof java.util.Collection<?>) {
                            out.append("(").append(((java.util.Collection<?>) child).size()).append(")");
                        } else if (child instanceof Map<?, ?>) {
                            out.append("(").append(((Map<?, ?>) child).size()).append(")");
                        } else if (child.getClass().isArray()) {
                            out.append("(").append(Array.getLength(child)).append(")");
                        }
                    }
                } catch (Throwable ignored) {
                    out.append("?");
                }
            }
        }
        return out.append("]").toString();
    }

    /** Shallow field-shape trace, including a few elements inside repeated fields. */
    private static String describeShape(Object root) {
        StringBuilder out = new StringBuilder();
        IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        describeShapeNode(root, 0, out, seen, new int[]{0});
        return out.toString();
    }

    private static void describeShapeNode(Object value, int depth, StringBuilder out,
            IdentityHashMap<Object, Boolean> seen, int[] count) {
        if (value == null || depth > 4 || count[0] >= 48 || out.length() >= 2200
                || seen.put(value, Boolean.TRUE) != null) return;
        Class<?> cls = value.getClass();
        if (value instanceof Map<?, ?>) {
            Map<?, ?> map = (Map<?, ?>) value;
            out.append("Map(size=").append(map.size()).append(")[");
            int shown = 0;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (shown++ >= 3 || count[0] >= 48 || out.length() >= 2200) break;
                out.append("entry:");
                describeShapeNode(entry.getValue(), depth + 1, out, seen, count);
            }
            out.append("]");
            return;
        }
        if (value instanceof Iterable<?>) {
            Iterable<?> iterable = (Iterable<?>) value;
            out.append(cls.getSimpleName()).append("[");
            int shown = 0;
            for (Object child : iterable) {
                if (shown++ >= 3 || count[0] >= 48 || out.length() >= 2200) break;
                describeShapeNode(child, depth + 1, out, seen, count);
            }
            out.append("]");
            return;
        }
        if (cls.isArray()) {
            int length = Array.getLength(value);
            out.append(cls.getComponentType().getSimpleName()).append("[").append(length).append("]{");
            for (int i = 0; i < Math.min(length, 3) && count[0] < 48 && out.length() < 2200; i++) {
                describeShapeNode(Array.get(value, i), depth + 1, out, seen, count);
            }
            out.append("}");
            return;
        }
        if (value instanceof CharSequence || value instanceof Number || value instanceof Boolean
                || value instanceof Character || value instanceof Enum<?> || isFrameworkType(cls)
                || isByteString(cls.getName())) {
            out.append(cls.getSimpleName());
            return;
        }

        out.append("{").append(cls.getSimpleName()).append(":");
        count[0]++;
        int fields = 0;
        for (Class<?> type = cls; type != null && type != Object.class; type = type.getSuperclass()) {
            if (isFrameworkType(type)) continue;
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) continue;
                if (fields++ >= 12 || count[0] >= 48 || out.length() >= 2200) break;
                out.append(field.getName()).append("=");
                try {
                    field.setAccessible(true);
                    Object child = field.get(value);
                    if (child == null) {
                        out.append("null;");
                    } else {
                        describeShapeNode(child, depth + 1, out, seen, count);
                        out.append(";");
                    }
                } catch (Throwable ignored) {
                    out.append("?;");
                }
            }
        }
        out.append("}");
    }

    private static NodeResult scan(Object value, int depth, State state) {
        if (value == null || depth > MAX_DEPTH || state.nodes++ >= state.limit) {
            return NodeResult.EMPTY;
        }
        if (value instanceof CharSequence) {
            state.charSequences++;
            String text = value.toString().trim();
            if (text.isEmpty()) return NodeResult.EMPTY;
            boolean itemId = CATALOGUE_ITEM_ID.matcher(text).matches();
            return new NodeResult(itemId, itemId ? Collections.<String>emptyList()
                    : Collections.singletonList(text), false);
        }
        if (value instanceof Number || value instanceof Boolean || value instanceof Character
                || value instanceof Enum<?>) return NodeResult.EMPTY;
        // ByteString values also occur inside repeated fields, maps and arrays,
        // not only as direct fields on an obfuscated wrapper.
        String decodedByteString = decodeByteString(value, state);
        if (decodedByteString != null) {
            String text = decodedByteString.trim();
            if (text.isEmpty()) return NodeResult.EMPTY;
            boolean itemId = CATALOGUE_ITEM_ID.matcher(text).matches();
            return new NodeResult(itemId, itemId ? Collections.<String>emptyList()
                    : Collections.singletonList(text), false);
        }
        if (state.visited.put(value, Boolean.TRUE) != null) return NodeResult.EMPTY;

        List<String> localStrings = new ArrayList<>();
        List<NodeResult> children = new ArrayList<>();
        boolean hasItemId = false;

        if (value instanceof Map<?, ?>) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                NodeResult keyResult = scan(entry.getKey(), depth + 1, state);
                NodeResult valueResult = scan(entry.getValue(), depth + 1, state);
                children.add(keyResult);
                children.add(valueResult);
                hasItemId |= keyResult.hasItemId || valueResult.hasItemId;
                if (state.nodes >= state.limit) break;
            }
        } else if (value instanceof Iterable<?>) {
            int seenElements = 0;
            for (Object child : (Iterable<?>) value) {
                if (seenElements++ >= MAX_COLLECTION_ELEMENTS) break;
                NodeResult result = scan(child, depth + 1, state);
                children.add(result);
                hasItemId |= result.hasItemId;
                if (state.nodes >= state.limit) break;
            }
        } else if (value.getClass().isArray()) {
            int length = Math.min(Array.getLength(value), MAX_COLLECTION_ELEMENTS);
            for (int i = 0; i < length; i++) {
                NodeResult result = scan(Array.get(value, i), depth + 1, state);
                children.add(result);
                hasItemId |= result.hasItemId;
            }
        } else if (isInspectableObject(value.getClass())) {
            if (isGeneratedMessage(value.getClass())) state.generatedMessages++;
            else state.wrapperObjects++;
            for (Class<?> type = value.getClass(); type != null && type != Object.class;
                    type = type.getSuperclass()) {
                if (isFrameworkType(type)) continue;
                Field[] orderedFields = type.getDeclaredFields();
                // In the captured YTM artist response, the protobuf's first
                // declared fields are continuation/metadata-heavy. The schema
                // trace places the useful catalogue-bearing branches at root
                // fields m, z and g. Visit those first so a bounded traversal
                // reaches catalogue rows before spending its budget on metadata.
                if (depth == 0) {
                    Arrays.sort(orderedFields, Comparator.comparingInt(
                            field -> rootFieldPriority(field.getName())));
                }
                for (Field field : orderedFields) {
                    if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive() || field.isSynthetic()) continue;
                    if (isBookkeepingField(field.getName())) continue;
                    try {
                        field.setAccessible(true);
                        Object child = field.get(value);
                        String readable = readableString(child, state);
                        if (readable != null) {
                            String text = readable.trim();
                            if (!text.isEmpty()) {
                                // Protobuf renderers commonly store both videoId and title
                                // as scalar fields on the same row message. Treating every
                                // scalar as a plain string loses the ID evidence before the
                                // row is evaluated, because scalar fields are not traversed
                                // as child objects.
                                if (CATALOGUE_ITEM_ID.matcher(text).matches()) {
                                    hasItemId = true;
                                    state.catalogueIdBranches++;
                                } else if (localStrings.size() < MAX_TEXTS_PER_NODE) {
                                    localStrings.add(text);
                                }
                            }
                        } else if (child != null) {
                            NodeResult result = scan(child, depth + 1, state);
                            children.add(result);
                            hasItemId |= result.hasItemId;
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

        int childCatalogueBranches = 0;
        for (NodeResult child : children) if (child.hasItemId) childCatalogueBranches++;
        // A renderer row can keep videoId and title in sibling submessages.
        // Stop at the smallest common parent; a list containing multiple rows
        // is not treated as one track.
        if (hasItemId && childCatalogueBranches <= 1) {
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
        return new NodeResult(hasItemId, all, true);
    }

    private static int rootFieldPriority(String name) {
        // The device trace shows root.g holds the tab/section container, while root.m and
        // root.z hold very large metadata collections. Read the container first.
        if ("g".equals(name)) return 0;
        if ("d".equals(name)) return 1;
        if ("c".equals(name)) return 2;
        if ("m".equals(name) || "z".equals(name)) return 20;
        return 10;
    }

    /** Protobuf-lite bookkeeping that can never hold catalogue content. */
    private static boolean isBookkeepingField(String name) {
        return "unknownFields".equals(name) || name.startsWith("memoized");
    }

    /**
     * Locates the browse sections (shelves) by their position in the generated protobuf.
     * Observed in YouTube Music 9.47.53:
     *   alts.g.c.b[] (tabs) -> .c.i.c.h[] (sections)
     * Field names are obfuscated and specific to this app version, like the class names this
     * patch already fingerprints. Returns an empty list when the layout differs.
     */
    static List<Object> locateSections(Object root) {
        List<Object> sections = new ArrayList<>();
        Object tabs = readPath(root, "g", "c", "b");
        for (Object tab : elementsOf(tabs)) {
            Object sectionList = readPath(tab, "c", "i", "c");
            for (Object section : elementsOf(readPath(sectionList, "h"))) {
                if (section != null && sections.size() < 64) sections.add(section);
            }
        }
        return sections;
    }

    private static Object readPath(Object start, String... names) {
        Object current = start;
        for (String name : names) {
            if (current == null) return null;
            current = readFieldByName(current, name);
        }
        return current;
    }

    private static Object readFieldByName(Object target, String name) {
        for (Class<?> type = target.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            if (isFrameworkType(type)) continue;
            try {
                Field field = type.getDeclaredField(name);
                if (Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                // try the superclass
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static List<Object> elementsOf(Object collection) {
        List<Object> out = new ArrayList<>();
        if (collection instanceof Iterable<?>) {
            for (Object element : (Iterable<?>) collection) {
                if (out.size() >= 256) break;
                out.add(element);
            }
        }
        return out;
    }

    private static boolean isGeneratedMessage(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if ("com.google.protobuf.GeneratedMessageLite".equals(current.getName())
                    || "com.google.protobuf.GeneratedMessageV3".equals(current.getName())) return true;
        }
        return false;
    }



    /*
     * Browse callbacks may hand us an obfuscated YTM wrapper rather than the
     * protobuf root itself. Traverse app/model objects too, but avoid JDK and
     * Android framework graphs.
     */
    private static boolean isInspectableObject(Class<?> type) {
        if (isGeneratedMessage(type)) return true;
        return !isFrameworkType(type);
    }

    private static boolean isFrameworkType(Class<?> type) {
        String name = type.getName();
        return name.startsWith("java.") || name.startsWith("javax.")
                || name.startsWith("android.") || name.startsWith("androidx.")
                || name.startsWith("kotlin.") || name.startsWith("sun.")
                || name.startsWith("dalvik.") || name.startsWith("libcore.");
    }

    private static String readableString(Object value, State state) {
        if (value instanceof CharSequence) {
            state.charSequences++;
            return value.toString();
        }
        return decodeByteString(value, state);
    }

    private static String decodeByteString(Object value, State state) {
        if (value == null) return null;
        String name = value.getClass().getName();
        if (!isByteString(name)) return null;
        try {
            Object decoded = value.getClass().getMethod("toStringUtf8").invoke(value);
            if (decoded instanceof String) {
                state.byteStringsDecoded++;
                return (String) decoded;
            }
        } catch (Throwable ignored) {
            // Not a readable ByteString implementation; continue ordinary traversal.
        }
        return null;
    }

    private static boolean isByteString(String className) {
        return "com.google.protobuf.ByteString".equals(className)
                || className.startsWith("com.google.protobuf.ByteString$")
                || className.endsWith(".ByteString");
    }

    private static boolean isPlausibleTrackTitle(String value) {
        String text = value.trim();
        if (text.length() < 2 || text.length() > 120) return false;
        if (text.startsWith("UC") || text.startsWith("http://") || text.startsWith("https://")) return false;
        if (text.matches("[A-Za-z0-9_-]{11}")) return false;
        if (text.contains("\n") || text.contains("\r")) return false;

        String lower = text.toLowerCase(java.util.Locale.ROOT);
        String[] labels = {"play all", "shuffle", "radio", "subscribe", "subscribed",
                "videos", "albums", "singles", "related artists", "popular", "latest release",
                "music videos", "more from", "musicpremium", "browseidprefix",
                "femusichome", "browseid", "music home", "home music"};
        for (String label : labels) if (lower.equals(label)) return false;

        // Obfuscated browse wrappers expose internal keys and enum-like values
        // beside renderer text. These are overwhelmingly compact identifiers:
        // lower-case concatenations, camelCase keys, and mixed-case tokens such
        // as "HayaAO". Keep genuine one-word display titles (e.g. "Ride") but
        // reject identifier-shaped scalar metadata.
        if (!text.matches(".*[\\s].*")) {
            if (text.matches("[a-z][a-z0-9_-]*")) return false;
            if (text.matches("[a-z]+[A-Z][A-Za-z0-9]*")) return false;
            if (text.matches(".*[A-Z]{2,}.*")) return false;
            if (!text.matches("[A-Z][a-z]+(?:['’][A-Z]?[a-z]+)?")) return false;
        }
        return true;
    }

    private static String rowShape(List<Object> sections) {
        StringBuilder out = new StringBuilder();
        int si = 0;
        for (Object section : sections) {
            Object model = readFieldByName(section, "m");
            Object wrappers = model == null ? null : readFieldByName(model, "e");
            int wi = 0;
            for (Object wrapper : elementsOf(wrappers)) {
                Object shelf = readFieldByName(wrapper, "dP");
                if (shelf == null) continue;
                if (out.length() > 0) out.append(" | ");
                out.append("s").append(si).append("w").append(wi).append(":").append(shelf.getClass().getSimpleName());
                appendShape(out, "d", readFieldByName(shelf, "d"));
                Object ext = readFieldByName(shelf, "j");
                if (ext instanceof Map<?, ?>) {
                    for (Map.Entry<?, ?> e : ((Map<?, ?>) ext).entrySet()) {
                        out.append(" key=").append(keyShape(e.getKey()));
                        appendShape(out, "value", e.getValue());
                    }
                }
                wi++;
                if (out.length() > 5000) return out.toString();
            }
            si++;
        }
        return out.length() == 0 ? "none" : out.toString();
    }
    private static void appendShape(StringBuilder out, String name, Object value) {
        if (value == null) { out.append(" ").append(name).append("=null"); return; }
        List<Object> items = elementsOf(value);
        if (items.isEmpty() && !(value instanceof Iterable<?>) && !value.getClass().isArray()) { out.append(" ").append(name).append("=").append(value.getClass().getSimpleName()); return; }
        out.append(" ").append(name).append("[").append(items.size()).append("]=");
        for (int i = 0; i < Math.min(4, items.size()); i++) {
            Object item = items.get(i);
            out.append(i == 0 ? "" : ",").append(item == null ? "null" : item.getClass().getSimpleName());
            if (item != null && !(item instanceof Number) && !(item instanceof CharSequence) && !(item instanceof Iterable<?>) && !item.getClass().isArray()) {
                out.append("{"); int n = 0;
                for (Class<?> t = item.getClass(); t != null && t != Object.class && n < 8; t = t.getSuperclass()) {
                    if (isFrameworkType(t)) continue;
                    for (Field f : t.getDeclaredFields()) {
                        if (Modifier.isStatic(f.getModifiers()) || f.isSynthetic() || n >= 8) continue;
                        if (n++ > 0) out.append(",");
                        out.append(f.getName()).append(":");
                        try { f.setAccessible(true); Object v = f.get(item); out.append(v == null ? "null" : v.getClass().getSimpleName()); } catch (Throwable ignored) { out.append("?"); }
                    }
                }
                out.append("}");
            }
        }
    }
    private static String keyShape(Object key) {
        if (key == null) return "null";
        if (key instanceof Number) return key.getClass().getSimpleName() + "#" + key;
        StringBuilder out = new StringBuilder(key.getClass().getSimpleName()); int n = 0;
        for (Class<?> t = key.getClass(); t != null && t != Object.class && n < 3; t = t.getSuperclass()) {
            if (isFrameworkType(t)) continue;
            for (Field f : t.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers()) && f.getType() == int.class && n++ < 3) { try { f.setAccessible(true); out.append("#").append(f.getName()).append("=").append(f.getInt(key)); } catch (Throwable ignored) { } }
        }
        return out.toString();
    }
    private static final class State {
        int nodes;
        int limit = MAX_NODES;
        int sectionsFound;
        int sectionTitles;
        boolean fallbackUsed;
        int generatedMessages;
        int wrapperObjects;
        int inaccessibleFields;
        int catalogueIdBranches;
        int byteStringsDecoded;
        int charSequences;
        final IdentityHashMap<Object, Boolean> visited = new IdentityHashMap<>();
        final LinkedHashSet<String> titles = new LinkedHashSet<>();
    }

    private static final class NodeResult {
        static final NodeResult EMPTY = new NodeResult(false, Collections.<String>emptyList(), false);
        final boolean hasItemId;
        final List<String> texts;
        @SuppressWarnings("unused") final boolean traversed;

        NodeResult(boolean hasItemId, List<String> texts, boolean traversed) {
            this.hasItemId = hasItemId;
            this.texts = texts;
            this.traversed = traversed;
        }
    }
}
