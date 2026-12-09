# APK research notes

## Baseline inspected

- Application: YouTube Music
- Package: `com.google.android.apps.youtube.music`
- Version: **9.47.52**
- Version code: **94752240**
- ABI variant: ARM64
- APK: clean APKMirror download uploaded by the project owner in the ChatGPT conversation.
- The APK itself is intentionally not committed to this repository.

## Archive-level observations

The APK contains these resources in:

`assets/music_filegroup/_srs_resources_eml_bundle/`

- `music_page_header.eml-js_d07c6d42fca25f93`
- `music_blurred_background_header.eml-js_374e53ab0585236f`
- `play_button.eml_4e77bee79c3920fc`

The header bundle appears to reference an avatar component. The EML payload is binary/serialized rather than ordinary readable JavaScript, so its component structure still needs proper decoding.

## DEX observations

Header-related class names were found in `classes3.dex`:

- `com/google/android/apps/youtube/music/ui/presenter/MusicImmersiveHeaderPresenter`
- `com/google/android/apps/youtube/music/ui/presenter/MusicVisualHeaderPresenter`
- `MusicElementHeaderPresenter` (same presenter area)

The artist browse endpoint string `FEmusic_immersive` was also observed.

These are leads, not proof of the exact image-loading method or a safe patch point.

## Tooling limitation encountered

The analysis environment used for the initial archive inspection did not have JADX, apktool, baksmali, Androguard, or equivalent DEX/EML decoders available. The next step is to obtain a compatible decoding route and trace:

1. How the artist-page response supplies avatar and header artwork.
2. Which presenter/model field is passed to the avatar component.
3. Whether a logo URL can be supplied through an existing image model or whether a view/component-level hook is needed.
4. How to preserve the standard artwork fallback.

## Safety and compatibility

Do not patch by guessing a class offset, method name, or resource identifier. Verify the hook against the exact 9.47.52 baseline first. Any later app version requires a fresh compatibility check.
