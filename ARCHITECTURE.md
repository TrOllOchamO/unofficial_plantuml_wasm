# Architecture

`plantuml.wasm` is built as a standard Java project, with no hidden scripts,
under one rule: upstream code stays pristine, every deviation is a named,
documented patch, and our own glue is kept to a minimum. When an output
differs from the CLI, there is exactly one place to look per kind of code.

Out of scope, by decision: several diagrams in one call, and identical
output for the diagrams that display the environment (JVM, real clock).

## Founding decisions

1. The patched TeaVM (WASI backend) compiles the Java side. The native
   dependencies (FreeType, Graphviz, libjpeg, zlib, brotli, HarfBuzz,
   XeTeX) are compiled to wasm with emscripten and merged as separate
   memories. PlantUML itself stays pristine.
2. Upstream is never edited in place: every deviation is a named,
   documented patch, listed in [patches/MANIFEST.md](patches/MANIFEST.md).
3. One wasm per build: each configuration (a `.properties` file) produces
   one binary, `dist/<name>/plantuml.wasm`, and its license report.
   Specialized builds are a build-time choice ([Configurability](#configurability)),
   not a runtime loading strategy.

## Three kinds of code

Every file belongs to one of three categories, and its location tells
which:

| category                  | location                                                                                                                                        | rule                                                                                                                                                                                                                                                                                              |
| ------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| upstream, pristine        | `third-party/` (C libraries), and what the build fetches and checks by hash (PlantUML jar, fonts, emsdk, TeaVM, the sources derived by patches) | never edited by hand. Each pin sits next to its fetch: the jar's sha256 in `build-tools/Build.java`, fonts in `FetchFonts.java`, the toolchain in the `Dockerfile`, C libraries in `third-party/<lib>/PROVENANCE.md`. Builds run only inside the pinned toolchain image (a guard in `Build.java`) |
| patch, a traced deviation | `patches/`: ASM passes, the TeaVM patch, and `patches/upstream/` (pinned origin plus one diff per origin; no derived source is committed)       | any change to an upstream artifact. One deviation per entry, named, with what it does, why, and when it can go. Indexed in [patches/MANIFEST.md](patches/MANIFEST.md)                                                                                                                             |
| glue, our code            | `src/main/java/org/plantumlwasm/`, `examples/`, `build-tools/`                                                                                  | as little as possible: the entry point, the bridges to the C modules, the build configuration                                                                                                                                                                                                     |

To find where a divergence comes from, read
[patches/MANIFEST.md](patches/MANIFEST.md), then the glue; everything else
compares line by line with upstream.

An upstream class that does not compile, or needs what WASI lacks, is never
copied into our tree, where it would look like our own code. The change is
either an ASM patch on the jar (preferred: sources stay untouched, and the
pattern match fails loudly if upstream changes shape), or a source overlay:
a pinned origin plus a diff under `patches/upstream/`, materialized at build
time into `target/generated-sources/upstream` with a provenance header and
compiled next to `src/main/java`. An overlay keeps its upstream class name,
so TeaVM links it instead of the jar's class.

## Configurability

`feature.*` keys, set by a build configuration (the keys it lists are on,
the others off), become constants of `org.plantumlwasm.config.BuildConfig`:
diagram types, output formats, fonts, embedded data. What a key turns off is
removed from the binary (TeaVM drops the code its constants make
unreachable, and generators skip the data). A format left out makes `render`
return 1 with a message; `PatchFormatKeep` keeps only the compiled branches
of `TextBlockExporter.createUGraphic`, so the other drivers go. Graphviz has
no key of its own: it follows the diagram types it lays out. Keys and proof:
[docs/configurability.md](docs/configurability.md); formats:
[docs/formats.md](docs/formats.md).

## A pure function

`render` receives everything it depends on as arguments (source, date,
resources, fonts, seeds, locale...) through the wasm-minimal-protocol ABI
(module `typst_env`). No state persists between calls. The contract is
[examples/ABI.md](examples/ABI.md), with working hosts under `examples/`.

## Memory layout

The module has several memories: m0, the TeaVM heap (32 MiB at first),
then one per C module (indices in merge order, `PostprocessDriver`), then
one read-only memory per embedded resource pack. The C modules start small
and grow on demand, and allocate their buffers when used; XeTeX grows once
to 512 MiB on the first LaTeX use. Memory never shrinks within an instance.

## Third-party components

Everything third-party that can reach a wasm has one record in
[THIRD-PARTY.md](THIRD-PARTY.md), and its facts are written nowhere else:
each build's `licenses/LICENSE.md` is computed from the records, and the
hand-written [LICENSING.md](LICENSING.md) and `NOTICE` hold only what does
not change with a component (how the licenses fit together, EPL
compliance). `build-tools/ThirdParty.java --check`, run at the start of
every build, refuses the build when:

- the repository pins something no record claims: a new `third-party/`
  directory, `patches/upstream/` origin, Maven dependency, Dockerfile pin,
  `build-tools/Fetch*.java` download or committed font file (pins that ship
  nothing are listed under "Not shipped");
- a pin changed (new version, new sha256, new ported file) since its record
  was reviewed;
- a record's version is not what its pins fix, a license text is cited by no
  record, a file of `src/` is ported from an unpinned upstream, or a version
  is written in [LICENSING.md](LICENSING.md) or `NOTICE`.

Adding or upgrading a component: write or update its record, then
`make license-review ID=<id>` once its license, copyright and version are
checked against the new upstream; the build says what is still missing.
`LicenseReport` also refuses a binary containing a module no record claims.
`tests/LicenseCases.java` makes each kind of drift on a copy and checks it is
refused.

## Build pipeline

1. `ProvenanceGate`: materialize the derived sources from
   `patches/upstream/`, verify every pin, refuse on any drift;
2. ASM patches on the pristine PlantUML jar (from `patches/plantuml/`);
3. generation of the embedded data the configuration asks for;
4. the emscripten modules the configuration needs;
5. TeaVM, Java to wasm (`mvn package`), with the patched class library;
6. multi-memory `wasm-merge` of the C modules, with the inventory of what
   the binary contains (merged modules, resources, linked Java functions);
7. `WatSurgery`: WASI stubs and `memory.copy` bridges;
8. `LicenseReport`: the `dist/<name>/licenses/` folder to ship (its
   `LICENSE.md` and the license texts), from that inventory (kept per build
   in `target/inventory-<name>/`) and the records of
   [THIRD-PARTY.md](THIRD-PARTY.md); it warns on a license clash.

Every step is declared in Java (generators and drivers in
`build-tools/*.java`, run from source); shell remains only for the C
toolchain (`*/build-emcc.sh`, `fetch-*.sh`). A few maintainer fuzz scripts
under `third-party/harfbuzz/` are Python; they are not part of the build.
