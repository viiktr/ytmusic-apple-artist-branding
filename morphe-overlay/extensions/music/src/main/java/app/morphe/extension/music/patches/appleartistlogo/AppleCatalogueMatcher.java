package app.morphe.extension.music.patches.appleartistlogo;

import java.text.Normalizer;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Conservative cross-service matching for Apple Music and YouTube Music titles.
 *
 * Artist names and track titles are not identities by themselves. This helper
 * only normalizes spelling/formatting; callers still require a shared catalogue
 * title before accepting an Apple artist candidate.
 */
public final class AppleCatalogueMatcher {
    private AppleCatalogueMatcher() {
    }

    /** Normalize artist names; Apple's KR$NA and YouTube's Krsna are equivalent. */
    public static String artistKey(String name) {
        if (name == null) return "";
        return fold(name.replace('$', 's'));
    }

    /**
     * Normalize a track/release title across Apple and YouTube.
     * Apple commonly adds parenthetical/bracketed editions and "- Single"/"- EP".
     * Very short titles are deliberately excluded because they are weak evidence.
     */
    public static String titleKey(String title) {
        if (title == null) return null;
        String value = title.trim();
        int parenthetical = value.indexOf(" (");
        if (parenthetical >= 0) value = value.substring(0, parenthetical);
        int bracketed = value.indexOf(" [");
        if (bracketed >= 0) value = value.substring(0, bracketed);
        value = value.replaceFirst("(?i)\\s+-\\s+(single|ep)$", "");
        String key = fold(value);
        return key.length() >= 4 ? key : null;
    }

    /** Build the set of useful title keys supplied by the YouTube artist page. */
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
