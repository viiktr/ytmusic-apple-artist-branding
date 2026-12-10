/*
 * Apple Music artist wordmarks for YouTube Music 9.47.53.4.
 */
package app.morphe.patches.music.layout.appleartistlogo

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.readXml
import app.morphe.patcher.patch.resourceXml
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

    /*
     * The stock Morphe Settings patch finalizes the three preference XML variants.
     * This patch name sorts before "Settings", so patch finalization runs after that
     * stock patch. Merge our bundled declaration explicitly at that point; merely
     * shipping morphe_addon_prefs.xml in an .mpp does not put it in the target APK.
     */
    finalize {
        val declarationStream = inputStreamFromBundledResource("addon", "morphe_addon_prefs.xml")
            ?: throw PatchException("Missing bundled Apple artist-logo preference declaration")

        readXml(declarationStream).use { declaration ->
            val screen = declaration.root.children.singleOrNull()
                ?: throw PatchException("Invalid Apple artist-logo preference declaration: expected one screen")
            val screenKey = screen.attribute("key")
                ?: throw PatchException("Apple artist-logo preference declaration has no target screen key")
            val preference = screen.children.singleOrNull()
                ?: throw PatchException("Apple artist-logo preference declaration must contain one preference")
            val preferenceKey = preference.attribute("android:key")
                ?: throw PatchException("Apple artist-logo switch has no preference key")

            val preferenceFiles = arrayOf(
                "res/xml/morphe_prefs.xml",
                "res/xml/morphe_prefs_icons.xml",
                "res/xml/morphe_prefs_icons_bold.xml"
            )

            preferenceFiles.forEach { file ->
                resourceXml(file).use { xml ->
                    val root = xml.elements("PreferenceScreen").first()
                    val target = findPreferenceByKey(root, screenKey)
                        ?: throw PatchException("Morphe settings screen not found: $screenKey")
                    if (findPreferenceByKey(root, preferenceKey) == null) {
                        target.appendCopy(preference)
                    }
                }
            }
        }
    }
}

private fun findPreferenceByKey(
    parent: app.morphe.patcher.xml.XmlElement,
    key: String
): app.morphe.patcher.xml.XmlElement? {
    parent.children.forEach { child ->
        if (child.attribute("android:key") == key) return child
        findPreferenceByKey(child, key)?.let { return it }
    }
    return null
}
