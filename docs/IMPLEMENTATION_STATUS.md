# Implementation status

Last updated: 2026-12-09

## Completed groundwork

- Added `AppleArtistLogoResolver.java`, a UI-independent resolver for Apple's public artist catalogue and artist-page `artistLogo` metadata.
- Added `AppleCatalogueMatcher.java`, porting BitChord's conservative artist/title normalization: punctuation and accent folding, `$`/`s` equivalence, edition suffix cleanup, and a short-title evidence threshold. JVM tests pass.
- Added `YtmArtistCatalogueExtractor.java`, a JSON renderer extractor that accepts only responsive list rows carrying a concrete `videoId`. Its fixture tests pass. It is not yet the parser for YouTube Music's internal protobuf response.
- Added tests for Apple hydration parsing, artist matching, route state, and JSON catalogue extraction.
- Recovered and inspected the exact YouTube Music 9.47.53.4 ARM64 APK. SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`.
- Identified the artist immersive-header presenter and exact model-to-presenter factory mapping.
- Traced the artist route and the separate browse-response handoff in the target DEX.
- Added Morphe route, browse-response, and post-bind presenter hooks in the project overlay.
- Added an extension bridge that stores the active artist browse response and presenter using weak references and route-generation checks.
- Added GitHub Actions workflows for JVM tests and compiling the Morphe overlay against Morphe's current source tree.
- Built the combined Morphe patch bundle successfully on 2026-12-09; latest successful run `48394893172` uploaded the three `.mpp` files as artifact `16329479371` (36.9 MB, expires 2026-12-23). The exact-target download step in that run failed with HTTP 403, so the patch-application step was correctly skipped.

## Exact target findings

- Artist UI presenter: `Ljcn` = `MusicImmersiveHeaderPresenter`.
- Presenter binding method: `Ljcn.il(Ladrb;Ljava/lang/Object;)V`.
- Header model registration: `Lanxw` → `Ljbq` switch key `5` → `Ljcn`.
- Header model `Lanxw` contains display data but no direct browse-ID string or complete artist catalogue.
- Route event handler: `Lgbb.e(Lakdw;Ljava/util/Map;Lgjv;)V`.
- Route value: `Lajto.c`, assigned to `Lgbb.m`; `Lgbb.b()` returns the stored value.
- Artist route guard: browse ID begins with `UC` and is longer than the two-character prefix.
- `FEmusic_immersive` is the Samples tab, not an artist route.
- Browse response handoff: `Lgjc.apply(Ljava/lang/Object;)Ljava/lang/Object;` writes the parsed response wrapper to `Lhbr.h` (`BrowseModel.response`).
- The wrapper is `Lwed`; its field `a` is the underlying `Lalts` response protobuf. The new Morphe hook is placed immediately after the `Lhbr.h` write and captures `Lwed.a` only while a `UC...` route is active.
- Preferred hero overlay host: inherited `Lizx.f` (`header_info_container`); displayed artist title: inherited `Lizx.g`.

Detailed route and presenter findings: [ARTIST_ROUTE_TRACE.md](ARTIST_ROUTE_TRACE.md).

## Current status

| Item | Status |
|---|---|
| Inspect exact target APK during earlier analysis | Done; SHA-256 recorded, but binary is not currently available to the CI runner |
| Identify artist presenter and binding method | Done |
| Verify model-to-presenter factory mapping | Done |
| Trace route identifier from page event | Done |
| Implement route hook | Implemented in overlay |
| Identify and hook browse-response handoff | Implemented in overlay; previous combined revision compiled successfully; latest revision under CI |
| Capture `Lalts` response protobuf for active artist route | Implemented in extension; combined Morphe build passed |
| Implement post-bind presenter capture | Implemented in overlay; combined Morphe build passed |
| BitChord-style catalogue title matcher | Implemented; JVM CI passed |
| JSON renderer track-title extractor | Implemented; JVM CI passed; not connected to the app response |
| Parse `Lalts` artist response protobuf into track titles | First-pass bounded reflection extractor added; live response verification pending |
| Connect catalogue titles to Apple artist resolver | Connected in extension; compile passed; runtime validation pending |
| Render transparent Apple wordmark over hero | ImageView overlay implementation compiled; runtime/layout validation pending |
| Build Morphe patch bundle | Done; three `.mpp` files uploaded as artifact `16329479371` (latest successful run) |
| Download/verify exact 9.47.53.4 APK in CI | Blocked: APKPure endpoint returns HTTP 403; expected SHA-256 has not been verified in this run |\n| Apply bundle to exact 9.47.53.4 APK | Skipped because exact APK download/verification failed |
| On-device test | Not started |

## Current implementation behaviour

The Morphe patch has three injection points:

1. `Lgbb.e(...)`: clears the previous route at entry, then publishes the new browse ID immediately after YouTube Music stores it in `Lgbb.m`.
2. `Lgjc.apply(...)`: after the parsed browse response is stored in `Lhbr.h`, the extension unwraps `Lwed.a` and keeps a weak reference scoped to the current artist browse ID and route generation.
3. `Ljcn.il(...)`: calls the extension after the presenter has completed binding the `Lanxw` artist header model.

The extension captures the presenter only for a valid `UC...` route. It uses weak references and a route generation to reject stale data after navigation. Reflection failures are designed to leave YouTube Music unchanged.

The browse-response hook captures the actual `Lalts` protobuf object. A bounded reflection-only first-pass extractor now searches generated protobuf message subtrees for title text associated with a YouTube video ID. It runs on a worker thread and publishes results only if the route generation is still current. This heuristic has not yet been verified against a captured live artist response, so catalogue extraction remains provisional.

The extension now starts the Apple catalogue resolver only after both an artist header and non-empty extracted catalogue evidence are available. It downloads a returned wordmark off the UI thread and overlays it in the existing artist-title slot while preserving the original title as the fallback. The Morphe bundle compiles and is available as a CI artifact, but the exact target APK could not be downloaded by CI (HTTP 403), so patch application has not been verified. The implementation is not device-validated.

## Remaining engineering steps

1. Verify the three fingerprints resolve exactly once against the 9.47.53.4 APK when the bundle is applied.
2. Inspect a captured `Lalts` artist-response protobuf and validate or replace the provisional title extractor.
3. Validate Apple catalogue matching and `artistLogo` parsing with real artist examples.
4. Test overlay placement, sizing, navigation cleanup, and stock-header fallback on-device.

## Safety behaviour

- Never display a logo for an uncertain artist match.
- Leave the original YouTube Music header untouched if lookup fails or no suitable logo exists.
- Run network work off the UI thread.
- Preserve the logo aspect ratio and do not cover header controls.
- No root, bootloader unlock, or custom ROM should be required.
