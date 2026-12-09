# YouTube Music — Apple-style Artist Branding

An independent Android mod research project exploring Apple Music-inspired artist branding in YouTube Music artist-page headers.

**This project is separate from ReVera.**

## Target

- App: YouTube Music for Android
- Package: `com.google.android.apps.youtube.music`
- Initial research target: **9.47.52 (version code 94752240), ARM64**
- Baseline: clean, unmodified APK supplied by the project owner

## Intended result

Explore a header treatment that can display an artist logo/wordmark in place of (or layered with) the standard artist avatar, with sensible sizing and a fallback to the original artwork when no logo is available.

## Status

<details>
<summary>Current status: research / not yet a working patch</summary>

- [x] Dedicated repository created.
- [x] Clean 9.47.52 APK inspected at the archive/resource level.
- [x] Header resource bundle and presenter class names identified.
- [x] Identify the shared avatar component referenced by the serialized header resource.
- [x] Identify the immersive/visual header presenter paths in the target DEX.
- [x] Inspect BitChord's Apple artist-logo and handwritten-signature implementation.
- [x] Add an initial Apple artist-logo resolver with catalogue-title matching and browse-ID caching.
- [ ] Compile and test the resolver against live Apple artist pages.
- [ ] Disassemble the exact 9.47.52 presenter methods and verify the image-layer hook.
- [ ] Implement the version-specific artist-header patch and signature fallback.
- [ ] Build and test a patched APK.
</details>

No patched APK is available yet. Do not install anything from this repository as a mod until a tested release is explicitly published.

## Repository layout

- `docs/RESEARCH.md` — verified APK observations and investigation notes.
- `docs/IMPLEMENTATION_STATUS.md` — what is implemented, what remains unverified, and the next engineering steps.
- `android/src/main/java/dev/viiktr/ytmusicbranding/AppleArtistLogoResolver.java` — initial Apple logo lookup implementation (not yet integrated into YT Music).
- `docs/BITCHORD_PORT.md` — BitChord's Apple title-logo/signature lookup and the concrete YouTube Music port plan.
- `docs/DESIGN.md` — intended behavior and implementation constraints.
- `patch/` — version-specific patch implementation (to be added after the hook point is verified).
- `.github/workflows/` — reproducible CI/build workflow (to be added with the implementation).

## Important notes

- The YouTube Music APK is not included or redistributed here. Supply your own legally obtained APK when a build workflow is ready.
- This project is unofficial and is not affiliated with Google, YouTube, or Apple.
- The initial target is version-specific. Other YouTube Music versions must not be assumed compatible.
