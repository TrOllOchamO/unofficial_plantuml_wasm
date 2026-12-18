# Embedded XeTeX: `<latex>` formula measurement by the reference engine

`xetex-bridge.wasm` is XeTeX (TeX Live 2025, sources pinned by commit,
`fetch-texlive-src.sh`) cross-compiled with emscripten, together with its
in-tree libraries (freetype2, harfbuzz, graphite2, icu, teckit, libpng,
zlib; pplib is built because web2c's configure requires it, but not linked:
it states no license, so XeTeX's two PDF-image entry points are wrapped to
stubs in `tex-bridge.c` that print why, and `build-emcc.sh` fails if a pplib
symbol reappears), the LatexManager preamble precompiled into `plantuml.fmt`,
and the Latin Modern OpenType fonts in a pack. The pack (13 MB raw: fmt,
LM + LM Math + DejaVu fonts, TFM, .tec, .def) is not inside the C module:
`build-tools/XetexPackDataGenerator.java` builds it as one brotli blob
(`XetexPackData.res.bin`, data module `res_XetexPackData` merged by the
postprocess, same regime as fonts/stdlib), decompressed at the first
`<latex>` formula and copied once into the module's arena
(`tex_pack_buf`/`tex_pack_load`, the high reserve outside the snapshot) by
`TexBridge`. The bridge is linked growable (16 MiB initial) and grown once
to 512 MiB by `tex_reserve()` on the first LaTeX use. Gate `feature.format.latex`: off => empty stub, not one xetex
byte or import in the wasm (full tree-shaking of both the engine and the
pack). It executes the LatexManager protocol
(`{\sbox0{$f$}\typeout{\the\wd0,\the\ht0,\the\dp0}}` fed as the engine's
terminal) on in-memory buffers, with zero WASI access. XeTeX (not pdfTeX) is
the engine because the reference CLI drives `xelatex`: text-inside-formula
(`\ `, `\text{}`) measures through TU OpenType text fonts, which TFM-based
engines cannot reproduce.

Truth: `bench-bridge.sh` = 58 formulas + 18 macro formulas + 20
text-inside-formula formulas + 6 by-name font lookups
(`tests/texmath-formulas*.txt`) byte-identical to the container's
`xelatex` (`tests/TexMathGolden.java`), 3 runs per instance (proof of the
"fresh process" semantics), 0 exception-handling opcodes, 0 imports
reached.

## Files

- `fetch-texlive-src.sh <dest>`: sha-pinned texlive-source branch2025
  tarball, subset texk/{web2c,kpathsea} + libs/{zlib,libpng,freetype2,
  harfbuzz,graphite2,icu,teckit,pplib} + the full madler zlib;
- `build-native.sh`: native XeTeX (recipe proof + local reference);
- `build-emcc.sh`: stage-1 `xetex-emcc.wasm` (real WASI, format dumps under
  `wasirun`), stage-2 `xetex-bridge.wasm` (tex-bridge.c + pack);
- `preamble-doc.tex`: the LatexManager preamble for the dump (see pitfalls);
- `tex-bridge.c`: virtual I/O layer + "fresh process" snapshot;
- `fcstub/`: fontconfig stub (no fontconfig database; file lookups
  `[lmroman10-regular]` - the ones LaTeX's TU encoding uses - go through
  kpathsea, and name lookups are served from the pack list, see below);
- `nosjlj.h`, `sjlj-stubs.c`, `wasi-compat.c`, `build-wasirun.sh`, `wasirun.c` (`--bridge IN
  [repeat [pack]]`), `mkstream.awk`, `extract-tsv.awk`, `bench-bridge.sh`:
  shared bridge/bench plumbing; the bench's raw pack (`run/xetex.pack`)
  comes from the same generator (`--raw`).

## Build pitfalls

- XeTeX refuses to `\dump` native fonts ("Can't \dump a format with
  native fonts or font-mappings"; the fmt is corrupted -> segfault on first
  run) and `\normalsize` already loads `[lmroman10-regular]` while the
  class is read. `preamble-doc.tex` bypasses `\define@newfont` for
  TU-encoded fonts only (the kernel's own `\split@name` reads the
  encoding off `\font@name`; compare against a `\detokenize{TU}` witness -
  `\string` tokens are catcode 12): the TFMs (math families) are loaded and
  dumped exactly as the reference does, the LaTeX font state is dumped, and
  `\AtBeginDocument{...\selectfont}` loads exactly the font the reference
  had current. Proven: current font, `\baselineskip`, 96/96 measures,
  native and wasm.
- ICU: the TL wrapper configures `icu-native` with emconfigure's CC ->
  pre-configure icu-native with the host cc; `--host=wasm32-unknown-none`
  unknown to ICU -> overwrite `config/mh-unknown` (which IS the error stub)
  with `mh-linux` (ICU's own documented workaround);
  `--with-data-packaging=archive` (no ELF object for genccode to build);
  the wrapper's final "mingw kludge" wants `lib/libicudata.a` -> copy the
  stub between two make passes. The data:
  `XeTeXFontMgr_FC::initialize()` opens the `macintosh` converter (Mac
  Roman name tables), which is table-driven -> the pure stub is not enough
  ("internal error; cannot read font names"); a mini package
  `cnvalias.icu` + `macos-0_2-10.2.cnv` (68 KB) built by `icupkg` +
  `genccode` -> `libicudata.a`.
  `\XeTeXinputencoding`/`\XeTeXlinebreaklocale` would fail loudly (not used
  by the protocol).
- FreeType: the TL wrapper runs FreeType's own configure at make time;
  our CFLAGS must reach it through the environment (a make command-line
  CFLAGS rides MAKEFLAGS into the sub-make and overwrites FreeType's own:
  `-DFT2_BUILD_LIBRARY` lost = modules compiled empty, `FT_Load_Glyph`
  undefined at link). Without `nosjlj.h` + SUPPORT_LONGJMP=0, `ft_setjmp`
  (ftgrays, sfnt) makes emscripten emit `env::invoke_*` imports.
- kpathsea under WASI: the Debian `ls-R` files of texmf-dist/texmf are
  symlinks into /var/lib/texmf (mount that directory too); the LM fonts
  live in /usr/share/texmf (TEXMFDEBIAN), not in texmf-dist.
- Pack (list in XetexPackDataGenerator): inventory via
  `KPATHSEA_DEBUG=4` over the full bench (l3backend-xetex.def,
  tex-text.tec, TFM) + the 72 Latin Modern OTF (every face/size so any
  styled `\text{}` resolves); the OTF are opened by FreeType through fopen
  -> served by BASENAME like everything else.

## Error path (invalid formulas): byte-identical message, zero traps

The protocol stream is served as the terminal (stdin, no input file):
jobname `texput`, `<*>` error contexts, `*` prompts glued to the typeouts -
exactly LatexManager's persistent `xelatex -halt-on-error` process. The fmt
freezes the interaction mode (`\dump`): dumped in nonstopmode, it switches
back to \errorstopmode at `\begin{document}` (preamble-doc.tex hook),
otherwise any terminal read is fatal. On an error: halt -> transcript
identical to upstream (cut by the reader at the first
"Transcript written on"); the continuation (upstream is dead, we are not)
survives without a trap: uexit/exit return (`_Noreturn` neutralized by
nosjlj.h), --wrap=terminatefontmanager no-op (double ICU/FT teardown),
fclose becomes a succeeding sink that only closes once, popen(w) = a RAM
sink, synthetic stdin
(cycle "}" / \end{document} / "s" / empty - only "}" terminates a runaway
\long macro argument), and the anti-loop guard only at synthetic-budget
exhaustion. Truth: bench-bridge (anchored error case) +
tests/TexMathFuzz.java (seeded differential fuzz, valid and mutated
formulas, the LatexManager reader replayed on both sides; for the
upstream-hang class see [docs/divergences.md](../../docs/divergences.md)).

## By-name fonts: the container's fontconfig universe reproduced

`\font\x="DejaVu Sans/B"`…: the pack embeds the container's `fc-list`
universe (Latin Modern + LM Math + DejaVu core) and fcstub provides
{FC_FILE, FC_INDEX} patterns without name strings: XeTeXFontMgr then falls
back to its own "last resort" (`cachedAll`) and names all fonts through
readNames() (FreeType + the ICU macintosh converter) - the same SFNT names
as the reference. Bench `tests/texmath-formulas-names.txt` 6/6
byte-identical.

## Documented residues

- by-name fonts through fontconfig-specific syntax (`:qualifier` patterns,
  fc alias families): outside the stub's scope (flat list);
- library versions = TeX Live 2025's in-tree ones (harfbuzz 10.2.0, ICU
  76.1, freetype 2.13.3) vs Debian's (12.3.2, 78.2, 2.14.2): no measured
  effect on the bench; re-check if the text corpus widens (shaping).
