# Coverage

What the test suite compares with the PlantUML 1.2026.6 CLI, and the
results. An output counts as identical when its bytes equal the CLI's, with
no normalization; what this requires and the few known gaps are in
[`divergences.md`](divergences.md).

## Results

Measured on `configs/full.properties`:

| command               | what it compares                                                               | identical                |
| --------------------- | ------------------------------------------------------------------------------ | ------------------------ |
| `make test`           | the corpus in SVG, plus the API, CLI-argument, stack, locale and license cases | 3587/3588                |
| `make formats`        | every diagram/format pair of the corpus that has a CLI reference               | 2580/2582                |
| `make runtimes ALL=1` | every pair with a reference, on each of 5 WebAssembly engines                  | 3587/3590 on each engine |

Every gap is one of the three inputs on which PlantUML itself crashes
([`divergences.md`](divergences.md#crash-parities)).

## The corpus

About 1000 diagrams under `tests/corpus/`, in families:

- one per diagram type (sequence, class, gantt, state, math, ditaa...);
- syntax that crosses diagram types (creole, links, skin parameters,
  styles, complex scripts, sprites, shadows, gradients...);
- `fonts`, which uses every embedded face, so a face silently replaced by
  another shows as a difference;
- `env-info`, the information diagrams that do not report the runtime.

`tests/refs.matrix` lists the formats each family is compared in. The CLI's
outputs (`tests/refs/`) are not committed: the `make` commands generate the
missing ones. Images the corpus loads from plantuml.com are served from
`tests/assets/std/`; `make check-assets` reports when the online originals
change.

Every diagram type PlantUML registers is covered, ditaa, jcckit charts and
the easter eggs included.

`make test` in SVG, per family (`math`, `ditaa`, `shadowing`,
`gradient-smoke`, `clip-smoke` and `coverage-sweep` are measured by
`make formats`; per format, see [`formats.md`](formats.md)):

| family          | identical | family     | identical |
| --------------- | --------- | ---------- | --------- |
| activity-beta   | 79/79     | mindmap    | 27/27     |
| activity-legacy | 13/13     | nwdiag     | 39/39     |
| archimate       | 11/11     | object     | 15/15     |
| chart           | 32/32     | regex      | 22/22     |
| class           | 99/99     | salt       | 40/40     |
| component       | 36/36     | sequence   | 95/95     |
| creole          | 49/49     | skinparam  | 12/12     |
| deployment      | 52/52     | state      | 40/40     |
| ebnf            | 23/23     | style      | 17/17     |
| emoji_smoke     | 9/9       | svg-sprite | 5/5       |
| env-info        | 1/1       | timing     | 47/47     |
| er              | 12/12     | unicode    | 17/17     |
| fonts           | 4/4       | use-case   | 27/27     |
| gantt           | 103/103   | wbs        | 19/19     |
| json            | 24/25     | yaml       | 9/9       |
| link            | 29/29     |            |           |

## WebAssembly engines

`make runtimes` runs the same wasm on every engine the toolchain image pins
(`Dockerfile`) and compares each output with the CLI's and with wasmtime's.
It also checks three module failures (unknown format, refused CLI action
flag, malformed argument), which must return 1 with their message. The
native hosts and Node render many requests on one instance, failures first,
so reusing an instance after a failure is tested too.

`make runtimes ALL=1` takes every pair with a reference (3590):

| engine   | version                  | identical to the CLI | identical to wasmtime | failures returning 1 |
| -------- | ------------------------ | -------------------- | --------------------- | -------------------- |
| wasmtime | 43.0.1 (C API)           | 3587/3590            | 3590/3590             | 3/3                  |
| wasmer   | 7.5.0 (C API)            | 3587/3590            | 3590/3590             | 3/3                  |
| wasm3    | 0.9.1-beta.1             | 3587/3590            | 3590/3590             | 3/3                  |
| Node     | 26.13.1 (V8 14.6.202.34) | 3587/3590            | 3590/3590             | 3/3                  |
| Typst    | 0.15.1 (wasmi 1.0.9)     | 3587/3590            | 3590/3590             | 3/3                  |

Without `ALL=1`, a quick check: one diagram per subsystem (Graphviz,
FreeType, HarfBuzz, JLaTeXMath, XeTeX, the PNG and PDF drivers).

## Beyond the corpus

A `.puml` file cannot exercise what the host passes at render time. These
cases render a small diagram with the CLI and with the wasm, and compare:

| cases                             | what they cover                                                                                                                                                                                                                                                                                                                                                                                                          |
| --------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `tests/ApiByteCases.java` (192)   | the `render` arguments: locale, resources (`!include`, `!includesub`, `%load_json`, `%file_exists`, `%filedate`, images), themes, random seeds, fonts (OpenType-CFF in PNG at a scale, EPS and circled letters; glyphs over 100 px; listed by `listfonts`, in SVG and PNG); every standard library (one real entry per library, aliases included); a smoke case per diagram type; the crash panel; the raster size limit |
| `tests/CliArgsCases.java` (82)    | the `cli` and `env` arguments: flags, precedences, charsets, isolation between renders, and the refusals that must return 1                                                                                                                                                                                                                                                                                              |
| `tests/StackStressCases.java` (6) | deep sources within the wasmi stack ([`divergences.md`](divergences.md#the-wasmi-stack))                                                                                                                                                                                                                                                                                                                                 |
| `tests/LocaleCases.java` (2209)   | the JDK's date, number, time zone and case formatting the ported classes give (Japanese and Buddhist calendars included), section by section, in each of the 276 locales of `feature.locales=all`, against the JVM of the reference CLI                                                                                                                                                                                  |
| `tests/LicenseCases.java` (91)    | the license report, the configuration checks, the third-party records, the provenance checks (downloaded trees, OpenJDK code kept in files under its license)                                                                                                                                                                                                                                                            |

`ApiByteCases` also has modes for builds with options off:

| mode                 | build                                    | proves                                                                                                                              |
| -------------------- | ---------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| `--zero-font-corpus` | `feature.fonts.default=none`             | the sequence corpus is identical with the fonts passed at render time                                                               |
| `--stripped-embeds`  | `configs/zero-embed-sequence.properties` | the standard library and themes are really absent; a theme passed as a resource renders like the CLI's; a format left out returns 1 |
| `--user-files`       | `tests/configs/user-files.properties`    | font and theme files embedded by a configuration render like the CLI given the same files                                           |

The TeX formula engine is also fuzzed against the container's xelatex
(`tests/TexMathFuzz.java`): measurements and error messages agree.

## Commands

| command                                           | what it does                                                  |
| ------------------------------------------------- | ------------------------------------------------------------- |
| `make test`                                       | `MeasureAll`: the corpus in SVG and the five case files above |
| `make formats`                                    | `MeasureFormats`: every family/format pair                    |
| `make runtimes [ALL=1]`                           | `RuntimeCases`: the engines                                   |
| `make api`, `make cli-args`, `make locales`       | one case file alone                                           |
| `make gallery`                                    | side-by-side PDFs in `target/gallery/`                        |
| `[FORMAT=png] java tests/GenOurs.java <family>`   | renders one family with the wasm                              |
| `java tests/Compare.java <family> [--format=png]` | compares it with the CLI's                                    |
| `java tests/MeasureAll.java --junit-xml out.xml`  | `make test` with a JUnit report                               |
| `java tests/ApiByteCases.java <mode>`             | a mode of the table above                                     |
| `java tests/TexMathFuzz.java [count] [seed]`      | the TeX fuzz                                                  |

The `java` lines run in the toolchain image (`make shell`).
