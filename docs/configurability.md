# Configurability

A build configuration chooses what goes into the wasm. What it leaves out
is removed from the binary, not merely disabled: this document lists the
keys, explains how a key removes code, and shows the measurements that
prove it. Each build gives one wasm, `dist/<name>/plantuml.wasm`.

## A configuration

A `.properties` file (ready-made ones in `configs/`) that lists only what it
turns on. Every key it does not set takes its value from `pom.xml`
`<properties>`: off (`false`, or `none` for the lists). `pom.xml` also
explains each key. The build stops, with a suggestion, on an unknown key, a
non-boolean value for a boolean key, a key set twice, or a configuration
with no diagram type or no output format.

- `make config CONFIG=<file>` prints every key as the build reads it.
- `make list [themes|fonts|stdlib|locales]` prints the names the list keys accept,
  with license and authors.
- A `-Dfeature.x=...` argument to `build-tools/Build.java` wins over the
  file.

## The keys

| key                        | values                            | what it controls                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| -------------------------- | --------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `feature.factory.<type>`   | `true`, `false`                   | a diagram type: `sequence`, `activity`, `activitylegacy`, `state`, `class`, `object`, `component`, `deployment`, `usecase`, `er`, `archimate`, `mindmap`, `wbs`, `timing`, `nwdiag`, `salt`, `ebnf`, `regex`, `json`, `yaml`, `chart`, `gantt`, `board`, `bpm`, `git`, `files`, `hcl`, `dot` (Graphviz's own language, SVG only), `math` (`@startmath`, `@startlatex`), `ditaa`, `misc`                                                                                                                         |
| `feature.misc.<egg>`       | `true`, `false`                   | under `misc`, each easter egg: `apple2`, `charlie`, `dedication`, `egg`, `path`, `rip`, `sudoku` (`dedication` and `sudoku` are GPL-only, see [LICENSING.md](../LICENSING.md)). `misc` itself brings the information diagrams: help, license, donors, skin parameters, stdlib listing, sprite list, welcome, definition, crash, flow, packet, wire, emoji listing, colors, version, font list                                                                                                                   |
| `feature.crash.qrcode`     | `true`, `false`                   | the QR code of the crash panel (its upstream code is GPL-only; off, as in PlantUML's non-GPL editions)                                                                                                                                                                                                                                                                                                                                                                                                          |
| `feature.format.<name>`    | `true`, `false`                   | an output format: `svg`, `png`, `atxt`, `utxt`, `eps`, `latex`, `vdx`, `html5`, `braille`, `pdf`, `xmi`, `scxml`, `graphml` ([`formats.md`](formats.md))                                                                                                                                                                                                                                                                                                                                                        |
| `feature.fonts.default`    | families, font files, `none`      | embedded fonts: `dejavu-sans`, `dejavu-sans-mono`, `dejavu-serif`, `noto-emoji` (for `<font:Noto Emoji>`, a font the plantuml.com server has), or `.ttf`/`.otf` files of the project                                                                                                                                                                                                                                                                                                                            |
| `feature.locales`          | language codes, `all`, `none`     | the languages whose locale data, taken from the JDK the reference CLI runs on (`make list locales`), the wasm embeds: day and month names and date patterns (`%date`, gantt charts), number symbols and digits, time zone names, the week data, the word break data the final sigma rule of case mapping reads; a locale with a country takes the country's data when the JDK has some, its language's otherwise; `none` keeps the JDK's root data (`Tue`, `Mar`). Every build embeds the JDK's time zone rules |
| `feature.embed.themes`     | names, theme files, `all`, `none` | embedded themes                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| `feature.embed.stdlib`     | library names, `all`, `none`      | embedded standard library (`archimate,c4`...)                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| `feature.embed.images`     | `true`, `false`                   | `<img:...>` images (served from `resources`)                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| `feature.embed.emoji`      | `true`, `false`                   | emoji (`<:smile:>`)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| `feature.emoji.set`        | `twemoji`, `fluent`, `openmoji`   | which emoji set; `twemoji` (the default) is the CLI's, the others are fetched by `build-tools/FetchEmojiSet.java`                                                                                                                                                                                                                                                                                                                                                                                               |
| `feature.emoji.source`     | a directory                       | emoji SVGs from a directory instead                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| `feature.emoji.parser`     | `auto`, `sax`, `nano`             | the SVG parser for emoji: `auto` (default) uses sax for the sets that need it, nano for the CLI's twemoji ([patches/MANIFEST.md](../patches/MANIFEST.md), `emoji-sax-parser`)                                                                                                                                                                                                                                                                                                                                   |
| `feature.embed.openiconic` | `true`, `false`                   | OpenIconic icons (`<&icon>`)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| `feature.embed.i18n`       | `true`, `false`                   | PlantUML's translated labels                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| `feature.embed.charsets`   | `true`, `false`                   | every `-charset` (probed tables, OpenJDK decoders ported as is for the stateful ones); off, only the charsets of TeaVM's class library                                                                                                                                                                                                                                                                                                                                                                          |
| `feature.layout.smetana`   | `true`, `false`                   | `!pragma layout smetana` (PlantUML's Java port of dot), for the types laid out by Graphviz                                                                                                                                                                                                                                                                                                                                                                                                                      |

List keys take comma-separated names. An entry with a `/`, or ending in
`.ttf`, `.otf` or `.puml`, is a file of the project, path from the project
root; an unknown name stops the build with the available ones.

- Fonts: a font file is embedded (`build-tools/UserFontDataGenerator.java`)
  and applied to every render like the fonts a host passes, after them.
  `none` works when the host passes the DejaVu faces through `fonts`, with
  the same bytes (`examples/typst/lib.typ`).
- Themes: `themes/puml-theme-corp.puml` is the theme `corp`, served like a
  bundled one; a file named like a PlantUML theme is refused. `!theme X` for
  a theme left out reads the file the host passes as resource `X`;
  `%get_all_theme()` lists the embedded themes only. The build's
  `LICENSE.md` accounts for each embedded theme's license.

Each value is proven by a test case: every standard library (`stdlib-lib-*`
cases), the removal of the library and themes (`--stripped-embeds`), font
and theme files (`--user-files`); see [`coverage.md`](coverage.md).

Not a key: the TeaVM optimization level, a build option (`OPT`: `FULL` by
default, the fastest first render; `ADVANCED`, about 35% smaller; `SIMPLE`
for `make dev`, which keeps the function names; see
[`performance.md`](performance.md)).

## How a key removes code

The build turns the configuration into `BuildConfig`, a class of constants
(generated by `gen-build-config` in `pom.xml`). TeaVM folds those constants,
so the code behind an off key becomes unreachable, and TeaVM drops
unreachable code and data. Where a constant cannot do it alone, the build
rewrites PlantUML first:

- formats: `PatchFormatKeep` keeps only the enabled drivers in
  `ImageBuilder.createUGraphic`, and the XMI, SCXML and GraphML exporters
  are linked only when on;
- diagram types: `build-tools/StripPlantumlDriver.java` removes the
  factories that are off.

Graphviz has no key of its own: it follows the diagram types it lays out
(`state`, `class`, `object`, `component`, `deployment`, `usecase`, `er`,
`archimate`). With none of them on, `StripPlantumlDriver` leaves the layout
engine (`CucaDiagramFileMakerSvek`, `DotStringFactory`, `GraphvizRuntime`)
unreachable, the TeaVM output imports nothing from Graphviz, and
`build-tools/PostprocessDriver.java` merges the Graphviz module only when
that import exists. Graphviz cannot be left out while one of these types is
on: they have no other layout engine, except Smetana
(`feature.layout.smetana`).

## Proof

`build-tools/MeasureConfig.java` measures the TeaVM output before the
postprocess (the merge of the C modules and the final cleanup). That stage
is enough:

1. TeaVM has already removed the unreachable code and data; the postprocess
   only adds the C modules, which show up as imports.
2. The TeaVM output still names its classes (`meth_nsps_DotStringFactory`,
   `supertypeof_nsps_CucaDiagramFileMakerSvek`...) and lists its imports
   (`(import "graphviz" ...`). Counting the names of the classes that carry
   a feature (not the parsing commands, which are always linked, such as
   `CommandSpriteSvg`) shows whether it is there.

Reproduce: `mvn -o package -P<profile>`, then
`java build-tools/MeasureConfig.java`.

| configuration   | keys on                               | Graphviz imports | FreeType imports | svek/dot names | font data | drivers       |
| --------------- | ------------------------------------- | ---------------- | ---------------- | -------------- | --------- | ------------- |
| seq-atxt-nofont | sequence, atxt, no fonts              | 0                | 0                | 5 (a)          | 12 (b)    | txt 14, svg 0 |
| seq-svg-nofont  | sequence, svg, no fonts               | 0                | 8                | 7 (a)          | 14 (b)    | svg 67, txt 0 |
| seq-svg         | sequence, svg, DejaVu                 | 0                | 8                | 7 (a)          | 42        | svg 67        |
| mindmap-svg     | mindmap, svg, DejaVu                  | 0                | 8                | 7 (a)          | 42        | svg 67        |
| class-svg       | class, svg, DejaVu                    | 4                | 8                | 130            | 42        | svg 67        |
| full            | every type, smetana, every embed, svg | 4                | 8                | 135            | 42        | svg 67        |

(a) Without a Graphviz type, the remaining names are `DotPath` and
`UDotPathHand`, 2D path geometry, not the layout engine. (b) Without fonts,
the remaining names are the empty `FontMetricsEmbed` class, without the
font bytes, which appear (42) as soon as one family is on; fonts are the
largest single weight.

What each row shows:

- format: seq-atxt-nofont has the text driver and no SVG driver nor
  FreeType; seq-svg-nofont the opposite. The two drivers exclude each other.
- fonts: font data only with a font family (42 against 14).
- diagram type: mindmap-svg has 11 mindmap names and no sequence;
  seq-svg 23 sequence names and no mindmap.
- Graphviz: imported (4) and present (130 names) only with class.
- embeds: all off in the five small configurations (no data); full turns
  them on (OpenIconic 4, stdlib and sprites 13, JPEG imports 4).
