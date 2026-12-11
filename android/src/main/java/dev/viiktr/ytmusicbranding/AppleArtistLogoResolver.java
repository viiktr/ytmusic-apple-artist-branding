package dev.viiktr.ytmusicbranding;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves an artist wordmark from Apple's public artist page.
 *
 * Call from a background thread. This class deliberately does not own UI or
 * modify YouTube Music views: the eventual host patch supplies the artist
 * identity/catalogue and renders the returned URL over the existing hero.
 */
public final class AppleArtistLogoResolver {
    private static final String ITUNES_SEARCH =
            "https://itunes.apple.com/search?entity=musicArtist&limit=8&term=";
    private static final int CONNECT_TIMEOUT_MS = 7000;
    private static final int READ_TIMEOUT_MS = 9000;
    private static final int CACHE_LIMIT = 64;

    public static final class Result {
        public final String artistId;
        public final String artistPageUrl;
        public final String logoUrl;
        public final float aspectRatio;

        Result(String id, String page, String logo, float ratio) {
            artistId = id;
            artistPageUrl = page;
            logoUrl = logo;
            aspectRatio = ratio;
        }
    }

    private final Map<String, Result> cache =
            new LinkedHashMap<String, Result>(CACHE_LIMIT, .75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, Result> e) {
                    return size() > CACHE_LIMIT;
                }
            };

    /** Returns null on no safe match or on a transient failure. */
    public Result resolve(String browseId, String artistName, List<String> youtubeCatalogueTitles) {
        if (browseId == null || artistName == null || artistName.trim().isEmpty()) return null;
        synchronized (cache) {
            if (cache.containsKey(browseId)) return cache.get(browseId);
        }
        if (youtubeCatalogueTitles == null || youtubeCatalogueTitles.isEmpty()) return null;

        try {
            JSONObject search = new JSONObject(get(ITUNES_SEARCH +
                    URLEncoder.encode(artistName, "UTF-8")));
            JSONArray candidates = search.optJSONArray("results");
            if (candidates == null) return null;

            long matchedArtistId = -1;
            String matchedArtistPage = null;
            for (int i = 0; i < candidates.length(); i++) {
                JSONObject candidate = candidates.optJSONObject(i);
                if (candidate == null || !AppleCatalogueMatcher.artistKey(artistName).equals(
                        AppleCatalogueMatcher.artistKey(candidate.optString("artistName")))) continue;

                long id = candidate.optLong("artistId", -1);
                if (id <= 0 || !sharesCatalogueTitle(id, youtubeCatalogueTitles)) continue;

                // Never choose the first result when multiple same-name Apple
                // artists independently match the supplied YouTube catalogue.
                if (matchedArtistId != -1 && matchedArtistId != id) return null;
                matchedArtistId = id;
                matchedArtistPage = candidate.optString("artistLinkUrl");
            }

            if (matchedArtistId == -1) {
                // Search completed and no candidate was proven to be the same artist.
                synchronized (cache) { cache.put(browseId, null); }
                return null;
            }

            String page = matchedArtistPage;
            if (page == null || page.isEmpty()) {
                page = "https://music.apple.com/us/artist/" + matchedArtistId;
            }
            page = page.split("\\?", 2)[0];

            String html = get(page);
            Result result = parseArtistPage(matchedArtistId, page, html);
            // A malformed/unexpected page is not a stable negative; retry later.
            if (result == null) return null;
            synchronized (cache) { cache.put(browseId, result); }
            return result;
        } catch (Exception ignored) {
            // Do not cache failures: retry on a later visit.
            return null;
        }
    }

    private boolean sharesCatalogueTitle(long artistId, List<String> youtubeTitles) throws Exception {
        String url = "https://itunes.apple.com/lookup?id=" + artistId + "&entity=song&limit=200";
        JSONObject response = new JSONObject(get(url));
        JSONArray results = response.optJSONArray("results");
        if (results == null) return false;

        java.util.Set<String> known = AppleCatalogueMatcher.keys(youtubeTitles);
        if (known.isEmpty()) return false;
        for (int i = 0; i < results.length(); i++) {
            JSONObject item = results.optJSONObject(i);
            if (item == null) continue;
            String track = AppleCatalogueMatcher.titleKey(item.optString("trackName"));
            String collection = AppleCatalogueMatcher.titleKey(item.optString("collectionName"));
            if ((track != null && known.contains(track))
                    || (collection != null && known.contains(collection))) return true;
        }
        return false;
    }

    Result parseArtistPage(long id, String page, String html) throws Exception {
        if (html == null || html.isEmpty()) return null;
        String lower = html.toLowerCase(Locale.ROOT);
        int markerAt = lower.indexOf("id=\"serialized-server-data\"");
        if (markerAt < 0) markerAt = lower.indexOf("id='serialized-server-data'");
        if (markerAt < 0) return null;
        int start = html.indexOf('>', markerAt) + 1;
        int end = lower.indexOf("</script>", start);
        if (start <= 0 || end < 0) return null;

        String payload = html.substring(start, end).trim();
        final Object root;
        try {
            root = payload.startsWith("[")
                    ? new JSONArray(payload) : new JSONObject(payload);
        } catch (org.json.JSONException malformedJson) {
            return null;
        }

        Object logoPayload = findArtistLogoPayload(root);
        JSONObject logo = findLogoObject(logoPayload);
        if (logo == null) return null;

        String template = firstNonEmpty(logo.optString("url"), logo.optString("src"),
                logo.optString("template"));
        if (template.isEmpty()) return null;
        if (template.startsWith("//")) template = "https:" + template;
        if (!template.startsWith("https://") && !template.startsWith("http://")) return null;

        int width = firstPositive(logo.optInt("width"), logo.optInt("pixelWidth"));
        int height = firstPositive(logo.optInt("height"), logo.optInt("pixelHeight"));
        if (width <= 0 || height <= 0) {
            width = 1200;
            height = 300;
        }
        String image = template.replace("{w}", "1200")
                .replace("{h}", String.valueOf(Math.max(1, (int) (1200f * height / width))))
                .replace("{c}", "bb").replace("{f}", "png");
        return new Result(String.valueOf(id), page, image, (float) width / height);
    }

    private Object findArtistLogoPayload(Object node) throws org.json.JSONException {
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            if (object.has("artistLogo")) return object.opt("artistLogo");
            JSONArray names = object.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    Object found = findArtistLogoPayload(object.opt(names.optString(i)));
                    if (found != null) return found;
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                Object found = findArtistLogoPayload(array.opt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private JSONObject findLogoObject(Object node) throws org.json.JSONException {
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            if (!firstNonEmpty(object.optString("url"), object.optString("src"),
                    object.optString("template")).isEmpty()) return object;
            JSONArray names = object.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    JSONObject found = findLogoObject(object.opt(names.optString(i)));
                    if (found != null) return found;
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                JSONObject found = findLogoObject(array.opt(i));
                if (found != null) return found;
            }
        } else if (node instanceof String) {
            String value = ((String) node).trim();
            if (value.startsWith("https://") || value.startsWith("http://") || value.startsWith("//")) {
                JSONObject result = new JSONObject();
                result.put("url", value);
                return result;
            }
        }
        return null;
    }

    private String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty() && !"null".equals(value)) return value.trim();
        }
        return "";
    }

    private int firstPositive(int... values) {
        for (int value : values) if (value > 0) return value;
        return -1;
    }

    private String get(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36");
        connection.setRequestProperty("Accept", "application/json,text/html,*/*");
        try {
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            if (status < 200 || status >= 300 || stream == null) throw new IllegalStateException("HTTP " + status);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = stream.read(buffer)) != -1) output.write(buffer, 0, count);
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            connection.disconnect();
        }
    }


}
