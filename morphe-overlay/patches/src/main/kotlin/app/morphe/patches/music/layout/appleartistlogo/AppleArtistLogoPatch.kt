/*
 * Diagnostic build for isolating the YouTube Music force-close.
 * Target baseline: YouTube Music 9.47.53.4 (94753240).
 */
package app.morphe.patches.music.layout.appleartistlogo

import app.morphe.patcher.patch.patch

@Suppress("unused")
val appleArtistLogoPatch = patch(
    name = "Apple Music artist logos",
    description = "Diagnostic no-injection build to verify patch application without runtime hooks."
) {
    compatibleWith(APPLE_ARTIST_LOGO_COMPATIBILITY)

    // Intentionally do not inject methods or load the extension.
    // If this build launches, the crash is isolated to the previous runtime
    // hooks/extension path rather than the package/catalogue compatibility.
    execute { }
}
