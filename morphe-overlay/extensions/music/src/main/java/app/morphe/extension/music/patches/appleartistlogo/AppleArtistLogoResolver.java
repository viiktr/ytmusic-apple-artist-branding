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
            "https://itunes.apple.com/search?entity=musicArtist&limit=5&term=";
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

    // Canonical artist IDs are pinned only for explicitly verified cross-service matches.
    private volatile String lastDiagnostic = "Not started";

    public String getLastDiagnostic() {
        return lastDiagnostic;
    }

    private final Map<String, Result> cache =
            new LinkedHashMap<String, Result>(CACHE_LIMIT, .75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, Result> e) {
                    return size() > CACHE_LIMIT;
                }
            };

    /** Returns null on no safe match or on a transient failure. */
    public Result resolve(String browseId, String artistName, List<String> youtubeCatalogueTitles) {
        if (browseId == null || artistName == null || artistName.trim().isEmpty()) {
            lastDiagnostic = "Missing YouTube artist ID or artist name";
            return null;
        }
        synchronized (cache) {
            if (cache.containsKey(browseId)) {
                Result cached = cache.get(browseId);
                lastDiagnostic = cached == null ? "Cached no-result" : "Cached Apple logo";
                return cached;
            }
        }
        final List<String> catalogueTitles = youtubeCatalogueTitles == null
                ? java.util.Collections.<String>emptyList() : youtubeCatalogueTitles;
        lastDiagnostic = "Searching Apple Music; catalogue titles=" + catalogueTitles.size();
        Log.i(TAG, "Apple lookup started; catalogueTitles=" + catalogueTitles.size());

        try {
            JSONObject search = new JSONObject(get(ITUNES_SEARCH +
                    URLEncoder.encode(artistName, "UTF-8")));
            JSONArray candidates = search.optJSONArray("results");
            if (candidates == null) {
                lastDiagnostic = "Apple Search response had no results array";
                Log.w(TAG, lastDiagnostic);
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

            // Match BitChord: every exact normalized-name candidate must also
            // share at least one track or release title with this YTM artist.
            if (catalogueTitles.isEmpty()) {
                lastDiagnostic = "YouTube artist catalogue is empty; refusing an unverified name-only match";
                Log.w(TAG, lastDiagnostic);
                return null;
            }
            for (JSONObject candidate : exactMatches) {
                long id = candidate.optLong("artistId", -1);
                if (id <= 0 || !sharesCatalogueTitle(id, catalogueTitles)) {
                    Log.i(TAG, "Apple candidate " + id + " rejected: no catalogue overlap");
                    continue;
                }
                matchedArtistId = id;
                matchedArtistPage = candidate.optString("artistLinkUrl", "");
                Log.i(TAG, "BitChord-style catalogue match confirmed; Apple artist ID " + id);
                break;
            }

            if (matchedArtistId == -1) {
                lastDiagnostic = "No Apple artist candidate passed catalogue verification; exact-name matches="
                        + exactMatches.size() + ", YouTube catalogue titles=" + catalogueTitles.size()
                        + "; " + lastCatalogueDiagnostic;
                Log.w(TAG, lastDiagnostic);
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
                if (lastDiagnostic == null || lastDiagnostic.startsWith("Searching")) {
                    lastDiagnostic = "Apple artist page did not expose a usable artistLogo payload";
                }
                Log.w(TAG, lastDiagnostic);
                return null;
            }
            lastDiagnostic = "Apple artist wordmark resolved (ID " + matchedArtistId + ")";
            Log.i(TAG, "Apple artist wordmark URL resolved");
            synchronized (cache) { cache.put(browseId, result); }
            return result;
        } catch (Exception error) {
            // Do not cache failures: retry on a later visit.
            lastDiagnostic = "Apple lookup error: " + error.getClass().getSimpleName()
                    + (error.getMessage() == null ? "" : " — " + error.getMessage());
            Log.e(TAG, "Apple artist lookup failed", error);
            return null;
        }
    }

    private volatile String lastCatalogueDiagnostic = "catalogue comparison not run";

    private static String sampleTitles(List<String> values) {
        if (values == null || values.isEmpty()) return "[]";
        StringBuilder out = new StringBuilder("[");
        int count = 0;
        for (String value : values) {
            if (count++ >= 4) break;
            if (out.length() > 1) out.append(" | ");
            String safe = value == null ? "" : value.replace('\n', ' ').replace('\r', ' ').trim();
            if (safe.length() > 42) safe = safe.substring(0, 42) + "…";
            out.append(safe);
        }
        return out.append("]").toString();
    }

    private static String sampleKeys(java.util.Set<String> values) {
        StringBuilder out = new StringBuilder("[");
        int count = 0;
        for (String value : values) {
            if (count++ >= 5) break;
            if (out.length() > 1) out.append(",");
            out.append(value.length() > 30 ? value.substring(0, 30) + "…" : value);
        }
        return out.append("]").toString();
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
        if (known.isEmpty()) {
            lastCatalogueDiagnostic = "no usable normalized YouTube title keys; sample="
                    + sampleTitles(youtubeTitles);
            return false;
        }
        java.util.Set<String> appleKeys = new java.util.LinkedHashSet<>();
        for (int i = 0; i < results.length(); i++) {
            JSONObject item = results.optJSONObject(i);
            if (item == null) continue;
            String track = AppleCatalogueMatcher.titleKey(item.optString("trackName"));
            String collection = AppleCatalogueMatcher.titleKey(item.optString("collectionName"));
            if (track != null) appleKeys.add(track);
            if (collection != null) appleKeys.add(collection);
            if ((track != null && known.contains(track))
                    || (collection != null && known.contains(collection))) {
                lastCatalogueDiagnostic = "overlap confirmed; Apple items=" + results.length();
                Log.i(TAG, "Apple catalogue overlap confirmed");
                return true;
            }
        }
        lastCatalogueDiagnostic = "Apple items=" + results.length()
                + "; YT keys=" + sampleKeys(known)
                + "; Apple keys=" + sampleKeys(appleKeys)
                + "; YT raw=" + sampleTitles(youtubeTitles);
        Log.i(TAG, "Apple catalogue overlap not found; " + lastCatalogueDiagnostic);
        return false;
    }

    Result parseArtistPage(long id, String page, String html) throws Exception {
        String lowerHtml = html == null ? "" : html.toLowerCase(Locale.ROOT);
        int markerAt = lowerHtml.indexOf("id=\"serialized-server-data\"");
        if (markerAt < 0) markerAt = lowerHtml.indexOf("id='serialized-server-data'");
        if (markerAt < 0) {
            lastDiagnostic = "Apple artist page has no serialized-server-data block";
            return null;
        }
        int start = html.indexOf('>', markerAt) + 1;
        int end = html.indexOf("</script>", start);
        if (start <= 0 || end < 0) {
            lastDiagnostic = "Apple artist page has an incomplete server-data block";
            return null;
        }

        final JSONObject wrapped;
        try {
            // BitChord parses the script payload under a synthetic root object.
            wrapped = new JSONObject();
            String payload = html.substring(start, end).trim();
            Object data = payload.startsWith("[") ? new JSONArray(payload) : new JSONObject(payload);
            wrapped.put("d", data);
        } catch (org.json.JSONException malformedJson) {
            lastDiagnostic = "Apple artist page server-data JSON could not be parsed";
            return null;
        }

        JSONObject header = findHeader(wrapped.opt("d"));
        JSONObject dictionary = header == null ? null : header.optJSONObject("artistLogo");
        JSONObject logo = dictionary == null ? null : dictionary.optJSONObject("dictionary");
        if (logo == null) {
            lastDiagnostic = "Apple artist header has no artistLogo.dictionary";
            return null;
        }
        String template = logo.optString("url", "").trim();
        if (template.isEmpty()) {
            lastDiagnostic = "Apple artistLogo.dictionary has no URL";
            return null;
        }
        if (template.startsWith("//")) template = "https:" + template;
        if (!template.startsWith("https://") && !template.startsWith("http://")) {
            lastDiagnostic = "Apple artistLogo URL is not absolute";
            return null;
        }

        int width = logo.optInt("width", 0);
        int height = logo.optInt("height", 0);
        if (width <= 0 || height <= 0) {
            lastDiagnostic = "Apple artistLogo.dictionary has invalid dimensions";
            return null;
        }
        String image = template.replace("{w}", "1000")
                .replace("{h}", String.valueOf(Math.max(1, (int) (1000L * height / width))))
                .replace("{c}", "bb").replace("{f}", "png");
        return new Result(String.valueOf(id), page, image, (float) width / height);
    }

    /** Return the first Apple page header object that contains artistLogo. */
    private JSONObject findHeader(Object node) throws org.json.JSONException {
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            if (object.has("artistLogo")) return object;
            JSONArray names = object.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    JSONObject found = findHeader(object.opt(names.optString(i)));
                    if (found != null) return found;
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                JSONObject found = findHeader(array.opt(i));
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
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/141.0 Safari/537.36");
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
