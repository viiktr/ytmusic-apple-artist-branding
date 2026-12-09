/*
 * Project overlay for Morphe patches.
 * Target: YouTube Music 9.47.53.4 (94753240).
 *
 * This file is maintained in the standalone artist-branding repository and is
 * copied into a Morphe patches checkout by the integration build.
 */
package app.morphe.patches.music.layout.appleartistlogo

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.fieldAccess
import com.android.tools.smali.dexlib2.Opcode

/**
 * Lgbb.e(...) extracts the current browse route from page metadata and stores
 * it in Lgbb.m. The field write is the exact route-state handoff identified
 * in the 9.47.53.4 target DEX.
 */
internal object ActiveBrowseRouteFingerprint : Fingerprint(
    definingClass = "Lgbb;",
    name = "e",
    returnType = "V",
    parameters = listOf("Lakdw;", "Ljava/util/Map;", "Lgjv;"),
    filters = listOf(
        fieldAccess(
            opcode = Opcode.IPUT_OBJECT,
            definingClass = "Lgbb;",
            name = "m",
            type = "Ljava/lang/String;"
        )
    )
)
