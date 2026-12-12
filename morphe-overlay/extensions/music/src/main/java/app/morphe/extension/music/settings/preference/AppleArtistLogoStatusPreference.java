/*
 * Read-only live progress panel for Apple artist logo diagnostics.
 * Tapping opens a selectable report with an explicit Copy action.
 */
package app.morphe.extension.music.settings.preference;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.preference.Preference;
import android.util.AttributeSet;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.app.AlertDialog;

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
        setSelectable(true);
        setPersistent(false);
        updateSummary(Setting.preferences.preferences);
        Setting.preferences.preferences.registerOnSharedPreferenceChangeListener(listener);
    }

    private static String value(SharedPreferences preferences, String key, String fallback) {
        String result = preferences.getString(key, fallback);
        return result == null || result.trim().isEmpty() ? fallback : result;
    }

    private static String buildReport(SharedPreferences preferences) {
        boolean enabled = preferences.getBoolean(ENABLED_KEY, true);
        return "Apple Music artist logos diagnostics\\n" +
                "Feature: " + (enabled ? "Enabled" : "Disabled") + "\\n" +
                "Current artist: " + value(preferences, ARTIST_KEY, "Waiting for an artist page") + "\\n" +
                "Artist ID: " + value(preferences, ARTIST_ID_KEY, "Not detected") + "\\n" +
                "Apple lookup: " + value(preferences, APPLE_KEY, "Not started") + "\\n" +
                "Logo display: " + value(preferences, DISPLAY_KEY, "Waiting") + "\\n" +
                "Catalogue extraction: " + value(preferences, CATALOGUE_KEY, "Not scanned") + "\\n" +
                "Artist title hierarchy: " + value(preferences, "morphe_apple_artist_logos_progress_titles", "Not scanned") + "\\n" +
                "Located section schema: " + value(preferences, "morphe_apple_artist_logos_progress_section_schema", "Not captured yet") + "\\n" +
                "Litho render trace: " + value(preferences, "morphe_apple_artist_logos_progress_litho", "No Litho callbacks captured yet") + "\\n" +
                "Last diagnostic: " + value(preferences, STATUS_KEY, "Waiting for an artist page.");
    }

    private void updateSummary(SharedPreferences preferences) {
        setSummary(buildReport(preferences) + "\\n\\nTap to open and copy diagnostics");
    }

    private void showReportDialog() {
        String report = buildReport(Setting.preferences.preferences);
        TextView text = new TextView(getContext());
        text.setText(report);
        text.setTextIsSelectable(true);
        text.setTextSize(13);
        int padding = (int) (16 * getContext().getResources().getDisplayMetrics().density);
        text.setPadding(padding, padding, padding, padding);

        ScrollView scroll = new ScrollView(getContext());
        scroll.addView(text, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(getContext())
                .setTitle("Apple artist logo diagnostics")
                .setView(scroll)
                .setNegativeButton("Close", null)
                .setPositiveButton("Copy report", (dialog, which) -> copyReport(report))
                .show();
    }

    private void copyReport(String report) {
        try {
            ClipboardManager clipboard = (ClipboardManager) getContext()
                    .getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null) {
                Toast.makeText(getContext(), "Clipboard unavailable", Toast.LENGTH_SHORT).show();
                return;
            }
            clipboard.setPrimaryClip(ClipData.newPlainText("Apple Artist Logos diagnostics", report));
            Toast.makeText(getContext(), "Diagnostics copied", Toast.LENGTH_SHORT).show();
        } catch (Throwable error) {
            Toast.makeText(getContext(), "Could not copy diagnostics", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onClick() {
        super.onClick();
        showReportDialog();
    }

    @Override
    protected void onPrepareForRemoval() {
        super.onPrepareForRemoval();
        Setting.preferences.preferences.unregisterOnSharedPreferenceChangeListener(listener);
    }
}
