package app.morphe.extension.music.patches.appleartistlogo;

import java.text.Normalizer;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** BitChord-compatible spelling normalization for strict Apple/YTM catalogue matching. */
public final class AppleCatalogueMatcher {
    private AppleCatalogueMatcher() { }

    /** Apple's KR$NA and YouTube's Krsna are equivalent. */
    public static String artistKey(String name) {
        return name == null ? "" : fold(name.replace('$', 's'));
    }

    /**
     * Match BitChord's catalogue key exactly: remove Apple edition/Single/EP
     * suffixes, fold accents and punctuation, and reject titles shorter than four.
     */
    public static String titleKey(String title) {
        if (title == null) return null;
        String value = title.trim();
        int parenthetical = value.indexOf(" (");
        if (parenthetical >= 0) value = value.substring(0, parenthetical);
        int bracketed = value.indexOf(" [");
        if (bracketed >= 0) value = value.substring(0, bracketed);
        if (value.endsWith(" - Single")) value = value.substring(0, value.length() - " - Single".length());
        if (value.endsWith(" - EP")) value = value.substring(0, value.length() - " - EP".length());
        String key = artistKey(value);
        return key.length() >= 4 ? key : null;
    }

    public static Set<String> keys(Collection<String> titles) {
        Set<String> result = new HashSet<>();
        if (titles == null) return result;
        for (String title : titles) {
            String key = titleKey(title);
            if (key != null) result.add(key);
        }
        return result;
    }

    private static String fold(String value) {
        String decomposed = Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        StringBuilder result = new StringBuilder(decomposed.length());
        for (int i = 0; i < decomposed.length(); i++) {
            char ch = decomposed.charAt(i);
            int type = Character.getType(ch);
            if (type == Character.NON_SPACING_MARK
                    || type == Character.COMBINING_SPACING_MARK
                    || type == Character.ENCLOSING_MARK) continue;
            if (Character.isLetterOrDigit(ch)) result.append(ch);
        }
        return result.toString();
    }
}
