# Intended behavior and design constraints

## Goal

Give YouTube Music artist pages an Apple Music-inspired identity treatment: a clean artist logo/wordmark in the header, sized and positioned to remain legible over the existing header artwork.

This is a visual customization only. It must not alter playback, account behavior, subscriptions, listening history, or network authentication.

## Expected behavior

1. On supported artist pages, display the configured artist logo/wordmark.
2. Preserve aspect ratio; never stretch a logo to fill the avatar box.
3. Use a fit/contain presentation for logos, with transparent backgrounds preserved.
4. If no logo is configured or its image cannot load, fall back to the original YouTube Music artist image.
5. Avoid covering artist name, navigation, playback controls, or other header actions.
6. Keep the existing header behavior on non-artist pages.

## Constraints

- First implementation target: YouTube Music 9.47.53.4 (94753240), ARM64.
- No root requirement.
- No assumptions that the same patch applies to other versions or ABIs.
- Do not replace app signing or distribute Google's APK.
- Keep the patch source and build steps reproducible.

## Open implementation decisions

These cannot be decided responsibly until the EML component and presenter/image pipeline are decoded:

- Whether to replace the avatar model's image URI or add a separate logo layer.
- How artist IDs map to logo assets or user configuration.
- Whether the component supports transparent PNG/WebP/SVG inputs.
- How to package optional logo assets without increasing APK size unnecessarily.
