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
import app.morphe.patches.shared.misc.litho.node.ComponentPatchFingerprint
import app.morphe.patches.shared.misc.litho.node.LazilyConvertedElementPatchFingerprint
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/music/patches/appleartistlogo/AppleArtistLogoPatch;"

@Suppress("unused")
val appleArtistLogoPatch = patch(
    name = "Apple Music artist logos",
    description = "Shows verified transparent Apple Music artist wordmarks on YouTube Music artist pages."
) {
    // Keep this add-on isolated from ConversionContextPatch. Morphe already applies that
    // shared patch through core features such as Downloads/TextComponent; importing the
    // stock treeNodeElementHookPatch here duplicates its interface injection.
    dependsOn(sharedExtensionPatch)
    compatibleWith(APPLE_ARTIST_LOGO_COMPATIBILITY)

    execute {
        // Observe both Litho callbacks directly. Do not depend on Morphe's treeNodeElementHookPatch:
        // that patch pulls in ConversionContextPatch, which is already injected by core patches.
        ComponentPatchFingerprint.method.addInstruction(
            0,
            "invoke-static { p0, p1 }, $EXTENSION_CLASS->safeOnTreeNodeResultLoaded(Ljava/lang/CharSequence;Ljava/util/List;)V"
        )
        LazilyConvertedElementPatchFingerprint.method.addInstruction(
            0,
            "invoke-static { p0, p1 }, $EXTENSION_CLASS->safeOnTreeNodeResultLoaded(Ljava/lang/CharSequence;Ljava/util/List;)V"
        )

        // Stage the add-on declaration for Morphe's existing Settings patch to merge.
        // Do not depend on settingsPatch here: it is already supplied by the main Morphe
        // source. Pulling it into this add-on bundle creates a second SettingsPatch graph,
        // which attempts to add MORPHE_BRANDING.TXT a second time and aborts clean APKs.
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
                addInstruction(
                    index + 3,
                    "invoke-static/range { p2 .. p2 }, " +
                        "$EXTENSION_CLASS->safeTraceRouteArguments(Ljava/util/Map;)V"
                )
            }
        }

        // Trace the route getter as an independent route-lifecycle signal. The event handler
        // hook above may not run on every navigation path; this tells us whether YTM reads
        // the route ID elsewhere while rendering an artist page.
        ActiveBrowseRouteGetterFingerprint.method.apply {
            val returnIndices = implementation!!.instructions
                .mapIndexedNotNull { index, instruction ->
                    if (instruction.opcode == Opcode.RETURN_OBJECT) index else null
                }
                .sortedDescending()

            check(returnIndices.isNotEmpty()) {
                "Active browse route getter has no RETURN_OBJECT exit to hook"
            }

            returnIndices.forEach { index ->
                val instruction = getInstruction(index) as OneRegisterInstruction
                val register = instruction.registerA
                addInstruction(
                    index,
                    "invoke-static/range { v$register .. v$register }, " +
                        "$EXTENSION_CLASS->safeTraceActiveBrowseIdRead(Ljava/lang/String;)V"
                )
            }
        }

        BrowseResponseBindFingerprint.let { fingerprint ->
            fingerprint.method.apply {
                // Trace every invocation first: this is a multi-purpose synthetic lambda dispatcher.
                addInstruction(
                    0,
                    "invoke-static/range { p0 .. p0 }, " +
                        "$EXTENSION_CLASS->safeTraceBrowseCallbackEntered(Ljava/lang/Object;)V"
                )

                // Capture the value at the exact BrowseModel.response assignment.
                // The callback dispatcher is multi-purpose: entry/return tracing alone
                // does not expose the response on the branch that stores it. The original
                // field-write index shifts by one after the entry hook above.
                val responseAssignmentIndex = fingerprint.instructionMatches.single().index + 1
                val responseAssignment = getInstruction(responseAssignmentIndex) as TwoRegisterInstruction
                val responseRegister = responseAssignment.registerA
                addInstruction(
                    responseAssignmentIndex + 1,
                    "invoke-static/range { v$responseRegister .. v$responseRegister }, " +
                        "$EXTENSION_CLASS->safeOnBrowseResponseBound(Ljava/lang/Object;)V"
                )

                // Trace every normal return as well. This tells us whether this synthetic
                // dispatcher completed and which result object it returned.
                val returnIndices = implementation!!.instructions
                    .mapIndexedNotNull { returnIndex, item ->
                        if (item.opcode == Opcode.RETURN_OBJECT) returnIndex else null
                    }
                    .sortedDescending()
                check(returnIndices.isNotEmpty()) {
                    "Browse response callback has no RETURN_OBJECT exit to trace"
                }
                returnIndices.forEach { returnIndex ->
                    val resultRegister = getInstruction(returnIndex) as OneRegisterInstruction
                    val result = resultRegister.registerA
                    addInstruction(
                        returnIndex,
                        "invoke-static/range { v$result .. v$result }, " +
                            "$EXTENSION_CLASS->safeTraceBrowseCallbackReturned(Ljava/lang/Object;)V"
                    )
                }
            }
        }

        // Trace Ljax.b(Class): the exact method that registers Lanxw with an Ljbq
        // factory using switch key 5. Reuse the defensive factory trace callbacks here;
        // the logged object class (Ljax) distinguishes registration from Ljbq.a().
        ArtistHeaderRegistrationFingerprint.method.apply {
            addInstruction(
                0,
                "invoke-static/range { p0 .. p1 }, " +
                    "$EXTENSION_CLASS->safeTraceArtistFactoryEntered(Ljava/lang/Object;Ljava/lang/Object;)V"
            )

            val returnIndices = implementation!!.instructions
                .mapIndexedNotNull { index, instruction ->
                    if (instruction.opcode == Opcode.RETURN_VOID) index else null
                }
                .sortedDescending()
            check(returnIndices.isNotEmpty()) {
                "Artist header registration method has no RETURN_VOID exit to trace"
            }
            returnIndices.forEach { index ->
                addInstruction(
                    index,
                    "invoke-static/range { p0 .. p0 }, " +
                        "$EXTENSION_CLASS->safeTraceArtistFactoryReturned(Ljava/lang/Object;)V"
                )
            }
        }

        // Capture every fully initialized Lwed wrapper around an Lalts browse response.
        // This is a broader, exact-binary hook than the BrowseController synthetic dispatcher:
        // it also catches wrappers created through alternate response paths.
        BrowseResponseWrapperConstructorFingerprint.method.apply {
            val returnIndices = implementation!!.instructions
                .mapIndexedNotNull { index, instruction ->
                    if (instruction.opcode == Opcode.RETURN_VOID) index else null
                }
                .sortedDescending()
            check(returnIndices.isNotEmpty()) {
                "Browse response wrapper constructor has no RETURN_VOID exit to hook"
            }
            returnIndices.forEach { index ->
                addInstruction(
                    index,
                    "invoke-static/range { p0 .. p0 }, " +
                        "$EXTENSION_CLASS->safeOnBrowseResponseBound(Ljava/lang/Object;)V"
                )
            }
        }

        // Trace the actual model-to-factory registrations in Ljax.b(Class).
        // In the target APK, Ladrk.d(Class, Ladrh) receives the model class in
        // register D and its Ljbq factory in register E. This confirms whether
        // Lanxw is really paired with the cid=5 instance at runtime.
        ArtistHeaderRegistrationFingerprint.method.apply {
            val registrationIndices = implementation!!.instructions
                .mapIndexedNotNull { index, instruction ->
                    val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                    if (instruction.opcode == Opcode.INVOKE_INTERFACE
                        && reference?.definingClass == "Ladrk;"
                        && reference.name == "d"
                        && reference.returnType == "V"
                        && reference.parameterTypes == listOf("Ljava/lang/Class;", "Ladrh;")
                    ) index else null
                }
                .sortedDescending()

            check(registrationIndices.isNotEmpty()) {
                "Artist header registration method has no Ladrk.d(Class, Ladrh) call"
            }

            registrationIndices.forEach { index ->
                val invoke = getInstruction(index) as FiveRegisterInstruction
                val modelClassRegister = invoke.registerD
                val factoryRegister = invoke.registerE
                addInstruction(
                    index,
                    "invoke-static { v$modelClassRegister, v$factoryRegister }, " +
                        "$EXTENSION_CLASS->safeTraceFactoryRegistration(Ljava/lang/Class;Ljava/lang/Object;)V"
                )
            }
        }

        // Trace every Ljbq instance as it is created. This captures the actual
        // switch key even if Ljax registration is not observed at runtime.
        ArtistHeaderFactoryConstructorFingerprint.method.apply {
            val returnIndices = implementation!!.instructions
                .mapIndexedNotNull { index, instruction ->
                    if (instruction.opcode == Opcode.RETURN_VOID) index else null
                }
                .sortedDescending()
            check(returnIndices.isNotEmpty()) {
                "Artist header factory constructor has no RETURN_VOID exit to hook"
            }
            returnIndices.forEach { index ->
                addInstruction(
                    index,
                    "invoke-static/range { p0 .. p0 }, " +
                        "$EXTENSION_CLASS->safeTraceArtistFactoryConstructed(Ljava/lang/Object;)V"
                )
            }
        }

        // Trace both entry and each normal return of the exact factory registered for Lanxw.
        // The return trace reveals whether the factory selected Ljcn or another presenter.
        ArtistHeaderFactoryFingerprint.method.apply {
            addInstruction(
                0,
                "invoke-static/range { p0 .. p1 }, " +
                    "$EXTENSION_CLASS->safeTraceArtistFactoryEntered(Ljava/lang/Object;Ljava/lang/Object;)V"
            )

            val returnIndices = implementation!!.instructions
                .mapIndexedNotNull { index, instruction ->
                    if (instruction.opcode == Opcode.RETURN_OBJECT) index else null
                }
                .sortedDescending()
            check(returnIndices.isNotEmpty()) {
                "Artist header factory has no RETURN_OBJECT exit to trace"
            }
            returnIndices.forEach { index ->
                val resultInstruction = getInstruction(index) as OneRegisterInstruction
                val resultRegister = resultInstruction.registerA
                addInstruction(
                    index,
                    "invoke-static/range { v$resultRegister .. v$resultRegister }, " +
                        "$EXTENSION_CLASS->safeTraceArtistFactoryReturned(Ljava/lang/Object;)V"
                )
            }
        }

        ArtistHeaderPresenterConstructorFingerprint.method.apply {
            // The exact target factory can instantiate Ljcn before its model binder runs.
            // Trace constructor completion separately from the later il(...) binding.
            val returnIndices = implementation!!.instructions
                .mapIndexedNotNull { index, instruction ->
                    if (instruction.opcode == Opcode.RETURN_VOID) index else null
                }
                .sortedDescending()

            check(returnIndices.isNotEmpty()) {
                "Artist header presenter constructor has no RETURN_VOID exit to hook"
            }

            returnIndices.forEach { index ->
                addInstruction(
                    index,
                    "invoke-static/range { p0 .. p0 }, " +
                        "$EXTENSION_CLASS->safeTraceArtistPresenterConstructed(Ljava/lang/Object;)V"
                )
            }
        }


        // Hook the alternate Ljcc presenter independently. Keep Ljcn's known f/g
        // binding first; Ljcc fields are resolved reflectively in the extension.
        ArtistHeaderAlternateBindFingerprint.method.apply {
            addInstruction(
                0,
                "invoke-static/range { p0 .. p0 }, " +
                    "$EXTENSION_CLASS->safeTraceAlternateArtistHeaderEntered(Ljava/lang/Object;)V"
            )

            val returnIndices = implementation!!.instructions
                .mapIndexedNotNull { index, instruction ->
                    if (instruction.opcode == Opcode.RETURN_VOID) index else null
                }
                .sortedDescending()
            check(returnIndices.isNotEmpty()) {
                "Alternate artist header presenter has no RETURN_VOID exit to hook"
            }
            returnIndices.forEach { index ->
                addInstruction(
                    index,
                    "invoke-static/range { p0 .. p0 }, " +
                        "$EXTENSION_CLASS->safeOnAlternateArtistHeaderBound(Ljava/lang/Object;)V"
                )
            }
        }

        ArtistHeaderBindFingerprint.method.apply {
            // Trace entry separately from the post-bind callback. If entry appears without
            // the bound callback, the method is entered but its exit path differs.
            addInstruction(
                0,
                "invoke-static/range { p0 .. p0 }, " +
                    "$EXTENSION_CLASS->safeTraceArtistHeaderEntered(Ljava/lang/Object;)V"
            )

            // Hook every normal exit, not merely the last instruction in the
            // implementation. Some obfuscated presenter variants have multiple
            // return paths; missing one leaves the header uncaptured for that path.
            val returnIndices = implementation!!.instructions
                .mapIndexedNotNull { index, instruction ->
                    if (instruction.opcode == Opcode.RETURN_VOID) index else null
                }
                .sortedDescending()

            check(returnIndices.isNotEmpty()) {
                "Artist header presenter has no RETURN_VOID exit to hook"
            }

            // Insert from the end so earlier instruction indices remain stable.
            returnIndices.forEach { index ->
                addInstruction(
                    index,
                    "invoke-static/range { p0 .. p0 }, " +
                        "$EXTENSION_CLASS->safeOnArtistHeaderBound(Ljava/lang/Object;)V"
                )
            }
        }


    }

}
