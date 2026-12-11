package app.morphe.extension.music.patches.appleartistlogo;

import android.util.Log;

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
    private static final String TAG = "AppleArtistLogo";
    private static final String ITUNES_SEARCH =
            "https://itunes.apple.com/search?entity=musicArtist&limit=25&term=";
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
        final List<String> catalogueTitles = youtubeCatalogueTitles == null
                ? java.util.Collections.<String>emptyList() : youtubeCatalogueTitles;
        Log.i(TAG, "Apple lookup started; catalogueTitles=" + catalogueTitles.size());

        try {
            JSONObject search = new JSONObject(get(ITUNES_SEARCH +
                    URLEncoder.encode(artistName, "UTF-8")));
            JSONArray candidates = search.optJSONArray("results");
            if (candidates == null) {
                Log.w(TAG, "Apple search returned no results array");
                return null;
            }
            Log.i(TAG, "Apple search candidates=" + candidates.length());

            List<JSONObject> exactMatches = new ArrayList<>();
            for (int i = 0; i < candidates.length(); i++) {
                JSONObject candidate = candidates.optJSONObject(i);
                if (candidate == null || !AppleCatalogueMatcher.artistKey(artistName).equals(
                        AppleCatalogueMatcher.artistKey(candidate.optString("artistName")))) continue;
                if (candidate.optLong("artistId", -1) > 0) exactMatches.add(candidate);
            }

            long matchedArtistId = -1;
            String matchedArtistPage = null;
            if (exactMatches.size() == 1) {
                // A unique exact Apple artist-name result is sufficient. This avoids
                // making the experimental protobuf title scanner a hard dependency
                // for ordinary artists whose Apple name is unambiguous.
                JSONObject candidate = exactMatches.get(0);
                matchedArtistId = candidate.optLong("artistId", -1);
                matchedArtistPage = candidate.optString("artistLinkUrl");
                Log.i(TAG, "Apple artist identity accepted by unique exact name");
            } else if (exactMatches.size() > 1 && !catalogueTitles.isEmpty()) {
                // Same-name artists remain ambiguous without independent catalogue
                // evidence. Only accept one candidate with a title overlap.
                for (JSONObject candidate : exactMatches) {
                    long id = candidate.optLong("artistId", -1);
                    if (!sharesCatalogueTitle(id, catalogueTitles)) continue;
                    if (matchedArtistId != -1 && matchedArtistId != id) {
                        Log.w(TAG, "Apple lookup rejected ambiguous same-name artist matches");
                        return null;
                    }
                    matchedArtistId = id;
                    matchedArtistPage = candidate.optString("artistLinkUrl");
                }
            }

            if (matchedArtistId == -1) {
                Log.w(TAG, "Apple lookup found no unambiguous exact artist match; exactMatches="
                        + exactMatches.size());
                // Never guess between homonymous artists; retry on a later visit.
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
            if (result == null) {
                Log.w(TAG, "Apple artist page did not expose a usable artistLogo payload");
                return null;
            }
            Log.i(TAG, "Apple artist wordmark URL resolved");
            synchronized (cache) { cache.put(browseId, result); }
            return result;
        } catch (Exception error) {
            // Do not cache failures: retry on a later visit.
            Log.e(TAG, "Apple artist lookup failed", error);
            return null;
        }
    }

    private boolean sharesCatalogueTitle(long artistId, List<String> youtubeTitles) throws Exception {
        String url = "https://itunes.apple.com/lookup?id=" + artistId + "&entity=song&limit=200";
        JSONObject response = new JSONObject(get(url));
        JSONArray results = response.optJSONArray("results");
        if (results == null) {
            Log.w(TAG, "Apple catalogue lookup returned no results array");
            return false;
        }

        java.util.Set<String> known = AppleCatalogueMatcher.keys(youtubeTitles);
        if (known.isEmpty()) return false;
        for (int i = 0; i < results.length(); i++) {
            JSONObject item = results.optJSONObject(i);
            if (item == null) continue;
            String track = AppleCatalogueMatcher.titleKey(item.optString("trackName"));
            String collection = AppleCatalogueMatcher.titleKey(item.optString("collectionName"));
            if ((track != null && known.contains(track))
                    || (collection != null && known.contains(collection))) {
                Log.i(TAG, "Apple catalogue overlap confirmed");
                return true;
            }
        }
        Log.i(TAG, "Apple catalogue overlap not found; appleItems=" + results.length()
                + ", youtubeTitles=" + known.size());
        return false;
    }

    Result parseArtistPage(long id, String page, String html) throws Exception {
        String marker = "id=\"serialized-server-data\"";
        int markerAt = html.indexOf(marker);
        if (markerAt < 0) return null;
        int start = html.indexOf('>', markerAt) + 1;
        int end = html.indexOf("</script>", start);
        if (start <= 0 || end < 0) return null;

        String payload = html.substring(start, end).trim();
        final Object root;
        try {
            root = payload.startsWith("[")
                    ? new JSONArray(payload) : new JSONObject(payload);
        } catch (org.json.JSONException malformedJson) {
            // Apple may return a partially hydrated page or change its payload.
            // Treat it as transient so callers can retry instead of caching no-logo.
            return null;
        }
        JSONObject logo = findArtistLogo(root, 0);
        if (logo == null) {
            Log.w(TAG, "Apple page JSON contains no usable artistLogo URL/dimensions");
            return null;
        }
        String template = logo.optString("url");
        int width = logo.optInt("width");
        int height = logo.optInt("height");
        if (template.isEmpty() || width <= 0 || height <= 0) {
            return null;
        }
        String image = template.replace("{w}", "1200")
                .replace("{h}", String.valueOf(Math.max(1, (int) (1200f * height / width))))
                .replace("{c}", "bb").replace("{f}", "png");
        return new Result(String.valueOf(id), page, image, (float) width / height);
    }

    /**
     * Apple has served artistLogo in more than one serialized shape. Search
     * only inside artistLogo nodes and accept either a direct payload or the
     * older { dictionary: { url, width, height } } wrapper.
     */
    private JSONObject findArtistLogo(Object node, int depth) {
        if (node == null || depth > 40) return null;
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            JSONObject artistLogo = object.optJSONObject("artistLogo");
            if (artistLogo != null) {
                JSONObject payload = findLogoPayload(artistLogo, 0);
                if (payload != null) return payload;
            }
            JSONArray names = object.names();
            if (names != null) for (int i = 0; i < names.length(); i++) {
                JSONObject found = findArtistLogo(object.opt(names.optString(i)), depth + 1);
                if (found != null) return found;
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                JSONObject found = findArtistLogo(array.opt(i), depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    private JSONObject findLogoPayload(Object node, int depth) {
        if (node == null || depth > 12) return null;
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            if (object.optString("url").startsWith("http")
                    && object.optInt("width") > 0 && object.optInt("height") > 0) {
                return object;
            }
            JSONArray names = object.names();
            if (names != null) for (int i = 0; i < names.length(); i++) {
                JSONObject found = findLogoPayload(object.opt(names.optString(i)), depth + 1);
                if (found != null) return found;
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                JSONObject found = findLogoPayload(array.opt(i), depth + 1);
                if (found != null) return found;
            }
        }
        return null;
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
