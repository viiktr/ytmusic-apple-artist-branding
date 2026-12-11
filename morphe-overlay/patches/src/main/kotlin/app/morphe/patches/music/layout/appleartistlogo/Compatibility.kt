package app.morphe.patches.music.layout.appleartistlogo

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

/*
 * Keep this list independent from Morphe's shared YouTube Music compatibility.
 * The inherited list includes old releases such as 9.35.x that were never
 * fingerprinted for this patch. 9.47.53 is experimental: its fingerprints
 * were inspected, but runtime validation is still pending.
 */
internal val APPLE_ARTIST_LOGO_COMPATIBILITY = Compatibility(
    name = "YouTube Music",
    packageName = "com.google.android.apps.youtube.music",
    apkFileType = ApkFileType.APK_REQUIRED,
    appIconColor = 0xFF0000,
    signatures = setOf(
        "6a2f65ec694a6a632acdcb5080912a565f903d4b8d83f0eb8e44fbdf2660d8e1",
        "a2a1ad7ba7f41dfca4514e2afeb90691719af6d0fdbed4b09bbf0ed897701ceb"
    ),
    targets = listOf(
        AppTarget(
            version = "9.47.53",
            minSdk = 28,
            isExperimental = true
        )
    )
)
