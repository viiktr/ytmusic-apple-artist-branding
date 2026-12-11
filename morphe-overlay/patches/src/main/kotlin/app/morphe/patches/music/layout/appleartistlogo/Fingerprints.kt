/*
 * Target fingerprints verified against YouTube Music 9.47.53.4 (94753240).
 */
package app.morphe.patches.music.layout.appleartistlogo

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.fieldAccess
import com.android.tools.smali.dexlib2.Opcode

/**
 * Lgbb.e(...) stores the active page browse ID in Lgbb.m.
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

/**
 * The artist immersive-header presenter binds the Lanxw model here.
 */
internal object ArtistHeaderBindFingerprint : Fingerprint(
    definingClass = "Ljcn;",
    name = "il",
    returnType = "V",
    parameters = listOf("Ladrb;", "Ljava/lang/Object;")
)
/**
 * Getter for the active page browse ID. Trace reads independently of page-event dispatch.
 */
internal object ActiveBrowseRouteGetterFingerprint : Fingerprint(
    definingClass = "Lgbb;",
    name = "b",
    returnType = "Ljava/lang/String;",
    parameters = emptyList()
)
