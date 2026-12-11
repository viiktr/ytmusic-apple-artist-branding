# BitChord artist branding: implementation reference

## What must be reproduced

BitChord implements two related but distinct artist-name graphics:

- **Apple Music artist title logo**: a transparent PNG returned by Apple's artist-page metadata as `artistLogo`. This is the closest match to Apple's title treatment and is the preferred image.
- **Artist signature**: a handwritten signature supplied by a configurable signature API. This is a secondary source when an Apple title logo is unavailable.

The target YouTube Music page should keep its own hero/banner photo and draw the selected graphic above it, centered and scaled with `FIT_CENTER` behavior. It must not replace the YouTube Music navigation logo or blindly replace the artist avatar.

## BitChord's source files inspected

Reference repository: [kushagrasinghx/BitChord](https://github.com/kushagrasinghx/BitChord).

- `app/src/main/java/com/music/bitchord/data/canvas/AppleArtistArt.kt`
- `app/src/main/java/com/music/bitchord/data/canvas/ArtistSignatures.kt`
- `app/src/main/java/com/music/bitchord/ui/screens/DetailScreen.kt`

The artist header composable is `ArtistHeader(..., appleArt, signature)`. It selects:

```kotlin
val logoUrl = appleArt?.logoUrl
val signatureUrl = signature?.imageUrl.takeIf { logoUrl == null }
val imageUrl = logoUrl ?: signatureUrl
```

It uses the original artist name as a placeholder/fallback until the logo is actually loaded. It renders the image with `ContentScale.Fit`, centers it at the bottom of the hero region, and constrains both width and height based on the image's aspect ratio. SVG signatures are tinted white for dark hero photos; scanned raster signatures use a paper-to-transparent ink transformation instead of a blanket tint.

## Apple title-logo lookup

The project now has a Java `AppleCatalogueMatcher` helper porting the conservative cross-service matching rules used by BitChord: artist punctuation/accent folding (including `# BitChord artist branding: implementation reference

## What must be reproduced

BitChord implements two related but distinct artist-name graphics:

- **Apple Music artist title logo**: a transparent PNG returned by Apple's artist-page metadata as `artistLogo`. This is the closest match to Apple's title treatment and is the preferred image.
- **Artist signature**: a handwritten signature supplied by a configurable signature API. This is a secondary source when an Apple title logo is unavailable.

The target YouTube Music page should keep its own hero/banner photo and draw the selected graphic above it, centered and scaled with `FIT_CENTER` behavior. It must not replace the YouTube Music navigation logo or blindly replace the artist avatar.

## BitChord's source files inspected

Reference repository: [kushagrasinghx/BitChord](https://github.com/kushagrasinghx/BitChord).

- `app/src/main/java/com/music/bitchord/data/canvas/AppleArtistArt.kt`
- `app/src/main/java/com/music/bitchord/data/canvas/ArtistSignatures.kt`
- `app/src/main/java/com/music/bitchord/ui/screens/DetailScreen.kt`

The artist header composable is `ArtistHeader(..., appleArt, signature)`. It selects:

```kotlin
val logoUrl = appleArt?.logoUrl
val signatureUrl = signature?.imageUrl.takeIf { logoUrl == null }
val imageUrl = logoUrl ?: signatureUrl
```

It uses the original artist name as a placeholder/fallback until the logo is actually loaded. It renders the image with `ContentScale.Fit`, centers it at the bottom of the hero region, and constrains both width and height based on the image's aspect ratio. SVG signatures are tinted white for dark hero photos; scanned raster signatures use a paper-to-transparent ink transformation instead of a blanket tint.

 → `s`), Apple edition suffix cleanup, and rejection of very short titles. JVM tests cover these normalization cases. This matcher is wired into `AppleArtistLogoResolver`; it does not replace the still-pending task of extracting trustworthy titles from YouTube Music's `Lanxw`/artist-page data.


BitChord's Apple lookup is based on two public requests:

1. Search the iTunes Search API for up to five `musicArtist` matches by artist name.
2. Reject same-name candidates unless the Apple catalogue shares at least one title with the YouTube artist page's own catalogue. This avoids common wrong-artist matches.
3. Fetch the selected `artistLinkUrl` page.
4. Parse the embedded `serialized-server-data` JSON, find the header object containing `artistLogo`, then read `artistLogo.dictionary.url`, `width`, and `height`.
5. Expand Apple's image URL template with requested dimensions and PNG format. Calculate aspect as width / height.
6. Cache positive and negative results by YouTube browse ID. A transient network failure is not cached as a permanent miss.

Important: Apple's embedded server JSON is not a documented public API. The parser must be defensive; malformed or changed data must simply fall back to the original YouTube Music header.

## Handwritten signature lookup

BitChord's optional signature source calls:

```
GET {configured-base}/v1/signatures?artist={URL-encoded artist name}
```

It accepts a `signatures[]` response, supports `asset.url`, string `asset`, `url`, and `original_url`, and rejects ambiguous `matches[]` responses instead of guessing. Candidate selection prefers known/reviewable licensing, then SVG, verification state, panoramic aspect ratio, and finally resolution. The API base URL is user-configurable; it is not safe to assume a specific third-party host will always be available.

## Port architecture for YouTube Music 9.47.52

The exact APK research currently confirms:

- `MusicImmersiveHeaderPresenter`, `MusicVisualHeaderPresenter`, and `MusicElementHeaderPresenter` class-name strings in `classes3.dex`.
- The `FEmusic_immersive` browse endpoint.
- `music_page_header.eml-js_d07c6d42fca25f93` references the shared `avatar.eml_beef4d6098b8373c` resource.
- The EML assets are serialized binary resources, not plain text/JavaScript.

The likely artist-page route is the immersive-header presenter. The 9.42.52 comparative decompilation uses `immersive_header` with `wide_thumbnail` and `circle_thumbnail` image views, but it is not safe to assume identical bytecode or view IDs in 9.47.52.

### Required patch steps

1. Disassemble the exact 9.47.52 `classes3.dex` and identify the presenter method that binds the immersive artist header.
2. Confirm how the browse ID, artist name, and catalogue titles are accessible at that point.
3. Add a background lookup keyed by browse ID. Never block the UI thread.
4. Add a transparent image layer over the existing hero/banner region; keep the existing image view untouched.
5. Prefer Apple `artistLogo`; if absent, optionally use a signature API result. If both are absent or fail, show the normal YouTube Music header unchanged.
6. Use aspect-aware fit sizing, request cancellation on artist navigation, and a bounded cache.
7. Test artists with a logo, without a logo, ambiguous names, slow/no network, rotation, dark/light imagery, and repeated navigation.

## Why there is no APK patch yet

The exact 9.47.52 DEX has not yet been disassembled to method-level instructions. The current environment has no JADX, apktool, baksmali, aapt, or Androguard, and cannot download missing packages. A guessed bytecode hook could crash YouTube Music or break artist pages. The project will not publish an APK until the exact presenter method and image container have been verified and a build has been tested.

## Licensing note

BitChord is GPL-3.0. This repository uses it as a behavioral/technical reference. Any direct copying or porting of BitChord source code must comply with its GPL-3.0 license. An independent implementation of the described behavior should still respect the terms of the data and image providers.
