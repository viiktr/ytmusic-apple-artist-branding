# Implementation status

Last updated: 2026-12-09

## Completed groundwork

- Added `AppleArtistLogoResolver.java`, a UI-independent resolver for Apple's public artist catalogue and artist-page `artistLogo` metadata.
- Added `AppleCatalogueMatcher.java`, porting BitChord's conservative artist/title normalization (including `# Implementation status

Last updated: 2026-12-09

## Completed groundwork

/`s`, accents, edition suffixes, and a short-title evidence threshold). The new JVM tests pass in GitHub Actions on commit `a2f627f7`.
- Added parser tests for missing hydration data, malformed hydration JSON, and transparent-logo URL/aspect-ratio extraction.
- Hardened artist selection: if more than one same-name Apple artist independently matches supplied YouTube Music catalogue titles, the resolver rejects the lookup.
- Recovered and inspected the exact target YouTube Music 9.47.53.4 ARM64 APK. SHA-256: `bdd447535718579fd55da92007a34aafc67441b179561f1128dcca99ae2b1abe`.
- Identified the actual `MusicImmersiveHeaderPresenter` class and binding method in the target DEX.
- Verified the exact target-version model-to-presenter factory mapping: `Lanxw` → `Ljbq` switch key `5` → `Ljcn`.
- Traced the page identifier in `Lgbb.e(...)`: it reads `Lajto.c`, writes the route string to `Lgbb.m`, and `Lgbb.b()` returns that field.\n- Traced the browse-response handoff: `Lgjc.apply(Object)` copies the parsed `Lwed` response wrapper into `Lhbr.h` (`BrowseModel.response`); `Lwed.a` is the underlying `Lalts` response protobuf.
- Added a Morphe route hook that clears stale route state at handler entry and publishes the newly parsed browse ID after the `Lgbb.m` field write.
- Added a Morphe browse-response hook after `Lgjc.apply(...)` stores the response wrapper in `Lhbr.h`; the extension reads `Lwed.a` and keeps a weak, route-generation-scoped reference to the `Lalts` response protobuf. Morphe compile is running for this new hook.\n- Added a Morphe presenter hook at the end of `Ljcn.il(Ladrb;Object;)`, after the artist model is bound.
- Added a defensive extension bridge that captures the current `UC...` route, generation, presenter host, and displayed artist title. It does not yet request or display logos.
- Added a GitHub Actions workflow that checks out Morphe's current source tree, applies this project's overlay, and compiles the Morphe patch and Music extension.

## Exact target findings

- UI presenter: `Ljcn` = `MusicImmersiveHeaderPresenter`.
- Binding method: `Ljcn.il(Ladrb;Ljava/lang/Object;)V`.
- Model registration: `Ljax.b(Class)` registers `Lanxw` with factory key `5`; `Ljbq.a(ViewGroup)` case `5` constructs `Ljcn`.
- Model: `Lanxw`; it contains header display data but no direct browse-ID string.
- Context argument: `Ladrb`; the presenter reads `isSideloadedContext`, not artist identity.
- Route event handler: `Lgbb.e(Lakdw;Ljava/util/Map;Lgjv;)V`.
- Route value: `Lajto.c`, assigned to `Lgbb.m`; `Lgbb.b()` returns the stored value.
- Artist guard: browse ID begins with `UC` and is longer than the two-character prefix.
- `FEmusic_immersive` is the Samples tab, not an artist route.
- The candidate presenter host is inherited field `Lizx.f`; the displayed artist title is read from the inherited title TextView field `Lizx.g`. Both reads are defensive and fail closed.

Detailed findings: [ARTIST_ROUTE_TRACE.md](ARTIST_ROUTE_TRACE.md).

## Current status

| Item | Status |
|---|---|
| Recover exact target APK | Done |
| Identify artist presenter and binding method | Done |
| Verify model-to-presenter factory mapping | Done |
| Trace route identifier from page event | Done |
| Add Morphe route hook | Implemented; Morphe compile passed |
| Add post-bind presenter hook | Implemented; Morphe compile pending |
| Add generation-scoped presenter capture | Implemented; runtime not yet device-tested |\n| Capture artist browse response protobuf | Implemented in source; Morphe compile pending |
| Compile patch and Music extension in Morphe | Passed in GitHub Actions |
| BitChord-style catalogue title matcher | Implemented; JVM CI passed |
| Implement JSON browse-response track-title extractor | Implemented; JVM CI passed, not wired to YTM response yet |\n| Verify `Lgjc.apply` response handoff and `Lwed.a` protobuf field | Verified in target DEX |\n| Parse `Lalts` artist response protobuf into track titles | Not started |
| Resolve and render Apple artist wordmark | Not started |
| Build/apply patch against exact 9.47.53.4 APK | Not started |
| On-device test | Not started |

## Current implementation behaviour

The Morphe patch has two injection points:

1. `Lgbb.e(...)`: clears the previous route at entry, then publishes the new browse ID immediately after YTM stores it in `Lgbb.m`.
2. `Ljcn.il(...)`: calls the extension after the presenter has completed binding the `Lanxw` artist model.

The extension only captures a presenter if the active route is a valid `UC...` artist channel. It uses weak references and a route generation to prevent future asynchronous work from applying to a stale view. Reflection failures are swallowed and leave the stock UI untouched.

The exact 9.47.53.4 DEX inspection confirms `Lanxw` is the immersive-header model, not the complete artist page: its presenter binding reads header/title/description/action metadata, but the binding does not provide the artist's song catalogue. The next extraction task must therefore follow the artist page's browse response/shelf data rather than guessing that titles exist on the header model.

This is not yet a user-visible logo feature. No Apple lookup is started until reliable YTM catalogue-title extraction is implemented and verified.

The overlay compile workflow passed against the current Morphe main branch. This verifies Kotlin patch and Java extension compilation against Morphe's current APIs; it does not yet verify fingerprint matching or apply the patch to the target APK.

## Remaining engineering steps

1. Confirm the Morphe overlay compiles against the current Morphe patcher/extension APIs.
2. Run the exact fingerprints against the recovered 9.47.53.4 APK and verify each resolves exactly once.
3. Parse the captured `Lalts` protobuf from the artist browse response into reliable track titles. The JSON renderer extractor is only a tested helper; it is not yet connected to this protobuf. Do not infer identity from artist name alone.
4. Verify the hero host is a suitable `ViewGroup` and determine a layout that does not cover controls or the original title.
5. Connect the resolver to the route-generation and presenter binding token.
6. Render a transparent logo with `FIT_CENTER`, original-header fallback, and bounded caching.
7. Build through Morphe and test on-device.

## Safety behaviour

- Never display a logo for an uncertain artist match.
- Leave the original YouTube Music header untouched if lookup fails or no suitable logo exists.
- Run network work off the UI thread.
- Preserve the logo aspect ratio with `FIT_CENTER`; do not cover controls.
- No root, bootloader unlock, or custom ROM should be required.
- No complete Morphe patch, patched APK, or installable artifact exists yet.
