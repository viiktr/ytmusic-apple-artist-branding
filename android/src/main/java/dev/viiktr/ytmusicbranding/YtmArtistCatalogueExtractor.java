package dev.viiktr.ytmusicbranding;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Extracts track titles from a YouTube Music artist browse response.
 *
 * Artist-page header models do not carry the catalogue. This helper is intended
 * for the separate browse response and deliberately accepts only responsive
 * list rows that contain a concrete videoId, rather than collecting arbitrary
 * text from album cards, related artists, descriptions, or shelf headings.
 */
public final class YtmArtistCatalogueExtractor {
    private YtmArtistCatalogueExtractor() {
    }

    /**
     * Returns unique track titles in response order. An empty set means that
     * the supplied object did not contain recognizable track rows.
     */
    public static Set<String> extractTrackTitles(JSONObject browseResponse) {
        LinkedHashSet<String> titles = new LinkedHashSet<>();
        if (browseResponse == null) return titles;
        collect(browseResponse, titles);
        return titles;
    }

    private static void collect(Object node, Set<String> titles) {
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            JSONObject row = object.optJSONObject("musicResponsiveListItemRenderer");
            if (row != null) {
                String videoId = findVideoId(row);
                String title = readRowTitle(row);
                if (videoId != null && !videoId.isEmpty()
                        && title != null && !title.trim().isEmpty()) {
                    titles.add(title.trim());
                }
            }

            JSONArray names = object.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    collect(object.opt(names.optString(i)), titles);
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                collect(array.opt(i), titles);
            }
        }
    }

    private static String findVideoId(Object node) {
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            String direct = object.optString("videoId", "");
            if (!direct.isEmpty()) return direct;
            JSONArray names = object.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String found = findVideoId(object.opt(names.optString(i)));
                    if (found != null) return found;
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                String found = findVideoId(array.opt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String readRowTitle(JSONObject row) {
        JSONArray columns = row.optJSONArray("flexColumns");
        if (columns != null && columns.length() > 0) {
            JSONObject first = columns.optJSONObject(0);
            String title = findText(first);
            if (title != null && !title.trim().isEmpty()) return title;
        }
        return findText(row.optJSONObject("title"));
    }

    private static String findText(Object node) {
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            String simple = object.optString("simpleText", "");
            if (!simple.isEmpty()) return simple;
            JSONArray runs = object.optJSONArray("runs");
            if (runs != null) {
                StringBuilder text = new StringBuilder();
                for (int i = 0; i < runs.length(); i++) {
                    JSONObject run = runs.optJSONObject(i);
                    if (run != null) text.append(run.optString("text", ""));
                }
                if (text.length() > 0) return text.toString();
            }
            JSONArray names = object.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String found = findText(object.opt(names.optString(i)));
                    if (found != null && !found.trim().isEmpty()) return found;
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                String found = findText(array.opt(i));
                if (found != null && !found.trim().isEmpty()) return found;
            }
        }
        return null;
    }
}
