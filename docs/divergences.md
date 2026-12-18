# Known limits

Where the `full` build and the PlantUML 1.2026.6 CLI do not give the same
bytes, and the constraints worth knowing. The measurements are in
[`coverage.md`](coverage.md).

## What "byte-identical" means here

The harness compares raw bytes (`tests/Compare.java`): nothing is
decompressed, reordered or rounded first. A PNG matches down to its
compressed stream, because the wasm uses OpenJDK's own zlib, same version
and parameters as the CLI.

That works because nothing outside the source decides the output. Both
sides run with:

- the same date, time zone, locale, fonts and Graphviz build
  (`tests/GenRefs.java`);
- the same random seeds, and the same patches that make PlantUML
  deterministic (clock, random numbers, map iteration order, PDF ids and
  dates), applied to the reference CLI and to the wasm. `GenRefs` refuses to
  run if a patch applied to the CLI is missing on the wasm side.

Only one comparison masks anything: the `crash-parity` API case ignores the
runtime block and stack frames of a crash panel (below).

## Crash parities

On three entries PlantUML itself crashes, on both sides, and both draw the
"PlantUML has crashed" panel. The panel quotes the runtime and its stack
frames (JVM or wasm), which is the only difference:

| entry      | format | why PlantUML crashes                                                                                                                                                                           |
| ---------- | ------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `math-009` | LaTeX  | an invalid `<latex>` formula. The TeX error message in the panel is identical: the embedded XeTeX reproduces the CLI's xelatex ([third-party/xetex/README.md](../third-party/xetex/README.md)) |
| `salt-025` | LaTeX  | upstream throws `UnsupportedOperationException` (`UPixel` in `UGraphicTikz`)                                                                                                                   |
| `json-012` | SVG    | the CLI's XML serializer rejects U+0008, which XML 1.0 forbids. Ours rejects the same characters, so the panel appears on both sides with the same error line, never invalid XML               |

We do not imitate the JVM's stack frames.

## Not measurable by nature

- Sequence-diagram XMI ids come from upstream `identityHashCode`: they
  change between two runs of the CLI itself, so they are not compared.
- On a runaway TeX argument (an unclosed `\text{`, for example), the CLI
  waits forever on its xelatex pipe (`-timeout` does not cover that read).
  The wasm returns the crash panel with the same error message instead. A
  differential fuzz keeps both sides aligned on every input that ends.

## Builds with options turned off

A configuration that leaves something out differs from the CLI exactly
where that something is used. `make test WASM=dist/<name>/plantuml.wasm`
shows the gaps case by case.

| left out                                         | what happens instead                                                                        |
| ------------------------------------------------ | ------------------------------------------------------------------------------------------- |
| a diagram type (`feature.factory.*`)             | PlantUML's "diagram not supported" panel                                                    |
| an output format (`feature.format.*`)            | `render` returns 1 with a message naming the key to turn on                                 |
| `feature.crash.qrcode`                           | the crash panel without its QR code                                                         |
| `feature.misc.sudoku`, `feature.misc.dedication` | the "Welcome to PlantUML" panel                                                             |
| a theme of `feature.embed.themes`                | `!theme X` needs the host to pass the file; `%get_all_theme()` lists the embedded ones only |
| a library of `feature.embed.stdlib`              | `!include <lib/...>` needs the host to pass the file                                        |
| fonts (`feature.fonts.default`)                  | text is measured with the fonts the host passes                                             |
| `feature.embed.charsets`                         | a `-charset` other than UTF-8, UTF-16, ISO-8859-1 or US-ASCII is refused                    |
| `feature.embed.i18n`                             | raw tokens instead of PlantUML's translated labels (regex `\d` instead of "digit")          |
| a language of `feature.locales`                  | dates and numbers in that language use the JDK's root data (`Tue`, `Mar`)                   |

`configs/full-redistributable.properties` leaves out the QR code and the two
GPL-only easter eggs: the API cases that use those parts differ, the others
match.

## The wasmi stack

wasmi, Typst's engine, runs the module with its default limits, which Typst
keeps: 1000 nested calls and a 1 MB value stack
([wasmi `engine/limits/stack.rs`](https://github.com/wasmi-labs/wasmi/blob/v1.0.9/crates/wasmi/src/engine/limits/stack.rs)),
far less than a JVM thread. `tests/StackStressCases.java` measures, for
each kind of deeply nested source, where rendering stops working, and
`make test` checks that a safe depth stays identical to the CLI. Measured
with Typst 0.15.1 (wasmi 1.0.9):

| nesting               | safe depth (checked) | where it breaks          |
| --------------------- | -------------------- | ------------------------ |
| sequence messages     | 1500                 | beyond 12000 (not found) |
| creole `**//`         | 60                   | between 85 and 90        |
| `alt` groups          | 100                  | between 400 and 500      |
| JSON                  | 200                  | between 400 and 500      |
| activity `if`/`endif` | 75                   | between 130 and 140      |
| preprocessor `!if`    | 300                  | beyond 5000 (not found)  |

The CLI goes deeper: this is a limit of the platform, not a difference in
behavior. For the same reason, scans over a whole source use RE2/J rather
than `java.util.regex`, whose TeaVM version recurses once per character.

## To check at the next PlantUML upgrade

Upstream behaviors we reproduce today that upstream may change:

- the emoji renderer uses the nano SVG parser even on the CLI; if upstream
  starts honoring the sax pragma there, our default must follow;
- `!import` does nothing upstream ("Nothing right now" in
  `PathSystem.addImportFile`); we reproduce that (silent success on an
  existing archive);
- the CLI's `--format eps` maps to `LATEX_DETERMINISTIC` (an upstream
  collision, pinned by a cli-args case).
