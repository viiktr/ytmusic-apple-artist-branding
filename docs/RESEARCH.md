# APK research notes

## Exact baseline inspected

- Application: YouTube Music
- Package: `com.google.android.apps.youtube.music`
- Version: **9.47.52**
- Version code: **94752240**
- ABI variant: ARM64
- APK: clean APKMirror download uploaded by the project owner.
- The APK itself is intentionally not committed to this repository.

## Confirmed archive findings

The 9.47.52 APK contains these resources in:

`assets/music_filegroup/_srs_resources_eml_bundle/`

- `music_page_header.eml-js_d07c6d42fca25f93` (292,659 bytes)
- `music_blurred_background_header.eml-js_374e53ab0585236f` (42,911 bytes)
- `avatar.eml_beef4d6098b8373c` (8,339 bytes)
- `play_button.eml_4e77bee79c3920fc`

The binary `music_page_header` payload contains the literal component reference:

```
avatar.eml|beef4d6098b8373c
```

This confirms that the page-header resource references the shared avatar component. The payload is a serialized binary resource, not ordinary JavaScript; editing it as text would corrupt it.

## Confirmed DEX observations

The exact 9.47.52 APK contains these class-name strings in `classes3.dex`:

- `com/google/android/apps/youtube/music/ui/presenter/MusicImmersiveHeaderPresenter`
- `com/google/android/apps/youtube/music/ui/presenter/MusicVisualHeaderPresenter`
- `com/google/android/apps/youtube/music/ui/presenter/MusicElementHeaderPresenter`

The browse endpoint string `FEmusic_immersive` is present in the APK.

These identify the relevant artist/immersive and visual header presenter paths. The exact 9.47.52 method bodies still need DEX disassembly before a bytecode patch can be specified safely.

## Corroborating decompilation from 9.42.52

A public JADX decompilation of YouTube Music **9.42.52** was inspected as a comparative reference, not treated as source for 9.47.52. Its `MusicImmersiveHeaderPresenter` implementation:

- inflates `R.layout.immersive_header`;
- resolves `wide_thumbnail` and `circle_thumbnail` ImageViews;
- obtains a thumbnail model from the immersive header response;
- selects a wide or circular image depending on response metadata and screen dimensions;
- loads the selected image through the app's image-loading pipeline.

Its `MusicVisualHeaderPresenter` similarly resolves a `background_image` and `foreground_image_container`, then loads image data from the visual-header response.

This is strong architectural evidence for where artist-page imagery is rendered, but the 9.42.52 code is not proof that the 9.47.52 bytecode has identical offsets, fields, or method bodies. Public decompilation reference: [mohamedbassem612/youtube-music-decompiled](https://github.com/mohamedbassem612/youtube-music-decompiled), explicitly based on 9.42.52.

## Implementation conclusion so far

There are two distinct problems:

1. **Rendering hook:** the artist page has a real header-image path and a shared avatar component. The likely implementation point is the immersive artist-header presenter or its image component, not the app's top-left navigation logo.
2. **Logo source:** the inspected header data exposes thumbnail artwork. No separate artist-wordmark/logo field has yet been confirmed in the 9.47.52 response or presenter. The project must decide how to map an artist identity to a transparent logo asset (for example, a local artist-ID-to-image mapping) and retain the original image when no logo exists.

A reliable first implementation should use a deterministic local mapping keyed by a stable artist/channel identifier, load a transparent PNG/WebP with fit-center behavior, and fall back to the original header/avatar image. It should not scrape arbitrary image search results at runtime or assume the channel banner itself is a logo.

## Tooling and remaining work

The current analysis runtime has Java and Python but no JADX, apktool, baksmali, aapt, or Androguard. Installing Androguard from PyPI was attempted but network access from the runtime is unavailable.

Next technical steps:

1. Obtain or implement a DEX disassembly route for the exact 9.47.52 `classes3.dex`.
2. Compare the exact presenter method structure with the 9.42.52 reference.
3. Identify the artist/channel ID in the header model and determine whether it is available at the image-rendering hook.
4. Decode the serialized EML resource sufficiently to confirm how the avatar component is composed.
5. Implement a small, testable logo resolver and presenter hook; test fallback, rotation, dark/light backgrounds, and transparent assets before producing an APK.

## Safety and compatibility

Do not patch by guessing a class offset, method name, or resource identifier. Do not install an unverified APK over the user's working YouTube Music installation. Any later app version requires a fresh compatibility check.
