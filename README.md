# unofficial_plantuml_wasm

[PlantUML](https://plantuml.com) compiled to a single WebAssembly module,
with no WasmGC needed. This is not an official PlantUML project, and the
PlantUML authors do not maintain it.

`plantuml.wasm` takes a PlantUML source and returns the diagram (SVG, PNG,
PDF, ASCII art, LaTeX/TikZ, ...), with exactly the output the PlantUML
1.2026.6 command line produces: the test suite compares them
[byte for byte](docs/divergences.md#what-byte-identical-means-here).
It needs no Java, no Graphviz install, no filesystem, no network and no
clock: everything (Graphviz, fonts, the standard library, a TeX engine for
formulas) is inside the module, and any WebAssembly host can run it: the host
provides two small functions (hand over the arguments, receive the result)
and calls one, `render`. Ready-to-use hosts: JavaScript, Rust, C and Typst.

You choose what goes into the module (diagram types, output formats, fonts,
embedded libraries) when you build it: from around 23 MB for one diagram
type to around 80 MB with everything ([sizes](#what-it-costs)).

## Build a wasm

You need `make` and podman or docker (podman is used when both are
installed). Every tool (JDK, TeaVM, emscripten, Typst, the reference
PlantUML) lives in a pinned container image; the sources stay on your
machine and the outputs belong to you.

```sh
make build CONFIG=configs/full-redistributable.properties
```

The first run takes a while: it builds the toolchain image, then downloads
and compiles the sources. Later builds reuse both.

The result lands in `dist/full-redistributable/`:

- `plantuml.wasm`: the module;
- `licenses/`: the folder to ship along with it, ready to copy into your
  project. Its `LICENSE.md` says in plain words whether you may give this
  binary to others and the three steps to do it right (see
  [Licenses](#licenses)); the license texts sit next to it, and a short
  `README.md` tells whoever reads your project why the folder is there.

`make dev CONFIG=...` builds faster (lighter optimization, debug names
kept) for experiments; the output renders the same. `make` alone lists
all the available commands.

## Choose what goes in

A configuration is a `.properties` file that lists what to turn on;
everything it does not list is off. Ready-made ones in [`configs/`](configs/):

| configuration                     | contents                                                                                     | redistributable                            |
| --------------------------------- | -------------------------------------------------------------------------------------------- | ------------------------------------------ |
| `full.properties`                 | everything PlantUML has                                                                      | no (GPL-only parts next to Graphviz's EPL) |
| `full-redistributable.properties` | everything except the crash-panel QR code and two GPL-only easter eggs                       | yes                                        |
| `uml-classics-svg.properties`     | the 8 classic UML diagrams, SVG                                                              | yes                                        |
| `sequence-png.properties`         | sequence diagrams, SVG and PNG                                                               | yes                                        |
| `gantt-only.properties`           | gantt charts, SVG                                                                            | yes                                        |
| `zero-embed-sequence.properties`  | sequence diagrams, no embedded fonts, standard library or themes (the host passes the fonts) | yes                                        |

To make your own, copy one, edit it, and build it:

```sh
cp configs/sequence-png.properties my.properties
# e.g. add class diagrams and PDF output:
#   feature.factory.class=true
#   feature.format.pdf=true
make config CONFIG=my.properties     # shows every setting as the build understands it
make build  CONFIG=my.properties     # -> dist/my/plantuml.wasm
```

Most keys say what they do (`feature.factory.class`, `feature.format.png`,
`feature.embed.stdlib`...); [`pom.xml`](pom.xml) explains each one: what it
gives, when to turn it on, what it costs. `make list [themes|fonts|stdlib|locales]`
shows the names the list-valued keys accept, with their license and authors.
An entry with a `/` or ending in `.ttf`, `.otf` or `.puml` is a file of the
project (path from the project root), so you can embed your own fonts and
themes. A font, theme or library left out can still be passed by the host
at render time: see the arguments of `render` in [`examples/ABI.md`](examples/ABI.md).

### What it costs

Rough sizes, measured on the current release (they move a little with each
PlantUML version):

| build or setting                                                | `.wasm` size   | memory at instantiation                       |
| --------------------------------------------------------------- | -------------- | --------------------------------------------- |
| one diagram type, SVG, nothing embedded (`zero-embed-sequence`) | around 23 MB   | around 90 MiB                                 |
| everything (`full-redistributable`)                             | around 77 MB   | around 136 MiB                                |
| `feature.embed.stdlib=all` (every standard library package)     | + about 9 MB   | + about 9 MiB                                 |
| `feature.embed.themes=all` (every theme)                        | + about 15 KB  | + 64 KiB                                      |
| one DejaVu font family (4 faces)                                | + about 0.6 MB | + about 1 MiB                                 |
| `feature.format.latex`                                          | + about 11 MB  | + about 500 MiB on the first `<latex>` render |

`zero-embed-sequence` is the floor: the PlantUML engine itself is most of
it, and its host passes the fonts at render time. Memory is what the module
declares when instantiated; it grows on demand and never shrinks within an
instance.

A misspelled key stops the build with a suggestion. How each setting is cut
out of the binary, and how that is proven:
[`docs/configurability.md`](docs/configurability.md).

## Use the wasm

The module exports one `render` function. Arguments: the PlantUML source,
the output format, and optional extras (a fixed date, a locale, files for
`!include` and `<img:...>`, fonts, random seeds, command-line options). The
host examples wrap it:

```js
// my.mjs at the repository root; run: node my.mjs (Node >= 22)
import { writeFile } from "node:fs/promises";
import { PlantUml } from "./examples/js/plantuml.mjs";
const p = await PlantUml.load("dist/full-redistributable/plantuml.wasm");
const src = "@startuml\nAlice -> Bob\n@enduml";
await writeFile("diagram.svg", p.render(src));                    // Uint8Array
await writeFile("diagram.png", p.render(src, { format: "png" }));
```

```typst
// my.typ at the repository root; run: typst compile --root . my.typ
#import "examples/typst/lib.typ": render-puml
#image(render-puml("@startuml\nAlice -> Bob\n@enduml"), format: "svg")
```

- [`examples/`](examples/): the JavaScript, Typst, Rust and C hosts;
- [`examples/ABI.md`](examples/ABI.md): the interface, to write a host in
  another language.

Keep one instance and reuse it: the first render pays one-time costs (the
wasm engine prepares each function the first time it runs, the embedded
data is decompressed on first use). Under Typst a document with one small
diagram compiles in about 0.9 s, and each further diagram adds about 0.1 s
([`docs/performance.md`](docs/performance.md)).

## Licenses

Our code is under the Apache License 2.0 ([`LICENSE`](LICENSE)). A wasm also
contains third-party code and data under their own licenses (PlantUML,
Graphviz, OpenJDK parts, XeTeX, fonts, standard library packages...), and
which ones depends on the configuration. That is why every build writes its
own `licenses/LICENSE.md`, in plain words: whether you may give the `.wasm`
to others, and if so the steps to follow (ship that `licenses/` folder
with it, which also gives the required credits, and tell where the source
is). You can
always build and use any configuration yourself; only giving the `.wasm` to
others is restricted when that file says "not redistributable". How the
licenses fit together: [`LICENSING.md`](LICENSING.md); every component we
use and its license: [`THIRD-PARTY.md`](THIRD-PARTY.md).

This licensing work is a careful, good-faith best effort, but it may contain
mistakes: it is not legal advice. Have it reviewed before you publish a binary.

## Fidelity

The test suite renders a corpus of about 1 000 diagrams in every format with
the wasm and with the PlantUML 1.2026.6 CLI, and compares the bytes:
2580 of 2582 diagram/format pairs are identical. The others are inputs on
which PlantUML itself crashes: both sides draw the same crash panel, which
quotes the runtime's stack trace (JVM or wasm). Coverage per format: [`docs/coverage.md`](docs/coverage.md);
known limits: [`docs/divergences.md`](docs/divergences.md).

## Contributing

Each command builds what it needs first: the toolchain image, the wasm
(`WASM`, default `dist/full/plantuml.wasm`, built from
`configs/full.properties`) and the reference outputs of the real PlantUML
CLI (not committed: generated where missing or older than their source).

| command                                    | what it does                                                                                                             |
| ------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------ |
| `make test`                                | byte comparison of the corpus and the API cases                                                                          |
| `make formats`                             | the same for every diagram/format pair                                                                                   |
| `make test WASM=dist/<name>/plantuml.wasm` | the same measurements on another build (a build without some options shows, case by case, where it differs from the CLI) |
| `make gallery`                             | side-by-side PDFs (source, wasm, CLI) in `target/gallery/`                                                               |
| `make runtimes [ALL=1]`                    | the same wasm on wasmtime, wasmer, wasm3, Node and Typst (pinned versions) against the CLI; `ALL=1`: every corpus case   |
| `make refs FAM=<family> [FORMAT=png]`      | regenerates the references of one family                                                                                 |
| `make refs-all`                            | regenerates every reference                                                                                              |
| `make license-review ID=<id>`              | marks a third-party record reviewed after its upstream changed                                                           |
| `make shell`                               | a shell in the toolchain image                                                                                           |

How the project is built (Java to wasm with TeaVM, C libraries with
emscripten, patches applied to pinned upstream sources) and the rules every
change follows: [`ARCHITECTURE.md`](ARCHITECTURE.md). Directory map:

- `configs/`: build configurations;
- `src/`: our Java glue (entry point, bridges to the C modules, JDK shims);
- `patches/`: changes to upstream code, indexed in [patches/MANIFEST.md](patches/MANIFEST.md);
- `third-party/`: C libraries (Graphviz, FreeType, HarfBuzz, XeTeX, ...),
  fetched and checked by hash at build time;
- `build-tools/`: the build (all Java; entry point `Build.java`);
- `tests/`: the comparison harness and its corpus;
- `examples/`: host examples;
- `docs/`: coverage, formats, configuration, performance, known limits.
