# Licensing

Our code is under the Apache License 2.0 ([`LICENSE`](LICENSE)), Copyright
2025-2026 the project's contributors, except the files that hold OpenJDK
code (ported, or transposed from its C sources): those carry Oracle's
copyright and stay under OpenJDK's GPLv2 with the Classpath Exception, our
changes included. A wasm built from this repository also
contains third-party code and data, each part under its own license, and
which parts depends on the build configuration. Three places say it all:

- this file: how the licenses fit together and what a binary allows;
- [`THIRD-PARTY.md`](THIRD-PARTY.md): every third-party component we use,
  its license, authors, version and source (checked by every build);
- `dist/<name>/licenses/`: written by each build, the folder to ship with
  its `plantuml.wasm`. Its `LICENSE.md` says, in plain words, whether the
  binary may be given to others and how (ship this folder, tell where the
  source is), and lists exactly the parts the binary contains. Next to it
  are the license texts those parts need and a short
  `README.md` for whoever finds the folder in your project. That README
  gives the credits some licenses require in the documentation of the
  binary (FreeType, the IJG, the emoji set), so shipping the folder gives
  them. A link
  alone does not replace the texts: most of these licenses require them to
  travel with the binary.

This licensing work is a careful, good-faith best effort, but it may contain
mistakes: it is not legal advice. Have it reviewed before you publish a binary.

## What a clash means

A license applies when you convey the binary to someone else (GPLv3 §2:
"You may make, run and propagate covered works that you do not convey, without
conditions"). With a clash:

| Allowed                                                                                                 | Forbidden                                                            |
| ------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------- |
| building it, running it on your machine                                                                 | giving or selling copies of the `.wasm`                              |
| using it inside your organization                                                                       | publishing it (package registry, Typst Universe, release asset)      |
| running it on your server and serving the rendered diagrams (none of the licenses involved is the AGPL) | serving the `.wasm` itself to browsers (the browser receives a copy) |

Of the ready-made configurations, `configs/full.properties` (the test harness
reference) has a clash; the others do not. To make your own build, copy one
and change values; `make config CONFIG=<file>` shows what it turns on.

## How the licenses fit together

- Apache-2.0 covers our code and the whole as an umbrella, without
  relicensing anything: each third-party part keeps its license and headers.
- Two components are multi-licensed and used under their permissive
  option: PlantUML under Apache-2.0 (it also offers GPL, LGPL, EPL and
  MIT) and FreeType under FTL (or GPLv2). Under the GPL, PlantUML would
  clash with Graphviz (EPL-1.0).
- The copyleft parts stay combinable: OpenJDK code is GPLv2 with the
  Classpath Exception and JLaTeXMath GPLv2+ with a linking exception (both
  allow linking with the rest, which is why OpenJDK code always sits in
  files of its own, never inside a file under another license such as
  TeaVM's Apache-2.0 classes); Graphviz and Smetana are EPL-1.0, a per-file
  copyleft (see below); the LGPL libraries (ditaa, parts of XeTeX) can be
  relinked thanks to the reproducible build.
- The one real conflict: a few PlantUML files are GPL-only
  (`plantuml-qr`, `plantuml-sudoku`, `javavp8decoder`). A binary with one of
  them and with Graphviz or Smetana cannot be shared. `configs/full.properties`
  is such a binary (the test reference); the other ready-made configurations
  leave them out.

> PlantUML publishes one Maven artifact per edition (`plantuml`,
> `plantuml-asl`, `-mit`, `-epl`, `-lgpl`, `-gplv2`;
> https://github.com/plantuml/plantuml README, https://plantuml.com/en/faq).
> The non-GPL editions leave out the files marked `::remove ... when
> __ASL__`, and OpenPDF, JLaTeXMath, ELK/EMF, Guava and ZXing. Besides those,
> the full and ASL jars of the pinned release differ only in six classes:
> the factories they register (no ditaa, sudoku or jcckit in the ASL
> edition) and the license text `version/License` prints. This project
> builds from the full `plantuml` edition (needed for PDF and math), so the
> Apache-2.0 option covers only the files upstream offers under it.

## EPL-1.0: Graphviz and Smetana

- The license text is [`licenses/EPL-1.0.txt`](licenses/EPL-1.0.txt).
- Source: Graphviz unmodified from https://gitlab.com/graphviz/graphviz, at
  the release `third-party/graphviz/fetch-graphviz.sh` pins, plus the WASI
  build shims `third-party/graphviz/shim-emcc.c` and
  `third-party/graphviz/wasi-compat.h` of this repository; Smetana is the
  unmodified PlantUML tree of the pinned release (`gen/`, `h/`, `smetana/`).
  Anyone receiving a binary can get them there.
- No additional restriction is placed on these parts. A build without any
  layout family carries no EPL code.

## Not included

- Build tools never reach a wasm: the emcc compiler and Binaryen tools
  (but emscripten's runtime libraries are linked: `emscripten-runtime`),
  typst, Maven plugins, the GPL web2c tools that generate C at build time,
  and the reference harness (xelatex, native dot, poppler). Pins of the
  repository that ship nothing are listed under "Not shipped" in
  [`THIRD-PARTY.md`](THIRD-PARTY.md).
- Apache Batik is not in the jar: PDF goes through OpenPDF.
- Known limit: `version/License` is the GPL edition's class, so the
  `license` and `version` diagrams print PlantUML's GPL text even in a build
  using the Apache-2.0 option.
