# Implementation status

Last updated: 2026-12-09

## Completed in the repository

- Added `AppleArtistLogoResolver.java`, a UI-independent resolver for Apple's public artist catalogue and artist-page `artistLogo` metadata.
- Added Gradle Java build configuration and a JUnit 5 test harness.
- Added GitHub Actions CI to compile and run the JVM tests.
- Added parser tests for missing hydration data, malformed hydration JSON, and transparent-logo URL/aspect-ratio extraction.
- Hardened artist selection: if more than one same-name Apple artist independently matches the supplied YouTube Music catalogue titles, the resolver rejects the lookup instead of silently selecting the first search result.
- Fixed Apple artist-page URL query stripping.
- Recovered and inspected the exact target YouTube Music 9.47.53.4 ARM64 APK. SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`.
- Identified the actual `MusicImmersiveHeaderPresenter` class and its model-binding method in the target DEX.
- Verified that this presenter binds an artist-style header containing subscriber count, Subscribe, description, and Play/Radio actions.
- Identified the upstream current-page route source: `Lgbb.b()` returns the route string stored in `Lgbb.m`, which is populated by `Lgbb.e(...)` from page metadata.

## Target hook findings

- UI presenter: `Ljcn` = `MusicImmersiveHeaderPresenter`.
- Binding method: `Ljcn.il(Ladrb;Ljava/lang/Object;)V`.
- Model: `Lanxw`; it contains header display data but no direct browse-ID string.
- Context argument: `Ladrb`; the presenter reads `isSideloadedContext`, not artist identity.
- Active route source: `Lgbb.b()` / field `Lgbb.m`.
- Intended artist guard: browse ID begins with `UC`.
- Important: `FEmusic_immersive` is the Samples tab, not an artist route. It is excluded from the patch guard.

Detailed findings: [ARTIST_ROUTE_TRACE.md](ARTIST_ROUTE_TRACE.md).

## Current status

| Item | Status |
|---|---|
| Recover exact target APK | Done |
| Identify actual immersive artist-header presenter | Done |
| Identify its model-binding method | Done |
| Verify artist-specific header UI semantics | Done |
| Identify upstream current browse-ID source | Done |
| Verify safe route-state bridge to presenter | In progress |
| Verify factory/registration chain in exact target APK | In progress |
| Implement artist-only Morphe hook and overlay | Not started |
| Build and test a Morphe patch against 9.47.53.4 | Not started |

The UI hook is now a strong, artist-specific candidate. The remaining risk is lifecycle-safe delivery of the active `UC...` browse ID to that hook. Do not rely on a global route value without invalidation, and do not display a logo for any route other than a positively identified artist channel.

## Remaining engineering steps

1. Trace the exact target-version presenter factory/registration chain and the page fragment that binds `Lanxw`.
2. Implement a route-state bridge from `Lgbb.e(...)` to `Ljcn.il(...)`, with invalidation on route changes/unbinds.
3. Guard strictly to `UC...` artist browse IDs.
4. Obtain artist catalogue evidence (track titles) for the resolver without guessing from artist name alone.
5. Hook after the original presenter binding and add safe overlay lifecycle handling; preserve the original header on all failures.
6. Add automated tests for ambiguous same-name catalogue matches and route guard behaviour.
7. Integrate the source as a Morphe patch/extension and build/test it against the target APK.

## Safety behaviour

- Never display a logo for an uncertain artist match.
- Leave the original YouTube Music artist header untouched if lookup fails or no suitable logo exists.
- Run network work off the UI thread.
- Preserve the logo aspect ratio (for example, `FIT_CENTER`) and avoid covering controls.
- Do not require root, bootloader unlocking, or a custom ROM.
- No patched APK or installable artifact exists yet; current CI tests only the standalone JVM resolver.
