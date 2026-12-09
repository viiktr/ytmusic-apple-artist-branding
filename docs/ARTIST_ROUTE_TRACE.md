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

- Two `ImageView` fields.
- Header-related `View` fields.
- Artist description `YouTubeTextView`.
- Subscriber-count `TextView`.
- Subscribe button.
- Play and Radio specialty-button containers and labels.

The constructor resolves these views from the presenter's layout. A decompiled reference copy of this same named presenter corroborates the `immersive_header` layout and its artist-specific semantics. The external decompilation is corroboration only; the target APK's class, method, field types, and method bodies were inspected independently.

The exact target-version factory mapping is verified: `Ljax.b(Class)` registers model class `Lanxw` with an `Ljbq` factory instance using switch key `5`; `Ljbq.a(ViewGroup)` case `5` constructs `Ljcn`.

## 2. Artist identity is not in the header model

The `Lanxw` model contains display fields and nested header metadata, but no direct string browse-ID field. The presenter receives `Ladrb` as its context argument; the binding method reads `isSideloadedContext` from it, not an artist ID.

Therefore, the presenter method alone cannot safely decide which artist it is rendering. Route identity must be supplied from outside the header model.

## 3. Page-event route source verified in the target DEX

Class `Lgbb` contains:

- `e(Lakdw;Ljava/util/Map;Lgjv;)V`, the page-event handler.
- `b()Ljava/lang/String;`, which returns its string field `m`.

Within `Lgbb.e(...)`, the route metadata is read from `Lajto.c`. The resulting string is assigned to `Lgbb.m`; `Lgbb.b()` returns that stored value. This is the route lifecycle point to hook, rather than trying to derive the browse ID from `Lanxw` or `Ladrb`.

A public decompiled reference implementation of the corresponding page controller corroborates the semantics: artist-channel pages are dispatched when the browse ID begins with `UC`. The target-version route field read, assignment, and getter were inspected directly in the 9.47.53.4 DEX.

**Proposed bytecode bridge:** inject the extension callback immediately after the `Lgbb.m` assignment in `Lgbb.e(...)`, passing the already-read route string. This is intended to run for each page event so non-artist pages clear the state too. The callback has not yet been injected or runtime-tested.

## 4. Artist route guard and stale-result protection

The only supported artist discriminator for the first implementation is a non-empty browse ID beginning with `UC`. `FEmusic_immersive` is YouTube Music's Samples tab and is explicitly not an artist-page discriminator. Album, playlist, search, home, Samples, and other special routes must clear the artist state.

The repository now contains `ArtistRouteState`, a platform-independent state holder:
- Every page event increments a generation.
- A `UC...` route becomes the active artist route.
- Any other or null route clears the active artist route.
- Async work captures a `Snapshot`; the result is valid only if its generation and route still match.
- Explicit `clear()` invalidates outstanding work.

Unit tests cover the route guard, navigation to non-artist pages, repeated route events, and explicit clearing. This helper is not yet wired into Morphe or the app.

## 5. Remaining integration questions

The following must be verified before the patch is considered implemented:

1. Which of the presenter's two `ImageView` fields and frame containers correspond to the visible hero image area in the actual `immersive_header` resource.
2. Which `Lanxw` fields or associated page data provide enough YTM catalogue titles to prove Apple artist identity.
3. How to associate an async logo result with the exact presenter/view binding, in addition to the route generation, so recycled views cannot show stale logos.

The route event source and artist presenter are identified, but the overlay host and catalogue extraction are not complete.

## 6. Morphe integration shape

Morphe's current music patch architecture uses:
- Kotlin patch definitions under `patches/src/main/kotlin/app/morphe/patches/music/`.
- Java runtime code under `extensions/music/src/main/java/app/morphe/extension/music/`.
- Injected extension calls from the Kotlin patch into the Java runtime class.

The feature will remain in this repository. A reproducible CI workflow can overlay the patch and extension sources into a clean Morphe patches checkout for building; the project owner does not need a laptop or local Android build setup.

No integrated Morphe patch or installable artifact has been built yet.
