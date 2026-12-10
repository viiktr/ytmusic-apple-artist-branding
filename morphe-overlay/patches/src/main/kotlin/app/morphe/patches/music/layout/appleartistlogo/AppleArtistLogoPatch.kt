/*
 * Project overlay for Morphe patches.
 * Target: YouTube Music 9.47.53.4 (94753240).
 */
package app.morphe.patches.music.layout.appleartistlogo

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.layout.appleartistlogo.APPLE_ARTIST_LOGO_COMPATIBILITY
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/music/patches/appleartistlogo/AppleArtistLogoPatch;"

@Suppress("unused")
val appleArtistLogoPatch = patch(
    name = "Apple Music artist logos",
    description = "Shows verified Apple Music artist wordmarks on YouTube Music artist pages."
) {
    dependsOn(sharedExtensionPatch)
    compatibleWith(APPLE_ARTIST_LOGO_COMPATIBILITY)

    execute {
        // Publish the current page ID only after YTM has stored it on Lgbb.m.
        ActiveBrowseRouteFingerprint.method.apply {
            val match = ActiveBrowseRouteFingerprint.instructionMatches.single()
            val instruction = getInstruction<TwoRegisterInstruction>(match.index)
            val browseIdRegister = instruction.registerA

            addInstruction(
                match.index + 1,
                "invoke-static/range { v$browseIdRegister .. v$browseIdRegister }, " +
                    "$EXTENSION_CLASS->safeSetActiveBrowseId(Ljava/lang/String;)V"
            )

            // Invalidate the previous route before any early return in this handler.
            addInstruction(
                0,
                "invoke-static {}, $EXTENSION_CLASS->safeClearActiveBrowseId()V"
            )
        }

        // Capture the actual browse response after BrowseController has placed it
        // into the BrowseModel. Lgjc.apply(...) copies Lwed.a (the response proto)
        // into Lhbr.h; the callback is route-scoped and does not trigger network work.
        BrowseResponseBindFingerprint.method.apply {
            val match = BrowseResponseBindFingerprint.instructionMatches.single()
            val instruction = getInstruction<TwoRegisterInstruction>(match.index)
            val responseRegister = instruction.registerA
            addInstruction(
                match.index + 1,
                "invoke-static/range { v$responseRegister .. v$responseRegister }, " +
                    "$EXTENSION_CLASS->safeOnBrowseResponseBound(Ljava/lang/Object;)V"
            )
        }

        // Run only after the artist presenter has finished binding its Lanxw model.
        ArtistHeaderBindFingerprint.method.apply {
            val insertIndex = implementation!!.instructions.lastIndex
            addInstruction(
                insertIndex,
                "invoke-static/range { p0 .. p0 }, " +
                    "$EXTENSION_CLASS->safeOnArtistHeaderBound(Ljava/lang/Object;)V"
            )
        }
    }
}
