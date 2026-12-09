# Target APK inspection notes — 9.47.53.4

Inspection date: 2026-12-09  
Target: YouTube Music 9.47.53.4 ARM64, version code 94753240  
SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`

## Verified archive facts

- The APK contains six DEX files.
- The EML resource bundle contains `music_page_header.eml-js_d07c6d42fca25f93` (292,659 bytes).
- The bundle contains readable component references including `music_page_header.list_item.$0`, `avatar.eml`, and `music_hero_teaser_card`.
- Related resources include `music_blurred_background_header`, `music_colored_background_header`, and `music_shelf_header`.
- DEX string tables contain `MusicImmersiveHeaderPresenter.java`, `MusicVisualHeaderPresenter.java`, `MusicElementHeaderPresenter.java`, and `FEmusic_immersive`.

## Important limitation

A DEX string-table hit is not proof that a named Java class is present as a class definition or that its methods can be hooked. A direct scan of the target DEX class-definition tables did not find class definitions with those presenter names, nor did it find matching source-file entries. The readable strings may be metadata, stale names, or references retained for another purpose.

The EML-JS file is a serialized component bundle, not ordinary standalone JavaScript. Printable strings reveal component references, but not enough of the binary component schema to safely inject a new view.

## Engineering consequence

Do not write a hook against the presenter names based only on string matches. The next step is to decode the target's obfuscated class definitions and the EML serialization/component contract, then trace the actual artist-page model and view binding. Until that is done, a safe UI integration point has not been established.
