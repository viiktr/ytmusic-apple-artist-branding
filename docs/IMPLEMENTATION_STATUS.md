# Implementation status

Last updated: 2026-12-09

## Completed in this repository

- Added `android/src/main/java/dev/viiktr/ytmusicbranding/AppleArtistLogoResolver.java`.
- The resolver searches Apple's public iTunes artist catalogue, checks that a candidate shares a track or album title with the YouTube artist catalogue, then reads the artist page's embedded hydration data for a transparent `artistLogo`.
- Results are cached by YouTube artist browse ID. Transient network/parse failures are not cached.
- The class is intentionally UI-independent. It returns a logo URL and aspect ratio; it does not yet inject a view into YouTube Music.
- No third-party signature endpoint is hard-coded. Signature lookup remains a separate, optional fallback to implement after the Apple path is proven.

## Compatibility research

Morphe's development patch source currently lists YouTube Music 9.47.52 as an experimental target. Its existing header patch only replaces the app's global navigation/header drawable; it does not provide an artist-page logo insertion point. It may still provide a useful APK patching/build framework, but it does not solve the artist-header hook.

## Not completed / not verified

- No build configuration or Android test harness has been added yet.
- The resolver has not been compiled or run against live Apple responses.
- Exact 9.47.52 artist-header presenter bytecode has not been extracted and inspected.
- No YouTube Music hook, signature fallback, patched APK, or installable artifact exists yet.

## Next engineering steps

1. Add a minimal Android/JVM test harness and compile the resolver.
2. Test Apple page parsing against several artists, including an artist with a logo, one without, and ambiguous same-name artists.
3. Inspect the exact 9.47.52 DEX presenter methods and resource IDs.
4. Implement a narrowly scoped extension hook that adds a transparent image above the original hero without replacing the hero.
5. Add configurable signature lookup only after Apple logo rendering works.
6. Build and verify an APK; retain the original app and data until installation and sign-in are confirmed.

## Safety behavior

If artist matching is uncertain, Apple has no logo, or lookup fails, the host must leave YouTube Music's original artist header untouched. Network work must run off the UI thread. A logo must be constrained with `FIT_CENTER` and its aspect ratio; it must never stretch or cover controls.
