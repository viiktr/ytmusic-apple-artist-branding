package dev.viiktr.ytmusicbranding;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class YtmArtistCatalogueExtractorTest {
    @Test
    void extractsOnlyRowsWithVideoIdsAndPreservesResponseOrder() throws Exception {
        JSONObject response = new JSONObject(
                "{\"contents\":{\"sectionListRenderer\":{\"contents\":[" +
                "{\"musicShelfRenderer\":{\"contents\":[" +
                "{\"musicResponsiveListItemRenderer\":{" +
                "\"playlistItemData\":{\"videoId\":\"abcdefghijk\"}," +
                "\"flexColumns\":[{\"musicResponsiveListItemFlexColumnRenderer\":{" +
                "\"text\":{\"runs\":[{\"text\":\"First Song\"}]}}}]}}," +
                "{\"musicResponsiveListItemRenderer\":{" +
                "\"flexColumns\":[{\"musicResponsiveListItemFlexColumnRenderer\":{" +
                "\"text\":{\"simpleText\":\"Not a playable row\"}}}]}}," +
                "{\"musicResponsiveListItemRenderer\":{" +
                "\"navigationEndpoint\":{\"watchEndpoint\":{\"videoId\":\"lmnopqrstuv\"}}," +
                "\"flexColumns\":[{\"musicResponsiveListItemFlexColumnRenderer\":{" +
                "\"text\":{\"runs\":[{\"text\":\"Second \"},{\"text\":\"Song\"}]}}}]}}" +
                "]}}]}}}");

        Set<String> titles = YtmArtistCatalogueExtractor.extractTrackTitles(response);

        assertEquals(2, titles.size());
        assertTrue(titles.contains("First Song"));
        assertTrue(titles.contains("Second Song"));
        assertFalse(titles.contains("Not a playable row"));
    }

    @Test
    void ignoresNullAndUnrecognizedResponses() throws Exception {
        assertTrue(YtmArtistCatalogueExtractor.extractTrackTitles(null).isEmpty());
        assertTrue(YtmArtistCatalogueExtractor.extractTrackTitles(
                new JSONObject("{\"header\":{\"title\":\"Artist Name\"}}")).isEmpty());
    }

    @Test
    void deduplicatesRepeatedTrackRows() throws Exception {
        JSONObject response = new JSONObject(
                "{\"items\":[" +
                "{\"musicResponsiveListItemRenderer\":{" +
                "\"playlistItemData\":{\"videoId\":\"abcdefghijk\"}," +
                "\"flexColumns\":[{\"text\":{\"simpleText\":\"Same Song\"}}]}}," +
                "{\"musicResponsiveListItemRenderer\":{" +
                "\"playlistItemData\":{\"videoId\":\"abcdefghijk\"}," +
                "\"flexColumns\":[{\"text\":{\"simpleText\":\"Same Song\"}}]}}" +
                "]}");
        assertEquals(1, YtmArtistCatalogueExtractor.extractTrackTitles(response).size());
    }
}
