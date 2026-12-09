# Implementation status

Last updated: 2026-12-09

## Completed in the repository

- Added `AppleArtistLogoResolver.java`, a UI-independent resolver for Apple's public artist catalogue and artist-page `artistLogo` metadata.
- Added Gradle Java build configuration and a JUnit 5 test harness.
- Added GitHub Actions CI to compile and run the JVM tests.
- Added parser tests for missing hydration data, malformed hydration JSON, and transparent-logo URL/aspect-ratio extraction.
- Hardened artist selection: if more than one same-name Apple artist independently matches the supplied YouTube Music catalogue titles, the resolver rejects the lookup instead of silently choosing the first search result.
- Fixed Apple artist-page URL query stripping.
- Recovered the exact target YouTube Music 9.47.53.4 ARM64 APK from the user's Library into the active workspace. SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`.
- Confirmed the APK contains six DEX files and the `music_page_header` EML-JS resource bundle. DEX string-table inspection finds references to `MusicImmersiveHeaderPresenter`, `MusicVisualHeaderPresenter`, and `MusicElementHeaderPresenter`, as well as the `FEmusic_immersive` endpoint marker.

## Target APK investigation

Target: YouTube Music **9.47.53.4 ARM64**, version code `94753240`.

The APK is available in the active workspace and has been inspected at the archive/resource and DEX string-table level. The presenter-name strings and EML resource are useful leads, but they do **not** establish that the corresponding class definitions or method bodies have been decoded. The EML-JS resource is a serialized component bundle, not plain JavaScript.

## Not completed / not verified

- The resolver has not yet been validated against live Apple artist responses.
- Same-name ambiguity handling still needs a dedicated automated test.
- The exact 9.47.53.4 artist-header class definitions, method bodies, layouts, and resource IDs have not yet been decoded and verified.
- No artist-page UI hook or overlay has been implemented.
- No signature fallback has been implemented.
- No patched APK or installable artifact exists.
- The current project has JVM resolver tests only; it does not yet build or patch the YouTube Music APK.

## Next engineering steps

1. Decode the target APK's DEX class definitions and relevant method bodies, and inspect the artist-page EML component contract.
2. Identify a narrowly scoped artist-header integration point that survives artist navigation/recycling and leaves the original header untouched on failure.
3. Add a dedicated automated test for ambiguous same-name catalogue matches.
4. Validate resolver behaviour against real Apple responses for artists with logos, without logos, and ambiguous names.
5. Implement the overlay with aspect-preserving image rendering that does not cover controls.
6. Build and verify an installable artifact through CI; document signing and installation constraints accurately.

## Safety behaviour

- Never display a logo for an uncertain artist match.
- Leave the original YouTube Music artist header untouched if lookup fails or no suitable logo exists.
- Run network work off the UI thread.
- Preserve the image aspect ratio (for example, `FIT_CENTER`) and avoid covering controls.
- Do not require root, bootloader unlocking, or a custom ROM.
