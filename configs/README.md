# configs/ - ready-made build configurations

There is no default build. A build takes the path of a configuration:

    make build CONFIG=configs/full-redistributable.properties

and writes `dist/<file name>/plantuml.wasm` plus `dist/<file name>/licenses/`
(what that binary contains license-wise, see [`LICENSING.md`](../LICENSING.md)).
`make build` without `CONFIG` prints the usage and this list.

## How a configuration works

- It lists only the axes it turns on (`key=value`); every other axis is
  off: `false`, fonts `none`. Those off values are the axis list itself,
  `pom.xml` `<properties>`.
- An unknown key fails the build with a suggestion (`did you mean ...?`), as
  does a boolean that is not `true`/`false`, a key set twice, or a
  configuration with no diagram family or no output format.
- `make config CONFIG=<file>` prints every axis as the build resolves it.
- To make your own: copy one of these files anywhere in the repository, edit
  it, and pass its path. Axis reference:
  [`docs/configurability.md`](../docs/configurability.md).

| file                              | use                                                                    | redistributable                           |
| --------------------------------- | ---------------------------------------------------------------------- | ----------------------------------------- |
| `full.properties`                 | everything the CLI has; the build `make test` measures                 | no: GPL-only parts next to Graphviz (EPL) |
| `full-redistributable.properties` | `full` without the crash-panel QR and the dedication/sudoku eggs       | yes                                       |
| `uml-classics-svg.properties`     | the 8 classic UML families, SVG (Graphviz merged automatically)        | yes                                       |
| `sequence-png.properties`         | sequence, SVG + PNG (byte-exact raster pipeline)                       | yes                                       |
| `gantt-only.properties`           | gantt alone (home-grown layout, no Graphviz)                           | yes                                       |
| `zero-embed-sequence.properties`  | the lightest: no embedded fonts, stdlib nor themes; fonts at call time | yes                                       |

"Redistributable" means no license clash; the generated `licenses/LICENSE.md` lists
the obligations (texts to ship, credits, source offers) and any component
whose license could not be established (the embedded stdlib has a few).
