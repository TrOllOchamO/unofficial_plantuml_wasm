# harfbuzz: OpenType text shaping (vendored)

> The tree under `src/` is not committed. It is materialized on demand by
> the sha256-pinned `fetch-harfbuzz.sh` and verified against the committed
> `PROVENANCE.sha256` (ProvenanceGate VendorCheck).

Origin: HarfBuzz 11.2.1 (github.com/harfbuzz/harfbuzz release tarball),
sha256 `093714c8548a285094685f0bdc999e202d666b59eeb3df2ff921ab68b8336a49`.

Why: PlantUML's `-tlatex`/TikZ output measures every text string by shelling
out to a live `xelatex` process (`LatexManager.getWidthHeightDepth` via
`ProcessBuilder`), which WASI cannot spawn. The measured TeX box dimensions
are a pure function of the font shaping, and XeTeX shapes text through
HarfBuzz internally. Probed byte-exact: `hb-shape` of Latin Modern
reproduces xelatex's `\the\wd0` (GPOS kerning + GSUB ligatures), and glyph
bboxes reproduce `\the\ht0`/`\the\dp0`. So we compile HarfBuzz to wasm and
replace the subprocess with in-module measurement for plain text (parity by
construction, HarfBuzz being XeTeX's own shaper); `<latex>` formulas go
through `third-party/xetex`. The same module also shapes PNG complex text
(RTL, combining marks) through `jdk_shape`, a replica of the JDK's HBShaper
glue.

- `build-emcc.sh` compiles the single-file amalgam `src/harfbuzz.cc` + our
  `shim.c` to `harfbuzz-emcc.wasm` (STANDALONE_WASM, `-DHB_NO_MT`).
- `shim.c` exposes the `hb_text_in`/`hb_out` buffers,
  `hb_measure(text_len, face, italicOrBold)` → `[w_sp, h_sp, d_sp]`, and
  `jdk_shape`.
- `fetch-lmodern.sh` fetches the Latin Modern faces embedded for TikZ text.
- `measure-native.sh` is the native proof (shim vs real xelatex);
  `measure-fuzz.*` and the `fuzz*.py` maintainer scripts (Python, not part
  of the build) drive the differential fuzz.

License: Old MIT (HarfBuzz), compatible with the mixed distribution.
