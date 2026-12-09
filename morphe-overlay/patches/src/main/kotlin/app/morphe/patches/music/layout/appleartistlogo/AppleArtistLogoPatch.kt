/*
 * Project overlay for Morphe patches.
 * Target: YouTube Music 9.47.53.4 (94753240).
 */
package app.morphe.patches.music.layout.appleartistlogo

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/music/patches/appleartistlogo/AppleArtistLogoPatch;"

/**
 * Establishes a route-scoped browse ID before the artist presenter is bound.
 *
 * The entry clear is intentional: if metadata parsing exits early, an old
 * UC... route must not remain eligible for a later recycled presenter.
 */
@Suppress("unused")
val appleArtistLogoPatch = patch(
    name = "Apple Music artist logos",
    description = "Shows verified Apple Music artist wordmarks on YouTube Music artist pages."
) {
    dependsOn(sharedExtensionPatch)
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        ActiveBrowseRouteFingerprint.method.apply {
            val match = ActiveBrowseRouteFingerprint.instructionMatches.single()
            val instruction = getInstruction<TwoRegisterInstruction>(match.index)
            val browseIdRegister = instruction.registerA

            // Insert after the IPUT_OBJECT that writes the parsed route into Lgbb.m.
            addInstruction(
                match.index + 1,
                "invoke-static/range { v$browseIdRegister .. v$browseIdRegister }, " +
                    "$EXTENSION_CLASS->setActiveBrowseId(Ljava/lang/String;)V"
            )

            // Clear on entry, before any early return or partial route parsing.
            addInstruction(
                0,
                "invoke-static {}, $EXTENSION_CLASS->clearActiveBrowseId()V"
            )
        }
    }
}
