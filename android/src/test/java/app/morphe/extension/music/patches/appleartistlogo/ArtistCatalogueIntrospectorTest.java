package app.morphe.extension.music.patches.appleartistlogo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Fixture mirrors the schema captured from YouTube Music 9.47.53 (Lana Del Rey page):
 *   alts.g(altt).c(alty).b[](tabs).c(aqso).i(aqsl).c(apxo).h[](sections)
 * plus the very large metadata branches (alts.m, alts.z) that precede it in the log.
 * The class and field names above come from the device trace. The row internals below
 * (shelf/row/title messages) were NOT yet visible in that trace and are assumptions;
 * replace them with the real shapes once the section-level trace is captured.
 */
class ArtistCatalogueIntrospectorTest {
    // ---- observed top-level layout -------------------------------------------------
    static class alts { Object c; Object d; Object g; List<Object> l; List<Object> m; Object z; }
    static class altt { Object c; }
    static class alty { List<Object> b = new ArrayList<>(); }
    /** Element of alty.b: the trace shows alty.b[].c holds the aqso message. */
    static class TabWrapper { Object c; }
    static class aqso { Object i; String e = "tab"; }
    static class aqsl { Object c; }
    static class apxo { List<Object> h = new ArrayList<>(); }
    static class alir { Map<Object, Object> b = new LinkedHashMap<>(); }
    // ---- assumed shelf/row internals (see class comment) ----------------------------
    static class Section { Object m; }
    static class Shelf { Header header = new Header(); List<Object> rows = new ArrayList<>(); }
    static class Header { String title; String browseId; }
    static class Row { Endpoint endpoint = new Endpoint(); Text title = new Text(); }
    static class Endpoint { String videoId; }
    static class Text { String text; }

    private static Row row(String id, String title) {
        Row r = new Row(); r.endpoint.videoId = id; r.title.text = title; return r;
    }

    private static Section shelf(String header, Row... rows) {
        Shelf s = new Shelf(); s.header.title = header; s.header.browseId = "FEmusic_artist";
        s.rows.addAll(Arrays.asList(rows));
        Section sec = new Section(); sec.m = s; return sec;
    }

    /** Large non-catalogue payloads (entity/metadata) that precede the sections in the real response. */
    private static List<Object> decoyMetadata() {
        List<Object> outer = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            List<Object> inner = new ArrayList<>();
            for (int j = 0; j < 300; j++) inner.add(Integer.valueOf(j));
            outer.add(inner);
        }
        return outer;
    }

    private static alts response(Section... sections) {
        alts root = new alts();
        root.m = decoyMetadata();
        alir z = new alir(); z.b.put("k", decoyMetadata()); root.z = z;
        apxo list = new apxo(); list.h.addAll(Arrays.asList(sections));
        aqsl sl = new aqsl(); sl.c = list;
        aqso tab = new aqso(); tab.i = sl;
        TabWrapper w1 = new TabWrapper(); w1.c = tab;
        TabWrapper w2 = new TabWrapper(); w2.c = new aqso();
        alty tabs = new alty(); tabs.b.add(w1); tabs.b.add(w2);
        altt t = new altt(); t.c = tabs; root.g = t;
        return root;
    }

    @Test
    void reachesCatalogueRowsDespiteHugeMetadataBranches() {
        alts root = response(
                shelf("Albums", row("MPREb_abc1234", "Norman Fucking Rockwell"), row("MPREb_def5678", "Ultraviolence")),
                shelf("Singles", row("dQw4w9WgXcQ", "Summertime Sadness")));
        List<String> titles = ArtistCatalogueIntrospector.extract(root);
        assertTrue(titles.contains("Norman Fucking Rockwell"), titles.toString());
        assertTrue(titles.contains("Ultraviolence"), titles.toString());
        assertTrue(titles.contains("Summertime Sadness"), titles.toString());
    }

    @Test
    void doesNotReturnShelfHeadersOrMetadataAsTitles() {
        alts root = response(shelf("Albums", row("MPREb_abc1234", "Born To Die")));
        List<String> titles = ArtistCatalogueIntrospector.extract(root);
        assertFalse(titles.contains("Albums"), titles.toString());
        assertFalse(titles.contains("FEmusic_artist"), titles.toString());
        assertEquals(1, titles.size(), titles.toString());
    }

    @Test
    void metadataOnlyResponseYieldsNoTitles() {
        alts root = new alts();
        root.m = decoyMetadata();
        assertTrue(ArtistCatalogueIntrospector.extract(root).isEmpty());
    }

    @Test
    void locatesSectionsByObservedPath() {
        alts root = response(shelf("Albums", row("MPREb_abc1234", "Born To Die")), shelf("Singles"));
        assertEquals(2, ArtistCatalogueIntrospector.locateSections(root).size());
    }

    @Test
    void tracerEmitsStructureButNeverContent() {
        alts root = response(shelf("Albums", row("MPREb_abc1234", "Very Private Title")));
        String trace = ArtistResponseSchemaTracer.traceSections(ArtistCatalogueIntrospector.locateSections(root));
        assertFalse(trace.contains("Very Private Title"), trace);
        assertFalse(trace.contains("MPREb_abc1234"), trace);
        assertTrue(trace.contains("videoId"), trace);
    }
}
