# `zlib-emcc.wasm` - compiled external module

> Traceability category: compiled external module (≠ our source code,
> ≠ an upstream overlay). A third-party binary artifact (zlib) recompiled to
> WebAssembly.

## What

`zlib-emcc.wasm` is zlib 1.3.1 (zlib license, https://zlib.net)
compiled to WebAssembly with Emscripten (`STANDALONE_WASM`,
`-DZ_SOLO -DNO_GZIP`), exposing a thin C surface
(`third-party/zlib/shim-emcc.c`):

```
zlib_input_reserve, zlib_output_ptr, zlib_deflate(in_len, level)
```

`zlib_deflate` calls `deflateInit2(strm, level, Z_DEFLATED, MAX_WBITS=15,
memLevel=8, Z_DEFAULT_STRATEGY)` then `deflate(Z_FINISH)` - exactly the
parameters of `java.util.zip.Deflater(level)` (which does
`deflateInit(level)` → `deflateInit2_(level, Z_DEFLATED, 15, 8,
Z_DEFAULT_STRATEGY)`). zlib header `78 da` at level 7 (IDAT), `78 9c` at
level 6 (iTXt).

Input and output buffers are allocated on demand (malloc); the module memory
is growable.

## Why

The CLI's `-tpng` deflates the IDAT through `java.util.zip.Deflater`, which
under Temurin OpenJDK 25.0.2 (the JDK generating the refs) is the bundled
native zlib 1.3.1. Under TeaVM-WASI, `Deflater` is backed by JZlib 1.1.3,
whose deflate heuristics diverge from zlib 1.3.1 on large streams. A
byte-identical IDAT therefore requires recompiling that exact zlib with the
same parameters.

## Provenance & rebuild

- Sources: `third-party/zlib/fetch-zlib.sh` downloads the files from the
  OpenJDK tag `jdk-25.0.2-ga` (details in [PROVENANCE.md](PROVENANCE.md)).
- Build: `third-party/zlib/build-emcc.sh`, run by `Build.java --native`
  inside the toolchain image (pinned emsdk, deterministic emcc). NO binary
  is committed (`*.wasm` is gitignored); `third-party/zlib/src/` is not
  committed either (materialized by `fetch-zlib.sh`, verified against
  `PROVENANCE.sha256` by ProvenanceGate).

## Integration

Merged by `wasm-merge` (`build-tools/PostprocessDriver.java`) as its own
memory (index assigned by merge order), only if the TeaVM wasm imports the `zlib` module (i.e. under
`feature.format.png` and a reachable PngIO path - otherwise `ZlibBridge` is
tree-shaken, 0 zlib-wasm symbols). Bridges `bridge.zlib_in /
zlib_out` → `memory.copy mZ 0` / `0 mZ` via `build-tools/WatSurgery.java`
(`--mems` receives the real mZ from `PostprocessDriver.java`). Java glue:
`src/main/java/org/plantumlwasm/bridge/ZlibBridge.java`, called by
`net/sourceforge/plantuml/png/PngIO.java` (IDAT level 7, iTXt level 6). The
JZlib `Deflater` remains in use for all other paths (SImageIO embed-images,
etc.).
