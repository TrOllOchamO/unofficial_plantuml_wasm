# `graphviz-emcc.wasm` - compiled external module

> Traceability category: compiled external module (≠ our source code,
> ≠ an upstream overlay). A third-party binary artifact (Graphviz) recompiled
> to WebAssembly, like `third-party/freetype/freetype-emcc.wasm`.

## What

`graphviz-emcc.wasm` is Graphviz 14.1.5 (the `dot` layout engine + SVG
backend, EPL-1.0 license, https://graphviz.org) compiled to WebAssembly with
Emscripten (`-sSTANDALONE_WASM=1`), exposing a thin C API surface
(`third-party/graphviz/shim-emcc.c`):

```
dot_init, dot_input_buf, dot_input_capacity, dot_output_buf,
dot_render_buffered
```

The module owns its own linear memory (`memory`) and its own
indirection table (`__indirect_function_table`). After `wasm-merge` (see
`build-tools/PostprocessDriver.java`) it becomes memory 2 of the final
wasm in the full build (indices follow the merge order). Bytes cross memories through
two `bridge.in` / `bridge.out` functions, rewritten into `memory.copy 2 0` /
`memory.copy 0 2` by `build-tools/WatSurgery.java`.

The API is buffered (no cross-module callbacks): the DOT source is
copied into `input_buf` (256 KB), `dot_render_buffered(len)` runs
`gvContextPlugins → agmemread → gvLayout("dot") → gvRender("svg")`, and the
SVG accumulates in `output_buf` (4 MB); the return value is its length (or a
negative error code). See `shim-emcc.c`. These two buffers are static; the
module memory itself is growable.

## Why

Several PlantUML diagram families need the `dot` layout (state, class,
component, usecase, object, deployment, er, archimate). They all go through
svek (`net.sourceforge.plantuml.svek`). The CLI spawns the `dot`
executable; under TeaVM-WASI that is unreachable. Upstream's native escape
hatch is explicit:

```java
// net.sourceforge.plantuml.svek.DotStringFactory.getSvg(...)
if (TeaVM.isTeaVM())
    return net.sourceforge.plantuml.teavm.GraphVizjsTeaVMEngine.renderDotToSvg(dotString);
```

`isTeaVM()` (annotated `@PlatformMarker`) is folded to `true` by the TeaVM
codegen, so that branch is taken. Our `GraphVizjsTeaVMEngine` overlay (patch
category, replacing the upstream `@JSBody` stub that
`StripPlantumlDriver.java` removes) routes `renderDotToSvg` to this module
through `DotBridge`.

## libexpat is load-bearing, not optional

The module is compiled `--with-expat` (libexpat 2.6.4, see
`fetch-expat.sh`). PlantUML emits DOT with
`label=<<TABLE BGCOLOR="#xxxxxx" ...>...</TABLE>>`: the BGCOLOR is a
marker that `DotStringFactory.solve` rescans in the SVG to locate each
cluster/edge's geometry (`points=`/`d=`). Without expat, Graphviz silently
drops the HTML label → no marker → crash cascades
(`Cannot find color #xxxxxx`, `IndexOutOfBoundsException` in
`SvekUtils.getMinXY`).

## Provenance / rebuild

NO binary is committed: the module is rebuilt from the vendored, sha-pinned
sources by `Build.java --native` inside the toolchain image (pinned emsdk,
deterministic emcc), and the source tree is verified against
`PROVENANCE.sha256` by ProvenanceGate on every build.

1. `third-party/graphviz/fetch-graphviz.sh` - fetches Graphviz 14.1.5
   (gitlab tarball, sha-pinned).
2. `third-party/graphviz/fetch-expat.sh` - fetches libexpat 2.6.4
   (sha-pinned).
3. `third-party/graphviz/build-emcc.sh` - configures + compiles Graphviz
   `--with-expat`, then links `shim-emcc.c` with the pinned emsdk
   (`emcc -Oz -sSTANDALONE_WASM=1`).
4. `third-party/graphviz/build-native.sh` - the native dot 14.1.5 from the
   same source, used by the refs harness (`make refs`).

`shim-emcc.c` (the exposed C API), `build-emcc.sh`/`fetch-*.sh` (the
recipe) and `wasi-compat.h` (`flockfile`/`funlockfile` stubs) are versioned
here for provenance.

## Load-bearing detail: behavioural WASI stubs

The module imports a few `wasi_snapshot_preview1` functions that
`build-tools/WatSurgery.java` stubs to `i32.const 0`. That is correct for
the ones where only the return value matters, but wrong for
`fd_write(...nwritten_out)` (libc loops if `*nwritten` stays 0).
`shim-emcc.c` therefore provides its own behavioural `__wasi_fd_write` /
`__wasi_clock_time_get` which win the link (static inside the module),
so the strip never sees them.
