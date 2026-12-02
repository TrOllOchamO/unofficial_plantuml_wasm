# FreeType - source provenance

> The tree under `src/` is not committed: it is materialized on demand by
> the sha256-pinned fetch script and verified on every build against the
> committed `PROVENANCE.sha256` manifest (`ProvenanceGate`, wired into
> `Build.java --native` via mvn).

C sources of FreeType, direct-compiled to `freetype-emcc.wasm` (glyph
rasters + advances for the PNG pipeline and the circled-char path). See
`build-emcc.sh` (no `emconfigure`: the master `.c` of each needed module is
compiled directly).

## Exact upstream

|         |                                                                                                                                          |
| ------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| Project | FreeType                                                                                                                                 |
| Version | 2.13.3 (2024-08-12)                                                                                                                      |
| Tarball | `freetype-2.13.3.tar.xz`                                                                                                                 |
| URL     | `https://download-mirror.savannah.gnu.org/releases/freetype/freetype-2.13.3.tar.xz` (fallback: the download.savannah.gnu.org redirector) |

`src/current` is a symlink → `freetype-2.13.3/`. `fetch-freetype.sh`
extracts the pinned tarball; the materialized tree is pinned in
`PROVENANCE.sha256`. Config: `ftoption.h` compiled with
TT_INTERPRETER_VERSION v40 available, but the shim selects v35 at
runtime (`shim-emcc.c`, the JDK-parity hinted path) + override
`third-party/freetype/include-override/freetype/config/ftmodule.h`
(module list).

## Modules compiled

`build-emcc.sh` direct-compiles base, psnames, raster, sfnt, smooth,
truetype plus cff + psaux + pshinter (OpenType-CFF faces, the JDK cff
pipeline) and autofit (auto-hinter: fonts with NO native TT
instructions, e.g. TeX OTF/TTF - the JDK falls back to it too), with
`-I include-override -I src/include`. Everything else (type1, bdf, pcf,
sdf, caches, gzip…) is not registered.

Two modules are compiled separately, each with its own
`ft_setjmp`/`ft_longjmp` (wasmi has no exception handling, so there is no
real longjmp; `include-override/freetype/config/ftstdlib.h`):

- `sfnt.c`, with `-DFT_HACK_CMAP_SKIP_VALIDATE`: `ft_setjmp` returns 1, so
  cmap validation is skipped;
- `smooth.c`, with `-DFT_GRAY_CELLS_ON_HEAP`: when the gray rasterizer's
  cell pool is full, its next cells come from the heap instead of a
  longjmp, so a large or complex glyph renders with no limit, with the same
  coverage as upstream.

## (Re)generation / bump

`fetch-freetype.sh` re-downloads + extracts the tarball. Bumping is
discouraged (PNG/circled-char byte identity would need re-validation).
`build-emcc.sh` (pinned emsdk, deterministic emcc, run by `Build.java
--native`) reproduces `freetype-emcc.wasm` byte-identically.
