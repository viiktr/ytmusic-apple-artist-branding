# Implementation status

Last updated: 2026-12-09

## Completed groundwork

- Added `AppleArtistLogoResolver.java`, a UI-independent resolver for Apple's public artist catalogue and artist-page `artistLogo` metadata.
- Added parser tests for missing hydration data, malformed hydration JSON, and transparent-logo URL/aspect-ratio extraction.
- Hardened artist selection: if more than one same-name Apple artist independently matches supplied YouTube Music catalogue titles, the resolver rejects the lookup.
- Recovered and inspected the exact target YouTube Music 9.47.53.4 ARM64 APK. SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`.
- Identified the actual `MusicImmersiveHeaderPresenter` class and binding method in the target DEX.
- Verified the exact target-version model-to-presenter factory mapping: `Lanxw` → `Ljbq` switch key `5` → `Ljcn`.
- Traced the page identifier in `Lgbb.e(...)`: it reads `Lajto.c`, writes the route string to `Lgbb.m`, and `Lgbb.b()` returns that field.
- Confirmed that `FEmusic_immersive` is the Samples tab and must not be used as an artist-page guard.
- Added the first Morphe overlay sources under `morphe-overlay/`: a Kotlin patch fingerprint/definition and a Java extension route bridge.
- Added JVM route-guard tests for non-empty `UC...` IDs and clearing the previous route before a new route update.

## Exact target findings

- UI presenter: `Ljcn` = `MusicImmersiveHeaderPresenter`.
- Binding method: `Ljcn.il(Ladrb;Ljava/lang/Object;)V`.
- Model registration: `Ljax.b(Class)` registers `Lanxw` with factory key `5`; `Ljbq.a(ViewGroup)` case `5` constructs `Ljcn`.
- Model: `Lanxw`; it contains header display data but no direct browse-ID string.
- Context argument: `Ladrb`; the presenter reads `isSideloadedContext`, not artist identity.
- Route event handler: `Lgbb.e(Lakdw;Ljava/util/Map;Lgjv;)V`.
- Route value: `Lajto.c`, assigned to `Lgbb.m`; `Lgbb.b()` returns the stored value.
- Artist guard: browse ID begins with `UC` and is longer than the two-character prefix.
- `FEmusic_immersive` is the Samples tab, not an artist route.

Detailed findings: [ARTIST_ROUTE_TRACE.md](ARTIST_ROUTE_TRACE.md).

## Current status

| Item | Status |
|---|---|
| Recover exact target APK | Done |
| Identify artist immersive-header presenter and binding method | Done |
| Verify model-to-presenter factory mapping | Done |
| Trace route identifier from page event | Done |
| Add Morphe route-state patch/extension source | Implemented, not yet Morphe-build-verified |
| Test route guard in JVM module | Added; CI pending |
| Extract YTM catalogue titles for identity matching | Not started |
| Hook `Ljcn.il(...)` and attach the wordmark to the hero | Not started |
| Build full Morphe patch against 9.47.53.4 | Not started |
| On-device test | Not started |

## What the first Morphe bridge does

The new patch targets the exact `Lgbb.e(Lakdw;Ljava/util/Map;Lgjv;)V` method and the `IPUT_OBJECT Lgbb.m:Ljava/lang/String;` instruction found in the recovered 9.47.53.4 DEX.

- At route-handler entry it clears the previously published browse ID.
- Immediately after YTM writes the newly parsed route string into `Lgbb.m`, it publishes that same string to the extension.
- The extension considers a route eligible only when its ID starts with `UC` and contains characters after the prefix.
- Clearing at entry prevents a partial/early-returning route update from leaving the previous artist eligible.

This is the first route-state bridge only. It does **not** yet display a logo and is not yet a complete usable Morphe patch. The overlay has not yet been compiled inside Morphe's Gradle build, and the exact fingerprint/injection has not yet been run against the APK.

## Remaining engineering steps

1. Compile the overlay in a real Morphe patches/extension checkout and verify the fingerprint resolves exactly once against 9.47.53.4.
2. Extract artist catalogue titles from `Lanxw` or its associated page data; do not infer identity from the artist name alone.
3. Add a hook after `Ljcn.il(...)` binding and verify the hero host/container without covering controls.
4. Tie asynchronous lookups to route generation and the bound presenter/view so stale results cannot cross navigation or view reuse.
5. Implement transparent logo loading with `FIT_CENTER`, original-header fallback, and bounded caching.
6. Build through Morphe's patch/extension Gradle project against the exact APK and verify on-device.

## Safety behaviour

- Never display a logo for an uncertain artist match.
- Leave the original YouTube Music header untouched if lookup fails or no suitable logo exists.
- Run network work off the UI thread.
- Preserve the logo aspect ratio with `FIT_CENTER`; do not cover controls.
- No root, bootloader unlock, or custom ROM should be required.
- No complete Morphe patch or installable artifact exists yet.
