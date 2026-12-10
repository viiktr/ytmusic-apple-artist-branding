package app.morphe.extension.music.settings.preference;

import android.content.Context;
import android.preference.PreferenceManager;
import android.util.AttributeSet;

import app.morphe.extension.music.patches.appleartistlogo.AppleArtistLogoPatch;
import app.morphe.extension.shared.settings.preference.BooleanSettingPreference;

/**
 * Appearance switch that immediately applies changes to the artist wordmark overlay.
 */
@SuppressWarnings("deprecation")
public final class AppleArtistLogoSettingPreference extends BooleanSettingPreference {

    public AppleArtistLogoSettingPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected boolean persistBoolean(boolean value) {
        boolean saved = super.persistBoolean(value);
        if (saved) {
            AppleArtistLogoPatch.onSettingChanged(value);
        }
        return saved;
    }
}
