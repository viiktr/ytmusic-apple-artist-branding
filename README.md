# YouTube Music — Apple-style Artist Branding

An independent Android mod project exploring Apple Music-style transparent artist wordmarks in YouTube Music artist-page headers.

**This project is separate from ReVera.** The intended deliverable is a Morphe patch and its runtime extension—not a separately repackaged client APK.

## Install the patch source

[**Add Apple Artist Branding to Morphe**](https://morphe.software/add-source?github=viiktr/ytmusic-apple-artist-branding&name=Apple%20Artist%20Branding)

Open the link on Android with Morphe Manager installed, review the source details, and confirm **Add source**. Then refresh the source list and download its patch bundle. This adds the patch source; it does not patch YouTube Music automatically.

## Target

- App: YouTube Music for Android
- Package: `com.google.android.apps.youtube.music`
- Target: **9.47.53 (version code 94753240), ARM64**
- APK SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`
- Baseline: clean, unmodified APK supplied by the project owner

## Intended result

On a verified artist-channel page, resolve the artist's transparent Apple Music wordmark and display it over the existing artist hero without obscuring controls. Preserve the original YouTube Music header whenever identity matching, network access, image loading, or view lifecycle checks fail.

The identity gate is a YouTube artist channel browse ID beginning with `UC`. `FEmusic_immersive` is the Samples tab and is not an artist identifier.

## Current implementation status

- [x] Exact target APK previously inspected; its SHA-256 is recorded above.
- [x] Artist immersive-header presenter, binding method, factory mapping, and route handoff identified.
- [x] Morphe Kotlin patch and Java runtime extension hooks implemented.
- [x] Apple catalogue resolver, conservative title matcher, route-generation guards, and hero-wordmark overlay implemented.
- [x] JVM tests and Morphe overlay compilation pass.
- [x] Three Morphe `.mpp` bundles have been generated and uploaded as GitHub Actions artifacts.
- [ ] Apply the bundle to the 9.47.53 APK (version code 94753240). The CI runner currently receives HTTP 403 from the APKPure download endpoint, so owner-side testing in Morphe Manager is the next validation step.
- [ ] Validate the provisional protobuf catalogue-title extractor against a captured live artist response.
- [ ] Validate Apple artist matching and wordmark metadata with real artist examples.
- [ ] Test overlay placement, navigation cleanup, and stock-header fallback on-device.

Latest successful Morphe build: [GitHub Actions run 48597406302](https://github.com/viiktr/ytmusic-apple-artist-branding/actions/runs/48597406302). Its compiled bundle artifact is [apple-artist-logo-morphe-patch](https://github.com/viiktr/ytmusic-apple-artist-branding/actions/runs/48597406302/artifacts/16429508891) (about 30.9 MB; expires 2026-12-24).

**Experimental device-test release:** because CI cannot fetch the exact APK (HTTP 403), a prerelease bundle may be exposed to the project owner's already-installed YouTube Music 9.47.53 through Morphe Manager for a controlled test. This is not a verified working patch. Keep the original app/APK recoverable; if patching or launch fails, restore the original unmodified app. Do not treat this prerelease as generally compatible or stable.

## Morphe integration

The project overlays its Kotlin patch definitions and Java runtime extension into a clean checkout of [Morphe patches](https://github.com/MorpheApp/morphe-patches), then compiles the extension and patch bundle in GitHub Actions. A separate Morphe Desktop CLI build is included in the workflow for eventual exact-APK application.

## Repository layout

- `docs/RESEARCH.md` — APK and BitChord research.
- `docs/IMPLEMENTATION_STATUS.md` — verified work and remaining validation tasks.
- `docs/ARTIST_ROUTE_TRACE.md` — exact presenter, factory, and route trace.
- `android/src/main/java/dev/viiktr/ytmusicbranding/` — platform-independent resolver and route-state logic.
- `morphe-overlay/` — Morphe patch and runtime extension source.
- `android/src/test/java/` — JVM tests for resolver parsing and route invalidation.

## Important notes

- The target YouTube Music APK is not included or redistributed here.
- This project is unofficial and is not affiliated with Google, YouTube, Apple, or Morphe.
- Do not assume compatibility with other YouTube Music versions until their fingerprints are inspected.
- Root, bootloader unlock, and a custom ROM are not part of the intended installation path.
