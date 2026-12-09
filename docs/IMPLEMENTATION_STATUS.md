# Implementation status

Last updated: 2026-12-09

## Completed groundwork

- Added `AppleArtistLogoResolver.java`, a UI-independent resolver for Apple's public artist catalogue and artist-page `artistLogo` metadata.
- Added parser tests for missing hydration data, malformed hydration JSON, and transparent-logo URL/aspect-ratio extraction.
- Hardened artist selection: if more than one same-name Apple artist independently matches supplied YouTube Music catalogue titles, the resolver rejects the lookup.
- Recovered and inspected the exact target YouTube Music 9.47.53.4 ARM64 APK. SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`.
- Identified the actual `MusicImmersiveHeaderPresenter` class and binding method in the target DEX.
- Verified the artist-style UI semantics: subscriber count, Subscribe button, description, and Play/Radio actions.
- Verified the exact target-version model-to-presenter factory mapping: `Lanxw` → `Ljbq` switch key `5` → `Ljcn`.
- Traced the page identifier in `Lgbb.e(...)`: it reads `Lajto.c`, writes the route string to `Lgbb.m`, and `Lgbb.b()` returns that field.
- Added `ArtistRouteState.java`, which accepts only non-empty `UC...` channel IDs, clears on every non-artist page event, and uses generations to invalidate stale asynchronous lookups.
- Added unit tests for route filtering, navigation invalidation, repeated route events, and explicit clearing.
- Verified Morphe's integration convention: Kotlin patch definitions live under `patches/`; Java runtime hooks live under `extensions/music/`.

## Exact target findings

- UI presenter: `Ljcn` = `MusicImmersiveHeaderPresenter`.
- Binding method: `Ljcn.il(Ladrb;Ljava/lang/Object;)V`.
- Model registration: `Ljax.b(Class)` registers `Lanxw` with factory key `5`; `Ljbq.a(ViewGroup)` case `5` constructs `Ljcn`.
- Model: `Lanxw`; it contains header display data but no direct browse-ID string.
- Context argument: `Ladrb`; the presenter reads `isSideloadedContext`, not artist identity.
- Route event handler: `Lgbb.e(Lakdw;Ljava/util/Map;Lgjv;)V`.
- Route value: `Lajto.c`, assigned to `Lgbb.m`; `Lgbb.b()` returns the stored value.
- Artist guard: browse ID begins with `UC`.
- `FEmusic_immersive` is the Samples tab, not an artist route.

Detailed findings: [ARTIST_ROUTE_TRACE.md](ARTIST_ROUTE_TRACE.md).

## Current status

| Item | Status |
|---|---|
| Recover exact target APK | Done |
| Identify artist immersive-header presenter and binding method | Done |
| Verify model-to-presenter factory mapping | Done |
| Trace route identifier from page event | Done |
| Implement and test generation-scoped route-state logic | Done |
| Identify preferred hero overlay container | Done |
| Extract YTM catalogue titles for identity matching | Not started |
| Implement Morphe Kotlin patch and Java extension hook | Not started |
| Build against 9.47.53.4 and test on-device | Not started |

The route-state helper is groundwork, not yet connected to the app. The remaining view-host and catalogue extraction work must be completed before any logo is displayed.

## Remaining engineering steps

1. Add and test the overlay on the inherited `header_info_container` (`Lizx.f`) FrameLayout; it is the preferred hero host, with source image views left intact.
2. Extract artist catalogue titles from the `Lanxw` model or its associated page data; do not infer identity from the artist name alone.
3. Add a Morphe patch hook after the route string is assigned in `Lgbb.e(...)`, updating route state for every page event.
4. Add a hook after `Ljcn.il(...)` completes binding; attach the wordmark only to the verified hero container.
5. Tie each asynchronous lookup to both the route generation and the bound presenter/view so stale results cannot cross navigation or view reuse.
6. Build through Morphe's patch/extension Gradle project against the exact 9.47.53.4 APK and verify on-device.

## Safety behaviour

- Never display a logo for an uncertain artist match.
- Leave the original YouTube Music header untouched if lookup fails or no suitable logo exists.
- Run network work off the UI thread.
- Preserve the logo aspect ratio with `FIT_CENTER`; do not cover controls.
- No root, bootloader unlock, or custom ROM should be required.
- No integrated Morphe patch or installable artifact exists yet.
