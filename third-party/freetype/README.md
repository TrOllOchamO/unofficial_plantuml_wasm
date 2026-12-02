# `freetype-emcc.wasm` - compiled external module

> Traceability category: compiled external module (≠ our source code,
> ≠ an upstream overlay). A third-party binary artifact (FreeType) recompiled
> to WebAssembly.

## What

`freetype-emcc.wasm` is the FreeType library (FTL / GPLv2 license,
https://freetype.org) compiled to WebAssembly with Emscripten, exposing a
thin C API surface (`third-party/freetype/shim-emcc.c`):

```
ft_init, ft_input_reserve, ft_output_buf,
ft_face_load, ft_face_set_pixel_size, ft_get_glyph_index,
ft_get_advance_16_16, ft_get_hinted_advance_26_6,
ft_get_codepoint_advance_16_16, ft_string_advance_16_16,
ft_get_kerning_26_6,
ft_face_units_per_em, ft_face_ascender, ft_face_descender, ft_face_diag,
ft_load_glyph_outline, ft_render_glyph_bitmap,
ft_render_glyph_gray, ft_render_glyph_gray_hinted, ft_render_glyph_gray_tx
```

The gray rasterizers (PNG pipeline) rasterize a glyph as 8-bpp gray
(`FT_RENDER_MODE_NORMAL`, `smooth` module), hinted (interpreter v35) or
unhinted, reproducing the JDK's `Graphics2D.drawString` antialiased text;
`ft_render_glyph_bitmap` is the mono raster (`FT_LOAD_TARGET_MONO +
FT_RENDER_MODE_MONO`, `raster1` module) used by the circled-char path;
`ft_get_hinted_advance_26_6` provides the fractional-metrics-aware hinted
advances the JDK strike uses. Both modules are compiled+registered via
`include-override/freetype/config/ftmodule.h`.

The module owns its own linear memory (`memory`), linked growable (small
`INITIAL_MEMORY`); the font input buffer is allocated on demand by
`ft_input_reserve`. After `wasm-merge` (see
`build-tools/PostprocessDriver.java`) it becomes memory 1 of the final
wasm, memory 0 remaining PlantUML/TeaVM's. Bytes cross memories through two
`bridge.ft_in` / `bridge.ft_out` functions, rewritten into
`memory.copy 1 0` / `memory.copy 0 1` by `build-tools/WatSurgery.java`.

## Why

`sun.java2d`/JNI FreeType do not exist under TeaVM-WASI, yet byte-identical
PNG output requires the exact glyph rasters and advances the JDK gets from
its own bundled FreeType. This module is that FreeType, driven by our
Java-side ports (`GlyphOutline`, `RasterGraphics2D`, the TeaVM string
bounder): text metrics, hinted/unhinted gray rasters, the mono raster for
`<< (C,#color) >>` circled characters (`UnusedSpace` computes the Chebyshev
1-center on the mono bitmap), and the OTF/CFF advance chain
(`linearHoriAdvance`, `FT_DivFix` rounding) calibrated against the JDK.

## Provenance / rebuild

NO binary is committed: the module is rebuilt from the vendored, sha-pinned
sources by `Build.java --native` inside the toolchain image (pinned emsdk,
deterministic emcc), and the source tree is verified against
`PROVENANCE.sha256` by ProvenanceGate on every build.

1. `third-party/freetype/fetch-freetype.sh` - fetches the pinned FreeType
   sources (2.13.3) into `src/` (raw tarball cached under `dl/`, ignored).
2. `third-party/freetype/build-emcc.sh` - compiles `shim-emcc.c` + FreeType
   (module subset, see [PROVENANCE.md](PROVENANCE.md))
   with the pinned emsdk (`emcc`).

`shim-emcc.c` (the exposed C API), `build-emcc.sh` (the recipe) and
`include-override/` (module registration + the per-TU cmap hack) are
versioned here for provenance.
