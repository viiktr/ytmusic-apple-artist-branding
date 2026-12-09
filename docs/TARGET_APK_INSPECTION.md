# Target APK inspection notes — 9.47.53.4

Inspection date: 2026-12-09  
Target: YouTube Music 9.47.53.4 ARM64, version code 94753240  
SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`

## Verified archive facts

- The APK contains six DEX files.
- The EML resource bundle contains `music_page_header.eml-js_d07c6d42fca25f93` (292,659 bytes).
- The bundle contains readable component references including `music_page_header.list_item.$0`, `avatar.eml`, and `music_hero_teaser_card`.
- Related resources include `music_blurred_background_header`, `music_colored_background_header`, and `music_shelf_header`.
- Presenter class definitions and method bodies have been inspected in the target DEX.

## Presenter identification

The relevant obfuscated classes are in `classes3.dex`:

| Class | Verified presenter name | Role indicated by its implementation |
|---|---|---|
| `Ljcn` | `MusicImmersiveHeaderPresenter` | Artist-style immersive header with subscriber count, Subscribe button, description, and Play/Radio actions |
| `Ljew` | `MusicVisualHeaderPresenter` | Separate visual-header implementation |
| `Ljcc` | `MusicElementHeaderPresenter` | Generic element-header implementation; not the preferred artist-header hook |

### Verified artist-header binding method

`Ljcn.il(Ladrb;Ljava/lang/Object;)V` is the model-binding method for `MusicImmersiveHeaderPresenter`.

Verified behaviour:

- Casts the model argument to `Lanxw`.
- Binds the header title and description.
- Binds subscriber-count and subscription information.
- Binds Play/Radio specialty actions.
- Updates the header images and containers.
- The constructor resolves the corresponding image views, text views, Subscribe button, and specialty-action containers.

A decompiled reference copy of the same named presenter corroborates the layout resource (`immersive_header`) and the artist-specific controls. The exact target APK's class, method, and model field layout were inspected independently; the external source is corroboration, not a substitute for target inspection.

## Artist identity and route trace

The header model `Lanxw` does not expose a direct browse-ID string field. The `Ladrb` context argument is read for `isSideloadedContext`, not for artist identity.

An upstream route source was identified in the target APK:

- `Lgbb.b()Ljava/lang/String;` returns the current route string stored in field `m`.
- `Lgbb.e(Lakdw;Ljava/util/Map;Lgjv;)V` extracts the route identifier from `Lajto.c` in the page metadata and writes it to `Lgbb.m`.

A decompiled reference implementation of the corresponding page controller corroborates that route IDs beginning with `UC` are artist-channel pages. This supports a `UC...`-only artist guard, subject to verifying the bridge from the `Lgbb` instance to the presenter hook.

### Route correction

`FEmusic_immersive` is used for YouTube Music's Samples tab. It is not an artist-page discriminator and must not be used as the logo patch guard.

## Hook decision and remaining gap

- Preferred UI hook: `Ljcn.il(Ladrb;Ljava/lang/Object;)V`.
- Preferred identity source: `Lgbb.b()` / `Lgbb.m`.
- Intended guard: current browse ID begins with `UC`.
- Remaining verification: safely bridge the active route ID to the presenter, with correct invalidation on page changes and presenter reuse.

The earlier note that `Ljbq.a(ViewGroup)` itself constructs `Ljcn` was too strong: its inspected method body did not establish that direct construction path. The exact presenter is real and its UI binding is verified, but the factory/route-to-presenter registration chain still needs a precise target-version trace.

The EML-JS file remains a serialized component bundle, not ordinary standalone JavaScript. It is not currently the preferred hook route.

See [ARTIST_ROUTE_TRACE.md](ARTIST_ROUTE_TRACE.md) for the detailed route findings.
