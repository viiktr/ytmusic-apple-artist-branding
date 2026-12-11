/*
 * Read-only live status row for Apple artist logo diagnostics.
 */
package app.morphe.extension.music.settings.preference;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.Preference;
import android.util.AttributeSet;

import app.morphe.extension.shared.settings.Setting;

@SuppressWarnings("deprecation")
public final class AppleArtistLogoStatusPreference extends Preference {
    private static final String STATUS_KEY = "morphe_apple_artist_logos_status";

    private final SharedPreferences.OnSharedPreferenceChangeListener listener =
            (preferences, key) -> {
                if (STATUS_KEY.equals(key)) updateSummary(preferences);
            };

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

    private void updateSummary(SharedPreferences preferences) {
        String status = preferences.getString(STATUS_KEY, "Waiting for an artist page.");
        setSummary(status);
    }

    @Override
    protected void onPrepareForRemoval() {
        super.onPrepareForRemoval();
        Setting.preferences.preferences.unregisterOnSharedPreferenceChangeListener(listener);
    }
}
