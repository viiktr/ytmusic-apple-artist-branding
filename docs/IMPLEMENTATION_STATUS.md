# Implementation status

Last updated: 2026-12-09

## Completed in the repository

- Added `AppleArtistLogoResolver.java`, a UI-independent resolver for Apple's public artist catalogue and artist-page `artistLogo` metadata.
- Added Gradle Java build configuration and a JUnit 5 test harness.
- Added GitHub Actions CI to compile and run the JVM tests.
- Added parser tests for missing hydration data, malformed hydration JSON, and transparent-logo URL/aspect-ratio extraction.
- Hardened artist selection: if more than one same-name Apple artist independently matches the supplied YouTube Music catalogue titles, the resolver now rejects the lookup instead of silently choosing the first search result.
- Fixed Apple artist-page URL query stripping after the ambiguity-handling change.

The latest known CI success before the ambiguity-handling commits was run `48349163183` at commit `4a1def9c1088ffe763e16cc8a8852d52dfb0ab61`. The new commits must pass CI before the updated resolver is considered verified.

## Target APK

The intended target is YouTube Music **9.47.53.4 ARM64**, version code `94753240`.

The APK is not currently present in the active build workspace, so its DEX files and resources cannot be inspected in this session. Earlier class-name observations were not sufficient to establish the actual class definitions or method bodies. Do not claim compatibility based on those strings alone.

## Not completed / not verified

- The resolver has not yet been validated against live Apple artist responses.
- Same-name ambiguity handling has not yet been covered by a dedicated automated test.
- The exact 9.47.53.4 artist-header class definitions, methods, layouts, and resource IDs have not been verified from its DEX/resources in the current workspace.
- No artist-page UI hook or overlay has been implemented.
- No signature fallback has been implemented.
- No patched APK or installable artifact exists.

## Next engineering steps

1. Confirm CI passes on the latest commits and add a unit test for ambiguous same-name catalogue matches.
2. Make the exact 9.47.53.4 APK bytes available in the build workspace.
3. Inspect the target APK's DEX definitions and method bodies, plus the artist-page header resources and view hierarchy.
4. Identify a narrowly scoped artist-header integration point that survives artist navigation/recycling and leaves the original header untouched on failure.
5. Implement and test the overlay using aspect-preserving image rendering that does not cover controls.
6. Validate resolver behaviour against real Apple responses for artists with logos, without logos, and ambiguous names.
7. Build and verify an installable artifact through CI; document signing and installation constraints accurately.

## Safety behaviour

- Never display a logo for an uncertain artist match.
- Leave the original YouTube Music artist header untouched if lookup fails or no suitable logo exists.
- Run network work off the UI thread.
- Preserve the image aspect ratio (for example, `FIT_CENTER`) and avoid covering controls.
- Do not require root, bootloader unlocking, or a custom ROM.
