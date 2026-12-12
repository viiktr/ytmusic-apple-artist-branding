/*
 * Target app version: YouTube Music 9.47.53 (version code 94753240).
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
 * Getter for the active page browse ID. Trace reads independently of page-event dispatch.
 */
internal object ActiveBrowseRouteGetterFingerprint : Fingerprint(
    definingClass = "Lgbb;",
    name = "b",
    returnType = "Ljava/lang/String;",
    parameters = emptyList()
)

/**
 * BrowseController's async result callback copies the parsed response wrapper
 * into BrowseModel.response (Lhbr.h).
 */
internal object BrowseResponseBindFingerprint : Fingerprint(
    definingClass = "Lgjc;",
    name = "apply",
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;"),
    filters = listOf(
        fieldAccess(
            opcode = Opcode.IPUT_OBJECT,
            definingClass = "Lhbr;",
            name = "h",
            type = "Ljava/lang/Object;"
        )
    )
)

/**
 * Every completed Lwed(Lalts) constructor wraps a parsed browse response.
 * Hooking the wrapper itself covers response paths that do not pass through
 * the BrowseController synthetic apply() dispatcher.
 */
internal object BrowseResponseWrapperConstructorFingerprint : Fingerprint(
    definingClass = "Lwed;",
    name = "<init>",
    returnType = "V",
    parameters = listOf("Lalts;")
)

/**
 * Factory registered for the Lanxw artist header model. Its switch case 5
 * constructs Ljcn in the exact target APK.
 */
internal object ArtistHeaderFactoryFingerprint : Fingerprint(
    definingClass = "Ljbq;",
    name = "a",
    returnType = "Ladrd;",
    parameters = listOf("Landroid/view/ViewGroup;")
)

/**
 * Ljbq factory constructor. Trace the switch key at creation time, independent
 * of whether its registration or factory dispatch method is observed.
 */
internal object ArtistHeaderFactoryConstructorFingerprint : Fingerprint(
    definingClass = "Ljbq;",
    name = "<init>",
    returnType = "V",
    parameters = listOf("Ljava/lang/Object;", "Landroid/view/View;", "I")
)

/**
 * The artist immersive-header presenter constructor, verified in target DEX.
 * Its return is traced to distinguish presenter creation from model binding.
 */
internal object ArtistHeaderPresenterConstructorFingerprint : Fingerprint(
    definingClass = "Ljcn;",
    name = "<init>",
    returnType = "V",
    parameters = listOf(
        "Landroid/content/Context;",
        "Ladml;",
        "Liyg;",
        "Lgiq;",
        "Ljhf;",
        "Laimm;",
        "Lils;",
        "Liux;",
        "Lbfj;",
        "Landroid/view/View;"
    )
)

/**
 * Verified directly in the target YouTube Music 9.47.53 DEX:
 * Ljcn.il(Ladrb;Ljava/lang/Object;)V casts the model to Lanxw and binds
 * the artist immersive header. Keep this exact obfuscated descriptor.
 */
internal object ArtistHeaderBindFingerprint : Fingerprint(
    definingClass = "Ljcn;",
    name = "il",
    returnType = "V",
    parameters = listOf("Ladrb;", "Ljava/lang/Object;")
)

/**
 * Runtime artist-page header bridge. Ljcc.il(Object) casts to Lanwe and delegates
 * to its concrete i(Ladrb;Lanwe;)V binder.
 */
internal object ArtistHeaderAlternateBindFingerprint : Fingerprint(
    definingClass = "Ljcc;",
    name = "il",
    returnType = "V",
    parameters = listOf("Ladrb;", "Ljava/lang/Object;")
)

/**
 * Registers YTM header-model classes with their view factories.
 * Lanxw is registered with an Ljbq factory whose constructor switch key is 5.
 */
internal object ArtistHeaderRegistrationFingerprint : Fingerprint(
    definingClass = "Ljax;",
    name = "b",
    returnType = "V",
    parameters = listOf("Ljava/lang/Class;")
)
