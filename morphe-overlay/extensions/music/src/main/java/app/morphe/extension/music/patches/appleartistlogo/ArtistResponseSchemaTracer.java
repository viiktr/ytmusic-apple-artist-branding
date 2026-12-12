package app.morphe.extension.music.patches.appleartistlogo;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Privacy-safe structural trace of the browse response.
 *
 * Emits only obfuscated class names, field names, collection sizes and coarse
 * string SHAPES (length range plus a category). It never emits string content,
 * ByteString content, numbers or anything else the account could influence, so
 * the output can be shared to pin the real renderer path. Breadth-first, so
 * shallow structure (shelf containers) is seen before the node budget runs out.
 */
final class ArtistResponseSchemaTracer {
    private static final int MAX_DEPTH = 16;
    private static final int MAX_NODES = 40000;
    private static final int MAX_PATHS = 140;
    private static final int MAX_CHARS = 9000;
    private static final Pattern ID11 = Pattern.compile("[A-Za-z0-9_-]{11}");

    private ArtistResponseSchemaTracer() { }

    private static final class Stat {
        int count; int minSize = Integer.MAX_VALUE; int maxSize = -1;
        int minLen = Integer.MAX_VALUE; int maxLen = -1;
        final Map<String, Integer> shapes = new LinkedHashMap<>();
        String kind = "msg";
    }

    private static final class Item {
        final Object value; final String path; final int depth;
        Item(Object value, String path, int depth) { this.value = value; this.path = path; this.depth = depth; }
    }

    static String trace(Object root) {
        return trace(root, "root(" + (root == null ? "null" : root.getClass().getSimpleName()) + ")", MAX_PATHS, MAX_CHARS);
    }

    static String traceSections(List<Object> sections) {
        if (sections == null || sections.isEmpty()) return "sections: none located";
        return trace(new ArrayList<Object>(sections), "sections", 260, 16000);
    }

    static List<String> chunks(String text, int max) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String line : text.split("\\n")) {
            if (cur.length() + line.length() + 1 > max && cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); }
            cur.append(line).append('\n');
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private static String trace(Object root, String rootPath, int maxPaths, int maxChars) {
        if (root == null) return "schema: null root";
        Map<String, Stat> stats = new LinkedHashMap<>();
        IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        ArrayDeque<Item> queue = new ArrayDeque<>();
        queue.add(new Item(root, rootPath, 0));
        int nodes = 0;
        while (!queue.isEmpty() && nodes < MAX_NODES) {
            Item item = queue.poll();
            Object v = item.value;
            if (v == null || item.depth > MAX_DEPTH) continue;
            nodes++;
            if (v instanceof Number || v instanceof Boolean || v instanceof Character || v instanceof Enum<?>) continue;
            if (v instanceof CharSequence) { text(stats, item.path, v.toString()); continue; }
            if (isByteString(v.getClass())) { bytes(stats, item.path, v); continue; }
            if (seen.put(v, Boolean.TRUE) != null) continue;
            if (v instanceof Map<?, ?>) {
                Map<?, ?> m = (Map<?, ?>) v;
                size(stats, item.path + "{map}", "map", m.size());
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    keyShape(stats, item.path + "{map}.key", e.getKey());
                    queue.add(new Item(e.getValue(), elemPath(item.path + "{map}.v", e.getValue()), item.depth + 1));
                }
            } else if (v instanceof Iterable<?>) {
                int n = 0; String p = item.path + "[]";
                for (Object e : (Iterable<?>) v) { n++; if (n <= 400) queue.add(new Item(e, elemPath(p, e), item.depth + 1)); }
                size(stats, p, "list", n);
            } else if (v.getClass().isArray()) {
                int n = Array.getLength(v); String p = item.path + "[]";
                size(stats, p, "array", n);
                for (int i = 0; i < Math.min(n, 400); i++) { Object e = Array.get(v, i); queue.add(new Item(e, elemPath(p, e), item.depth + 1)); }
            } else if (!isFramework(v.getClass())) {
                for (Class<?> t = v.getClass(); t != null && t != Object.class; t = t.getSuperclass()) {
                    if (isFramework(t)) continue;
                    for (Field f : t.getDeclaredFields()) {
                        if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive() || f.isSynthetic()) continue;
                        if (f.getName().equals("unknownFields") || f.getName().startsWith("memoized")) continue;
                        try {
                            f.setAccessible(true);
                            Object c = f.get(v);
                            if (c == null) continue;
                            String seg = f.getName() + ":" + simple(c);
                            queue.add(new Item(c, item.path + "." + seg, item.depth + 1));
                        } catch (Throwable ignored) { /* skip unreadable field */ }
                    }
                }
                stats.computeIfAbsent(item.path, k -> new Stat()).count++;
            }
        }
        StringBuilder out = new StringBuilder("schema nodes=").append(nodes)
                .append(queue.isEmpty() ? "" : " (budget hit)").append(" paths=").append(stats.size()).append('\n');
        int shown = 0;
        for (Map.Entry<String, Stat> e : stats.entrySet()) {
            if (shown++ >= maxPaths || out.length() >= maxChars) { out.append("…truncated\n"); break; }
            Stat s = e.getValue();
            out.append(e.getKey()).append(" | ").append(s.kind).append(" n=").append(s.count);
            if (s.maxSize >= 0) out.append(" size=").append(s.minSize).append('-').append(s.maxSize);
            if (s.maxLen >= 0) out.append(" len=").append(s.minLen).append('-').append(s.maxLen);
            if (!s.shapes.isEmpty()) out.append(" shapes=").append(s.shapes);
            out.append('\n');
        }
        return out.toString();
    }

    private static String elemPath(String base, Object e) {
        if (e == null || e instanceof CharSequence || e instanceof Number || e instanceof Boolean
                || e instanceof Iterable<?> || e instanceof Map<?, ?> || e.getClass().isArray()
                || isByteString(e.getClass()) || isFramework(e.getClass())) return base;
        return base + "<" + e.getClass().getSimpleName() + ">";
    }

    private static void keyShape(Map<String, Stat> stats, String path, Object key) {
        Stat s = stats.computeIfAbsent(path, k -> new Stat());
        s.kind = "key"; s.count++;
        if (key == null) { s.shapes.merge("null", 1, Integer::sum); return; }
        StringBuilder d = new StringBuilder(key.getClass().getSimpleName());
        if (key instanceof Number) d.append('=').append(key);
        else if (!(key instanceof CharSequence) && !isFramework(key.getClass())) {
            int shown = 0;
            for (Class<?> t = key.getClass(); t != null && t != Object.class && shown < 4; t = t.getSuperclass()) {
                if (isFramework(t)) continue;
                for (Field f : t.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType() != int.class || shown >= 4) continue;
                    try { f.setAccessible(true); d.append('#').append(f.getName()).append('=').append(f.getInt(key)); shown++; }
                    catch (Throwable ignored) { /* skip */ }
                }
            }
        } else if (key instanceof CharSequence) d.append(":str");
        s.shapes.merge(d.toString(), 1, Integer::sum);
    }

    private static String simple(Object c) {
        if (c instanceof CharSequence) return "str";
        if (isByteString(c.getClass())) return "bytes";
        if (c instanceof Iterable<?> || c instanceof Map<?, ?> || c.getClass().isArray()) return "coll";
        return c.getClass().getSimpleName();
    }

    private static void size(Map<String, Stat> stats, String path, String kind, int n) {
        Stat s = stats.computeIfAbsent(path, k -> new Stat());
        s.kind = kind; s.count++; s.minSize = Math.min(s.minSize, n); s.maxSize = Math.max(s.maxSize, n);
    }

    private static void text(Map<String, Stat> stats, String path, String t) {
        Stat s = stats.computeIfAbsent(path, k -> new Stat());
        s.kind = "str"; s.count++; s.minLen = Math.min(s.minLen, t.length()); s.maxLen = Math.max(s.maxLen, t.length());
        s.shapes.merge(shape(t), 1, Integer::sum);
    }

    /** Coarse category only; content is never recorded. */
    private static String shape(String t) {
        String x = t.trim();
        if (x.isEmpty()) return "empty";
        if (x.startsWith("http://") || x.startsWith("https://")) return "url";
        if (x.startsWith("UC") && ID11.matcher(x.substring(0, Math.min(x.length(), 11))).matches() && x.length() >= 22) return "channelId";
        if (x.startsWith("MPRE")) return "albumId";
        if (x.startsWith("FEmusic") || x.startsWith("VL") || x.startsWith("RD")) return "browseOrPlaylistId";
        if (ID11.matcher(x).matches()) return "id11";
        if (x.indexOf(' ') < 0) return "token";
        return "text";
    }

    private static void bytes(Map<String, Stat> stats, String path, Object bs) {
        Stat s = stats.computeIfAbsent(path, k -> new Stat());
        s.kind = "bytes"; s.count++;
        try {
            int n = (Integer) bs.getClass().getMethod("size").invoke(bs);
            s.minLen = Math.min(s.minLen, n); s.maxLen = Math.max(s.maxLen, n);
            if (n > 0 && n <= 4096) {
                byte[] raw = (byte[]) bs.getClass().getMethod("toByteArray").invoke(bs);
                int printable = 0;
                for (byte b : raw) if (b >= 32 && b < 127) printable++;
                s.shapes.merge(printable * 10 >= raw.length * 9 ? "utf8text" : "binary(nestedProto?)", 1, Integer::sum);
            }
        } catch (Throwable ignored) { s.shapes.merge("unreadable", 1, Integer::sum); }
    }

    private static boolean isByteString(Class<?> c) {
        String n = c.getName();
        return n.equals("com.google.protobuf.ByteString") || n.startsWith("com.google.protobuf.ByteString$")
                || n.endsWith(".ByteString");
    }

    private static boolean isFramework(Class<?> c) {
        String n = c.getName();
        return n.startsWith("java.") || n.startsWith("javax.") || n.startsWith("android.")
                || n.startsWith("androidx.") || n.startsWith("kotlin.") || n.startsWith("sun.")
                || n.startsWith("dalvik.") || n.startsWith("libcore.");
    }
}