# Target APK inspection notes — YouTube Music 9.47.53

Inspection date: 2026-12-09  
Target app version: YouTube Music 9.47.53, version code 94753240 (ARM64).  
Inspection artifact: an APK distribution variant previously labeled 9.47.53.4; that suffix is not the app version displayed by YouTube Music.  
SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`

## Verified archive facts

- The APK contains six DEX files.
- The EML resource bundle contains `music_page_header.eml-js_d07c6d42fca25f93` (292,659 bytes).
- The bundle contains readable component references including `music_page_header.list_item.$0`, `avatar.eml`, and `music_hero_teaser_card`.
- Related resources include `music_blurred_background_header`, `music_colored_background_header`, and `music_shelf_header`.
- Presenter class definitions, factory registration, and method bodies have been inspected in the target DEX.

## Presenter identification and exact model-to-view registration

The relevant obfuscated classes are in `classes3.dex`:

| Class | Verified presenter name | Role indicated by its implementation |
|---|---|---|
| `Ljcn` | `MusicImmersiveHeaderPresenter` | Artist-style immersive header with subscriber count, Subscribe button, description, and Play/Radio actions |
| `Ljew` | `MusicVisualHeaderPresenter` | Separate visual-header implementation |
| `Ljcc` | `MusicElementHeaderPresenter` | Generic element-header implementation; not the preferred artist-header hook |

The exact target-version registration chain is now verified:

1. `Ljax.b(Class)` registers model class `Lanxw` with an `Ljbq` view factory. The factory instance is created with switch key `5`.
2. `Ljbq.a(ViewGroup)` uses a packed switch on that key.
3. Switch case `5` constructs `Ljcn` (`MusicImmersiveHeaderPresenter`) from its dependencies and the supplied view.
4. `Ljcn.il(Ladrb;Ljava/lang/Object;)V` is the model-binding method and casts the supplied model to `Lanxw`.

This is a direct model-to-presenter mapping in the target APK, not an inference from class names or string-table hits.

### Verified artist-header binding method

`Ljcn.il(Ladrb;Ljava/lang/Object;)V`:

- Casts the model argument to `Lanxw`.
- Binds the header title and description.
- Binds subscriber-count and subscription information.
- Binds Play/Radio specialty actions.
- Updates the header images and containers.
- The constructor resolves the corresponding image views, text views, Subscribe button, and specialty-action containers.

A decompiled reference copy of the same named presenter corroborates the layout resource (`immersive_header`) and artist-specific controls. The exact target APK's class, factory mapping, method, and model field layout were inspected independently; the external source is corroboration, not a substitute for target inspection.

## Artist identity and route trace

The header model `Lanxw` does not expose a direct browse-ID string field. The `Ladrb` context argument is read for `isSideloadedContext`, not for artist identity.

An upstream route source was identified in the target APK:

- `Lgbb.b()Ljava/lang/String;` returns the current route string stored in field `m`.
- `Lgbb.e(Lakdw;Ljava/util/Map;Lgjv;)V` extracts the route identifier from `Lajto.c` in the page metadata and writes it to `Lgbb.m`.

A decompiled reference implementation of the corresponding page controller corroborates that route IDs beginning with `UC` are artist-channel pages. This supports a `UC...`-only artist guard, subject to verifying the bridge from the `Lgbb` instance to the presenter hook.

### Route correction

`FEmusic_immersive` is used for YouTube Music's Samples tab. It is not an artist-page discriminator and must not be used as the logo patch guard.

## Exact-binary follow-up from 2026-12-11

The user-provided YouTube Music 9.47.53 APK was rechecked against the recorded target hash and matches exactly:
`bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`.

The following exact method descriptors were read from that APK's DEX tables:

- `Ljcn.il(Ladrb;Ljava/lang/Object;)V` — artist header model binder.
- `Ljcn.<init>(Landroid/content/Context;Ladml;Liyg;Lgiq;Ljhf;Laimm;Lils;Liux;Lbfj;Landroid/view/View;)V` — presenter constructor.
- `Ljbq.a(Landroid/view/ViewGroup;)Ladrd;` — view factory method that contains a direct constructor invocation for `Ljcn`.

The constructor has one normal `RETURN_VOID` exit in the target DEX. A constructor-completion diagnostic was added to the patch source, separate from the existing `il(...)` entry/bind diagnostics. This distinguishes three cases on device: presenter not instantiated, presenter instantiated but binder not reached, and binder reached. It does not change resolver behavior or claim that rendering is fixed.

The latest device trace still shows route capture and the synthetic browse-dispatch entry, but no artist-header entry. Until the new constructor diagnostic is built and observed, the runtime cause remains unproven.

## Verified browse-response wrapper constructor hook

The exact target APK also defines Lwed.<init>(Lalts;)V in classes2.dex. Its constructor initializes the wrapper and stores the supplied parsed browse protobuf in field a (type Lalts;) before returning. The constructor has one normal RETURN_VOID exit.

The constructor is called from multiple response paths, including Lgjc.apply, Lgjf.a, and Lgjg.d. The patch now hooks the constructor return and passes the fully initialized Lwed wrapper to the existing response bridge. This is deliberately broader than relying only on the synthetic Lgjc.apply dispatcher, whose runtime entry was absent in the device trace.

This is an exact-binary fingerprint and source/build validation only. It does not prove that the constructor is reached for the artist-page response on-device; the next runtime signal is DIAG callback=browse-response followed by browse response captured or the canonical-identity queue diagnostic.

## Hook decision and remaining gap

- Verified UI hook: `Ljcn.il(Ladrb;Ljava/lang/Object;)V`.
- Verified model registration: `Lanxw` → `Ljbq` switch key `5` → `Ljcn`.
- Preferred identity source: `Lgbb.b()` / `Lgbb.m`.
- Intended guard: current browse ID begins with `UC`.
- Remaining verification: safely bridge the active route ID to the presenter, with correct invalidation on page changes and presenter reuse.

The EML-JS file remains a serialized component bundle, not ordinary standalone JavaScript. It is not currently the preferred hook route.

See [ARTIST_ROUTE_TRACE.md](ARTIST_ROUTE_TRACE.md) for the detailed route findings.
