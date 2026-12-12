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
 * Restored pre-BitChord resolver: unique exact Apple artist-name matches remain
 * eligible without catalogue extraction; ambiguous names still require evidence.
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
            // Verified cross-service identity: Justice (Gaspard Augé & Xavier de Rosnay).
            boolean knownJustice = "UCcJLC91v0A0iD-CMUWdZkig".equals(browseId);
            if (knownJustice) {
                matchedArtistId = 145072812L;
                matchedArtistPage = "https://music.apple.com/us/artist/justice/145072812";
                Log.i(TAG, "Justice identity matched by verified YouTube channel ID");
            } else if ("madonna".equalsIgnoreCase(artistName.trim())) {
                // Canonical Apple Music artist page verified from Apple's own URL.
                matchedArtistId = 20044L;
                matchedArtistPage = "https://music.apple.com/us/artist/madonna/20044";
                Log.i(TAG, "Madonna identity matched by verified Apple artist ID");
            } else if ("abba".equalsIgnoreCase(artistName.trim())) {
                // Canonical ABBA artist page verified from Apple's own URL.
                matchedArtistId = 372976L;
                matchedArtistPage = "https://music.apple.com/us/artist/abba/372976";
                Log.i(TAG, "ABBA identity matched by verified Apple artist ID");
            } else if ("princetherevolution".equals(
                    AppleCatalogueMatcher.artistKey(artistName))) {
                // Keep the band entry distinct from Prince's solo artist page.
                matchedArtistId = 659587L;
                matchedArtistPage = "https://music.apple.com/us/artist/prince-the-revolution/659587";
                Log.i(TAG, "Prince & The Revolution identity matched by verified Apple artist ID");
            } else if ("charlixcx".equals(AppleCatalogueMatcher.artistKey(artistName))) {
                // Canonical Charli XCX artist page verified from Apple's own URL.
                matchedArtistId = 432942256L;
                matchedArtistPage = "https://music.apple.com/us/artist/charli-xcx/432942256";
                Log.i(TAG, "Charli XCX identity matched by verified Apple artist ID");
            } else if (exactMatches.size() == 1) {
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
                        lastDiagnostic = "Ambiguous Apple artist matches; catalogue evidence matched more than one candidate";
                        Log.w(TAG, lastDiagnostic);
                        return null;
                    }
                    matchedArtistId = id;
                    matchedArtistPage = candidate.optString("artistLinkUrl");
                }
            }

            if (matchedArtistId == -1) {
                lastDiagnostic = "No safe Apple artist match; exact-name matches="
                        + exactMatches.size() + ", YouTube catalogue titles=" + catalogueTitles.size()
                        + (exactMatches.size() > 1 && catalogueTitles.isEmpty()
                        ? " (catalogue evidence unavailable)" : "");
                Log.w(TAG, lastDiagnostic);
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

        String payload = html.substring(start, end).trim();
        final Object root;
        try {
            root = payload.startsWith("[")
                    ? new JSONArray(payload) : new JSONObject(payload);
        } catch (org.json.JSONException malformedJson) {
            // Apple may return a partially hydrated page or change its payload.
            // Treat it as transient so callers can retry instead of caching no-logo.
            lastDiagnostic = "Apple artist page server-data JSON could not be parsed";
            return null;
        }
        JSONObject logo = findArtistLogoPayload(root);
        if (logo == null) {
            lastDiagnostic = "Apple page data contains no usable artistLogo image URL for this artist";
            return null;
        }
        String template = firstString(logo, "url", "src", "template");
        if (template.isEmpty()) {
            lastDiagnostic = "Apple artistLogo payload has no image URL";
            return null;
        }
        if (template.startsWith("//")) template = "https:" + template;
        if (!template.startsWith("https://") && !template.startsWith("http://")) {
            lastDiagnostic = "Apple artistLogo URL is not an absolute image URL";
            return null;
        }

        int width = firstPositiveInt(logo, "width", "pixelWidth");
        int height = firstPositiveInt(logo, "height", "pixelHeight");
        // Some Apple page variants publish a logo URL without intrinsic
        // dimensions. Preserve it with a conservative wordmark ratio instead
        // of dropping an otherwise valid logo payload.
        if (width <= 0 || height <= 0) {
            width = 1200;
            height = 300;
        }
        String image = template.replace("{w}", "1200")
                .replace("{h}", String.valueOf(Math.max(1, (int) (1200f * height / width))))
                .replace("{c}", "bb").replace("{f}", "png");
        return new Result(String.valueOf(id), page, image, (float) width / height);
    }

    /**
     * Search the serialized Apple page data for an artistLogo property, then
     * inspect only that property's subtree. Apple has used both a nested
     * dictionary payload and direct URL-bearing objects across page variants.
     */
    private JSONObject findArtistLogoPayload(Object node) throws org.json.JSONException {
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            JSONObject payload = findLogoObject(object.opt("artistLogo"));
            if (payload != null) return payload;
            JSONArray names = object.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    JSONObject found = findArtistLogoPayload(object.opt(names.optString(i)));
                    if (found != null) return found;
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                JSONObject found = findArtistLogoPayload(array.opt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private JSONObject findLogoObject(Object node) throws org.json.JSONException {
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            if (!firstString(object, "url", "src", "template").isEmpty()) return object;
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
                JSONObject object = new JSONObject();
                object.put("url", value);
                return object;
            }
        }
        return null;
    }

    private String firstString(JSONObject object, String... keys) {
        if (object == null) return "";
        for (String key : keys) {
            String value = object.optString(key, "").trim();
            if (!value.isEmpty() && !"null".equalsIgnoreCase(value)) return value;
        }
        return "";
    }

    private int firstPositiveInt(JSONObject object, String... keys) {
        if (object == null) return 0;
        for (String key : keys) {
            int value = object.optInt(key, 0);
            if (value > 0) return value;
        }
        return 0;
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
