# Artist header and route identity trace — target 9.47.53.4

Inspection date: 2026-12-09  
Target APK: YouTube Music 9.47.53.4 ARM64  
SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`

## 1. Artist-specific presenter and factory mapping verified

The target APK defines `Ljcn` with the runtime presenter name:

`com/google/android/apps/youtube/music/ui/presenter/MusicImmersiveHeaderPresenter`

Its binding method is:

`Ljcn.il(Ladrb;Ljava/lang/Object;)V`

The method casts its model to `Lanxw` and binds the artist header's title, description, subscription information, images, and specialty actions. The class fields include:

- Header image views and image container.
- Artist description `YouTubeTextView`.
- Subscriber-count `TextView`.
- Subscribe button.
- Subscription-info container.
- Play and Radio specialty-button containers and labels.

The constructor resolves these views from the presenter's layout. A decompiled reference copy of this same named presenter confirms the layout resource is `immersive_header` and shows the subscriber count, Subscribe button, artist description, Play action, and Radio action being populated by the binding method. The external decompilation is used as corroboration only; the target APK's class, method, field types, and method bodies were inspected independently.

The exact target-version factory mapping is also verified: `Ljax.b(Class)` registers model class `Lanxw` with an `Ljbq` factory instance using switch key `5`; `Ljbq.a(ViewGroup)` case `5` constructs `Ljcn`. Thus the actual `Lanxw` model is routed to this presenter by the app's model-to-view factory.

The target `Lanxw` protobuf field layout corresponds structurally to the model used by that decompiled presenter. This is not a generic banner presenter: it is the artist-style immersive header.

## 2. Artist identity is not in the header model

The `Lanxw` model contains display fields and nested header metadata, but no direct string browse-ID field. The presenter receives `Ladrb` as its context argument; the binding method reads `isSideloadedContext` from it, not an artist ID.

Therefore, the presenter method alone cannot safely decide which artist it is rendering. A route identity must be supplied from outside the header model.

## 3. Upstream current-page identity source found

In the exact target APK, class `Lgbb` has:

- `b()Ljava/lang/String;`, which returns its string field `m`.
- `e(Lakdw;Ljava/util/Map;Lgjv;)V`, which extracts a route identifier from page metadata and writes it to field `m`.

The route value is obtained from the `Lajto.c` field in the page metadata. This gives us an upstream source for the active page identifier, separate from the header model.

A public decompiled reference implementation of the corresponding page controller corroborates the semantics: its matching getter returns the active route string, and its route handler checks IDs beginning with `UC` when dispatching artist-channel pages. The target's corresponding class/method structure and field assignment were verified directly in the 9.47.53.4 DEX.

This gives a viable artist-only discriminator: the active page route should be an artist channel browse ID beginning with `UC`. Do not treat every immersive header or every music endpoint as an artist page.

## 4. Important route correction

`FEmusic_immersive` is used for YouTube Music's Samples tab. It is **not** an artist-page discriminator and must not be used to gate the logo patch.

Artist channel pages use channel browse IDs beginning with `UC`. Other special artist routes (for example listening-review/community pages) should remain unsupported until separately verified.

## 5. Remaining integration question

The artist presenter, its exact model-to-view factory mapping, and the upstream current-page identifier source are now identified. What is not yet verified is the safest way to bridge the active `Lgbb` page identifier to `Ljcn.il` in the Morphe extension without relying on a stale global value during navigation or view reuse.

The next implementation step is to inject a narrowly scoped route-state bridge: update it when `Lgbb.e` completes, then have the `Ljcn.il` hook proceed only when the current route is a `UC...` artist page. The bridge must be cleared or invalidated on page changes/unbinds, and it must not affect album, playlist, Samples, search, or other headers.

## 6. Hook decision

Preferred UI binding hook: `Ljcn.il(Ladrb;Ljava/lang/Object;)V`.

Preferred identity source: `Lgbb.b()` / field `Lgbb.m`, populated by `Lgbb.e(...)`.

Guard: current browse ID begins with `UC`.

Do not implement the logo overlay until the route-state bridge and its lifecycle are verified. No Morphe patch has been built yet.
