/*
 * Read-only live progress panel for Apple artist logo diagnostics.
 */
package app.morphe.extension.music.settings.preference;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.Preference;
import android.util.AttributeSet;

import app.morphe.extension.shared.settings.Setting;

@SuppressWarnings("deprecation")
public final class AppleArtistLogoStatusPreference extends Preference {
    private static final String ENABLED_KEY = "morphe_apple_artist_logos_enabled";
    private static final String ARTIST_KEY = "morphe_apple_artist_logos_progress_artist";
    private static final String ARTIST_ID_KEY = "morphe_apple_artist_logos_progress_id";
    private static final String APPLE_KEY = "morphe_apple_artist_logos_progress_apple";
    private static final String DISPLAY_KEY = "morphe_apple_artist_logos_progress_display";
    private static final String CATALOGUE_KEY = "morphe_apple_artist_logos_progress_catalogue";
    private static final String STATUS_KEY = "morphe_apple_artist_logos_status";

    private final SharedPreferences.OnSharedPreferenceChangeListener listener =
            (preferences, key) -> updateSummary(preferences);

    public AppleArtistLogoStatusPreference(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        initialize();
    }

    public AppleArtistLogoStatusPreference(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        initialize();
    }

    public AppleArtistLogoStatusPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        initialize();
    }

    public AppleArtistLogoStatusPreference(Context context) {
        super(context);
        initialize();
    }

    private void initialize() {
        setSelectable(false);
        setPersistent(false);
        updateSummary(Setting.preferences.preferences);
        Setting.preferences.preferences.registerOnSharedPreferenceChangeListener(listener);
    }

    private static String value(SharedPreferences preferences, String key, String fallback) {
        String result = preferences.getString(key, fallback);
        return result == null || result.trim().isEmpty() ? fallback : result;
    }

    private void updateSummary(SharedPreferences preferences) {
        boolean enabled = preferences.getBoolean(ENABLED_KEY, true);
        String summary =
                "Feature: " + (enabled ? "Enabled" : "Disabled") + "\n" +
                "Current artist: " + value(preferences, ARTIST_KEY, "Waiting for an artist page") + "\n" +
                "Artist ID: " + value(preferences, ARTIST_ID_KEY, "Not detected") + "\n" +
                "Apple lookup: " + value(preferences, APPLE_KEY, "Not started") + "\n" +
                "Logo display: " + value(preferences, DISPLAY_KEY, "Waiting") + "\n" +
                "Catalogue extraction: " + value(preferences, CATALOGUE_KEY, "Not scanned") + "\n" +
                "Last diagnostic: " + value(preferences, STATUS_KEY, "Waiting for an artist page.");
        setSummary(summary);
    }

    @Override
    protected void onPrepareForRemoval() {
        super.onPrepareForRemoval();
        Setting.preferences.preferences.unregisterOnSharedPreferenceChangeListener(listener);
    }
}
