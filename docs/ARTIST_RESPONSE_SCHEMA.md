# Artist browse response layout — YouTube Music 9.47.53

Source: content-free `SCHEMA` trace captured on device (artist page, 2026-12-12). Names are obfuscated and
specific to this app version.

## Observed (from the trace)

```
alts (browse response root)
├─ c: alwd, d: altm            header/metadata-side messages
├─ g: altt
│   └─ c: alty
│       └─ b[]  (2)            wrappers; each wrapper.c = aqso
│           └─ c: aqso
│               └─ i: aqsl
│                   └─ c: apxo
│                       └─ h[] (10)   <- sections / shelves; element fields seen: m:amod (9 of 10), aA:anve (1)
├─ m[] (2), z: alir            very large metadata/entity branches (collections of 364 x 38-324, 826, 5252 elements)
└─ unknownFields: aiqx         protobuf-lite bookkeeping (also memoizedSerializedSize / memoizedHashCode)
```

Renderer messages hang off extension maps (`aioe.b`, a `Map` whose values are the renderers), so a renderer's
type is identified by the map key's descriptor as well as by the value's class.

## Why the previous scan returned 0 titles

The depth-first scan visited `m` and `z` first (commit 44e417f's priority order) and consumed its 100k-node budget
there: the log shows `nodes=100023 (scan limit reached), strings=40, item-ID branches=0`. It never reached `g`.

## Current extractor

1. `locateSections()` follows `g.c.b[].c.i.c.h[]` and scans each section with its own node budget.
2. Only if that yields nothing, fall back to the whole-response scan with `g` read first and `m`/`z` last.
3. Protobuf bookkeeping fields are skipped and each collection is capped at 600 elements.

## Not yet verified

The internals of a section (shelf message, row, title text, ID fields) were beyond the captured trace. The
`SECTIONS` log lines added alongside this change trace exactly that subtree; use them to replace the
ID-anchored heuristic inside a section with an exact row/title path.
