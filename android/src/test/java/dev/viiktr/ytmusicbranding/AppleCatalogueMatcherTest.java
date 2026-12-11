package dev.viiktr.ytmusicbranding;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AppleCatalogueMatcherTest {
    @Test
    void matchesArtistNameWithDollarAndAccentNormalization() {
        assertEquals(AppleCatalogueMatcher.artistKey("Krsna"),
                AppleCatalogueMatcher.artistKey("KR$NA"));
        assertEquals(AppleCatalogueMatcher.artistKey("Beyoncé"),
                AppleCatalogueMatcher.artistKey("Beyonce"));
    }

    @Test
    void stripsAppleSingleEpAndEditionSuffixes() {
        assertEquals("midnights", AppleCatalogueMatcher.titleKey("Midnights (The Til Dawn Edition)"));
        assertEquals("antihero", AppleCatalogueMatcher.titleKey("Anti-Hero (Taylor's Version)"));
        assertEquals("folklore", AppleCatalogueMatcher.titleKey("Folklore - EP"));
        assertEquals("evermore", AppleCatalogueMatcher.titleKey("Evermore - Single"));
    }

    @Test
    void dropsOnlyVeryShortAmbiguousTitles() {
        assertNull(AppleCatalogueMatcher.titleKey("War"));
        assertEquals("intro", AppleCatalogueMatcher.titleKey("Intro"));
        assertNull(AppleCatalogueMatcher.titleKey(null));
    }

    @Test
    void buildsOnlyUsefulCatalogueEvidence() {
        Set<String> keys = AppleCatalogueMatcher.keys(
                Arrays.asList("Anti-Hero", "War", "Folklore - EP", null));
        assertEquals(Collections.unmodifiableSet(
                new java.util.HashSet<>(Arrays.asList("antihero", "folklore"))), keys);
    }
}
