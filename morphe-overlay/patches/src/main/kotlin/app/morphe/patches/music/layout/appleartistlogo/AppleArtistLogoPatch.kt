/*
 * Apple Music artist wordmarks for YouTube Music 9.47.53 (version code 94753240).
 */
package app.morphe.patches.music.layout.appleartistlogo

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.util.inputStreamFromBundledResource
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/music/patches/appleartistlogo/AppleArtistLogoPatch;"

@Suppress("unused")
val appleArtistLogoPatch = patch(
    name = "Apple Music artist logos",
    description = "Shows verified transparent Apple Music artist wordmarks on YouTube Music artist pages."
) {
    dependsOn(sharedExtensionPatch)
    compatibleWith(APPLE_ARTIST_LOGO_COMPATIBILITY)

    execute {
        // Stage the add-on declaration as a raw APK entry. Morphe's stock Settings
        // patch consumes and deletes this file in its finalize block after all patches
        // have executed. Merely packaging the XML in this .mpp is not sufficient.
        val declarationStream = inputStreamFromBundledResource("addon", "morphe_addon_prefs.xml")
            ?: throw IllegalStateException("Missing bundled Apple artist-logo preference declaration")
        declarationStream.use { stream ->
            resourceFile("morphe_addon_prefs.xml", copy = false).writeBytes(stream.readBytes())
        }

        ActiveBrowseRouteFingerprint.let { fingerprint ->
            fingerprint.method.apply {
                // Read the original match before inserting at index 0: that insertion shifts
                // every original instruction index by one.
                val index = fingerprint.instructionMatches.single().index
                // IPUT_OBJECT uses DEX format 22c (two registers plus a field reference).
                val instruction = getInstruction(index) as TwoRegisterInstruction
                val register = instruction.registerA

                // Invalidate the previous artist as soon as YTM starts processing a new route.
                addInstruction(
                    0,
                    "invoke-static {}, $EXTENSION_CLASS->safeClearActiveBrowseId()V"
                )

                // After the entry insertion,
                // the callback belongs at original index + 2 (after the field write).
                addInstruction(
                    index + 2,
                    "invoke-static/range { v$register .. v$register }, " +
                        "$EXTENSION_CLASS->safeSetActiveBrowseId(Ljava/lang/String;)V"
                )
            }
        }

        BrowseResponseBindFingerprint.let { fingerprint ->
            fingerprint.method.apply {
                // IPUT_OBJECT (format 22c) stores the response wrapper from register A; B is the BrowseModel instance.
                val index = fingerprint.instructionMatches.single().index
                val instruction = getInstruction(index) as TwoRegisterInstruction
                val register = instruction.registerA
                addInstruction(
                    index + 1,
                    "invoke-static/range { v$register .. v$register }, " +
                        "$EXTENSION_CLASS->safeOnBrowseResponseBound(Ljava/lang/Object;)V"
                )
            }
        }

        ArtistHeaderBindFingerprint.method.apply {
            // The presenter is p0. Run after the model has been bound so its title and host views exist.
            val returnIndex = implementation!!.instructions.count() - 1
            addInstruction(
                returnIndex,
                "invoke-static/range { p0 .. p0 }, " +
                    "$EXTENSION_CLASS->safeOnArtistHeaderBound(Ljava/lang/Object;)V"
            )
        }
    }

}
