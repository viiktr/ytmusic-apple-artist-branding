# YouTube Music — Apple-style Artist Branding

An independent Android mod project exploring Apple Music-style transparent artist wordmarks in YouTube Music artist-page headers.

**This project is separate from ReVera.** The intended deliverable is a Morphe patch and its runtime extension—not a separately repackaged client APK.

## Install the patch source

[**Add Apple Artist Branding to Morphe**](https://morphe.software/add-source?github=viiktr/ytmusic-apple-artist-branding&name=Apple%20Artist%20Branding)

Open the link on Android with Morphe Manager installed, review the source details, and confirm **Add source**. Then refresh the source list and download its patch bundle. This adds the patch source; it does not patch YouTube Music automatically.

## Target

- App: YouTube Music for Android
- Package: `com.google.android.apps.youtube.music`
- Verified target: **9.47.53.4 (version code 94753240), ARM64**
- APK SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`
- Baseline: clean, unmodified APK supplied by the project owner

## Intended result

On a verified artist-channel page, resolve the artist's transparent Apple Music wordmark and display it over the existing artist hero without obscuring controls. Preserve the original YouTube Music header whenever identity matching, network access, image loading, or view lifecycle checks fail.

The identity gate is a YouTube artist channel browse ID beginning with `UC`. `FEmusic_immersive` is the Samples tab and is not an artist identifier.

## Status

<details>
<summary>Current status: reverse engineering and resolver groundwork; no integrated Morphe patch yet</summary>

- [x] Dedicated repository created.
- [x] Recover and inspect the exact 9.47.53.4 ARM64 APK.
- [x] Identify the artist immersive-header presenter and binding method.
- [x] Verify the model-to-presenter factory mapping.
- [x] Trace the current route from page metadata through `Lgbb.e(...)` to `Lgbb.m`.
- [x] Add an Apple artist catalogue/page resolver with conservative same-name rejection.
- [x] Add generation-scoped artist route state and lifecycle unit tests.
- [x] Identify the inherited `header_info_container` FrameLayout as the preferred overlay host.
- [ ] Extract the artist's YTM catalogue titles for Apple-catalogue identity verification.
- [ ] Implement the Morphe Kotlin patch and Java extension hook.
- [ ] Build the Morphe patch against 9.47.53.4 and test on-device.

</details>

**No working Morphe patch or installable artifact exists yet.** The current Gradle project tests the platform-independent resolver and route-state logic only.

## Morphe integration shape

Morphe's current music patch architecture uses:
- Kotlin patch definitions under `patches/src/main/kotlin/app/morphe/patches/music/`.
- Java runtime extension code under `extensions/music/src/main/java/app/morphe/extension/music/`.
- A patch dependency on the shared music extension so injected calls resolve to the runtime class.

This repository will keep the feature source and a reproducible build workflow separate from ReVera. The workflow can overlay the feature source into a clean Morphe patches checkout for compilation; no desktop setup is required from the project owner.

## Repository layout

- `docs/RESEARCH.md` — APK and BitChord research.
- `docs/IMPLEMENTATION_STATUS.md` — verified work and remaining integration tasks.
- `docs/ARTIST_ROUTE_TRACE.md` — exact presenter, factory, and route trace.
- `android/src/main/java/dev/viiktr/ytmusicbranding/AppleArtistLogoResolver.java` — Apple catalogue and logo metadata resolver.
- `android/src/main/java/dev/viiktr/ytmusicbranding/ArtistRouteState.java` — generation-scoped `UC...` route state.
- `android/src/test/java/` — JVM tests for resolver parsing and route invalidation.

## Important notes

- The target YouTube Music APK is not included or redistributed here.
- This project is unofficial and is not affiliated with Google, YouTube, Apple, or Morphe.
- Do not assume compatibility with other YouTube Music versions until their fingerprints are inspected.
- Do not install an artifact unless a tested release is explicitly published.
