# Implementation status

Last updated: 2026-12-09

## Completed in the repository

- Added `AppleArtistLogoResolver.java`, a UI-independent resolver for Apple's public artist catalogue and artist-page `artistLogo` metadata.
- Added Gradle Java build configuration and a JUnit 5 test harness.
- Added GitHub Actions CI to compile and run the JVM tests.
- Added parser tests for missing hydration data, malformed hydration JSON, and transparent-logo URL/aspect-ratio extraction.
- Hardened artist selection: if more than one same-name Apple artist independently matches the supplied YouTube Music catalogue titles, the resolver rejects the lookup instead of silently choosing the first search result.
- Fixed Apple artist-page URL query stripping.
- Recovered and inspected the exact target YouTube Music 9.47.53.4 ARM64 APK. SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`.
- Identified the actual presenter class definitions and inspected their method bodies in `classes3.dex`.

## Target presenter findings

- `Ljcn` is the actual `MusicImmersiveHeaderPresenter` class, not just a DEX string reference.
- Its model-binding method is `Ljcn.il(Ladrb;Ljava/lang/Object;)V`; it casts the model to `Lanxw`, binds the header title and other text/actions, and updates the immersive header UI.
- Its constructor resolves the header image views, text views, button, and layout containers.
- The factory method `Ljbq.a(ViewGroup)` constructs `Ljcn`, confirming it is an active presenter path.
- `Ljew` is a separate `MusicVisualHeaderPresenter`; `Ljcc` is a separate `MusicElementHeaderPresenter`. `Ljcn` is the strongest candidate for the artist-page hero.
- The APK also contains `FEmusic_immersive` and `FEmusic_immersive_preview` route markers.

## Current status

| Item | Status |
|---|---|
| Recover exact target APK | Done |
| Identify actual immersive header presenter | Done |
| Identify its model-binding method | Done |
| Distinguish it from visual and generic element presenters | Done |
| Prove the route-to-presenter mapping for artist pages | In progress |
| Obtain artist browse ID and catalogue evidence at the hook | Not yet verified |
| Implement artist-only Morphe hook and overlay | Not started |
| Build and test a Morphe patch against 9.47.53.4 | Not started |

The presenter's method and UI role are now verified. However, the artist-only guard is not yet proven: `Lanxw` does not expose an obvious browse ID in the fields used by the presenter, and the inspected `Ladrb` access only checks `isSideloadedContext`. Do not inject a logo into all immersive headers until the browse-route identity and catalogue evidence are available.

## Remaining engineering steps

1. Trace the `FEmusic_immersive` artist browse response and surrounding context into `Ljcn.il`.
2. Find a reliable artist-only discriminator and source for the artist browse ID and YouTube Music catalogue titles.
3. Hook `Ljcn.il` after its original binding, guarded to artist pages only.
4. Add safe overlay lifecycle handling for page changes and presenter reuse; preserve original controls and image aspect ratio.
5. Add a dedicated automated test for ambiguous same-name catalogue matches.
6. Validate resolver behaviour against real Apple responses for artists with logos, without logos, and ambiguous names.
7. Integrate the source as a Morphe patch/extension and build/test it against the target APK.

## Safety behaviour

- Never display a logo for an uncertain artist match.
- Leave the original YouTube Music header untouched if lookup fails or no suitable logo exists.
- Run network work off the UI thread.
- Preserve the image aspect ratio (for example, `FIT_CENTER`) and avoid covering controls.
- Do not require root, bootloader unlocking, or a custom ROM.
- No patched APK or installable artifact exists yet; current CI tests only the standalone JVM resolver.
