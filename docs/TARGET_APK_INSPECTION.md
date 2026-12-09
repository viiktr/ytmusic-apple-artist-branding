# Target APK inspection notes — 9.47.53.4

Inspection date: 2026-12-09  
Target: YouTube Music 9.47.53.4 ARM64, version code 94753240  
SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`

## Verified archive facts

- The APK contains six DEX files.
- The EML resource bundle contains `music_page_header.eml-js_d07c6d42fca25f93` (292,659 bytes).
- The bundle contains readable component references including `music_page_header.list_item.$0`, `avatar.eml`, and `music_hero_teaser_card`.
- Related resources include `music_blurred_background_header`, `music_colored_background_header`, and `music_shelf_header`.
- DEX class definitions and method bodies have now been inspected for the three presenter leads. The names are not merely string-table hits.

## Presenter identification

The relevant obfuscated classes are in `classes3.dex`:

| Class | Verified presenter name | Role indicated by its implementation |
|---|---|---|
| `Ljcn` | `MusicImmersiveHeaderPresenter` | Immersive hero/header; multiple image views, title/subtitle text, action button, and header action containers |
| `Ljew` | `MusicVisualHeaderPresenter` | Visual header; separate image and text binding path |
| `Ljcc` | `MusicElementHeaderPresenter` | Generic element-header presenter; not the preferred artist-hero hook |

### Strongest artist-hero hook candidate

`Ljcn.il(Ladrb;Ljava/lang/Object;)V` is the model-binding method for `MusicImmersiveHeaderPresenter`.

Verified behaviour:

- The method casts its model argument to `Lanxw`.
- It binds the `Lanxw.c` rich-text field into the presenter's title `TextView`.
- It binds additional rich-text and action fields, including a button label.
- It updates the presenter's image/header content and action containers.
- The class constructor resolves its own header image views, text views, button, and layout containers.
- The factory method `Ljbq.a(ViewGroup)` contains the construction path for `Ljcn`, so this is an instantiated presenter, not dead metadata.
- `Ljcn` also has a thumbnail/layout method `j(I)V` that reads the immersive model's thumbnail data and updates its image views.

This makes `Ljcn.il(...)`, after the original binding completes, the best current injection-point candidate for an artist-style immersive hero. The alternative `Ljcc` path is a generic element header, while `Ljew` is a distinct visual-header path.

## What is not yet proven

- The APK contains the `FEmusic_immersive` and `FEmusic_immersive_preview` route markers, and the immersive presenter consumes the `Lanxw` header model. The exact runtime mapping from those browse routes to this presenter has not yet been demonstrated end-to-end.
- The `Lanxw` model fields exposed by the presenter do not include an obvious artist browse ID. The binding method receives an `Ladrb` context object, but the inspected code only reads the `isSideloadedContext` flag from it.
- Therefore, the presenter is identified and the model-binding method is verified, but a strict artist-only identity guard and browse-ID/catalogue-title source are still outstanding. Do not attach a logo to every immersive header until that guard is established.
- The EML-JS file remains a serialized component bundle, not ordinary standalone JavaScript. It is not currently the preferred hook route.

## Engineering consequence

Proceed by tracing the immersive browse response and its surrounding page context to the `Ljcn` binding call. Establish how to distinguish an artist page and obtain its browse ID plus catalogue evidence. Then hook `Ljcn.il` after the original method, only for a positively identified artist page. Preserve the existing header unchanged for non-artist pages, ambiguous matches, missing logos, or lookup failures.
