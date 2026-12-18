# Output formats

Each format is a `feature.format.<name>` key of the configuration (SVG
alone by default) and a `format` value of `render` ([examples/ABI.md](../examples/ABI.md)). A
format left out is removed from the binary, and asking for it makes
`render` return 1 with a message.

Every format is byte-identical to the PlantUML 1.2026.6 CLI on the corpus,
except where the CLI itself fails (results: [`coverage.md`](coverage.md)).

| format      | `format` value                                            | what it is                                     |
| ----------- | --------------------------------------------------------- | ---------------------------------------------- |
| SVG         | `svg`                                                     | vector image, the reference format             |
| PNG         | `png`                                                     | raster image                                   |
| PDF         | `pdf`                                                     | vector document (OpenPDF)                      |
| LaTeX/TikZ  | `latex`, `latex-no-preamble`                              | TikZ source to `\input` in a LaTeX document    |
| EPS         | `eps`, `eps-text`                                         | PostScript, for print                          |
| ASCII art   | `atxt`                                                    | text                                           |
| Unicode art | `utxt`                                                    | text with box-drawing characters               |
| VDX         | `vdx`                                                     | Visio XML                                      |
| HTML5       | `html5`                                                   | HTML with a 2D `<canvas>` script (not a PNG)   |
| Braille     | `braille`                                                 | PNG of braille dots                            |
| XMI         | `xmi`, `xmi-argo`, `xmi-star`, `xmi-script`, `xmi-custom` | UML exchange XML (class and object diagrams)   |
| SCXML       | `scxml`                                                   | state machine XML (state diagrams)             |
| GraphML     | `graphml`                                                 | graph XML (component, deployment, use case)    |
| Base64      | `base64`                                                  | the PNG, base64-encoded (fails on the CLI too) |

## Where the CLI itself fails

Some diagram/format pairs have no reference because the CLI does not
produce them; they are not counted:

- XMI on anything but a pure class or object diagram: the CLI throws
  `UnsupportedOperationException`. `xmi-custom` has no provider in the
  PlantUML jar and fails on the CLI too. XMI of sequence diagrams uses ids
  that change between two CLI runs ([divergences.md](divergences.md)).
- HTML5: PlantUML's HTML5 drawer is incomplete; where the CLI throws
  `UnsupportedOperationException: UPath`, there is no reference.
- SCXML on a diagram that is not a state diagram: refused by the CLI and
  by the wasm.
- `base64`: the CLI throws `UnsupportedOperationException` (`BASE64`)
  from `createUGraphic`; the wasm returns 1 with that message.

GraphML has no CLI flag: its references come from PlantUML's API, through
the same exporter (`build-tools/GraphmlRefHarness.java`).

The CLI flags for HTML5 and braille are `--format html5` and `--braille`;
an unknown single-dash flag such as `-thtml5` silently falls back to PNG.

## How the harder formats are reproduced

- PNG: Java2D's raster pipeline is ported from the JDK: the Marlin
  rasterizer, glyphs from FreeType with the JDK's settings, the color
  quantizer and the PNG encoder, with the JDK's zlib compiled to wasm. Clip
  edges, image scaling and JPEG decoding follow the JDK too, and complex
  text (right-to-left scripts, combining marks) goes through the JDK's own
  bidi and HarfBuzz shaping chain. `tests/verify_*.java` compare the ported
  pieces with the real JDK.
- LaTeX/TikZ: The CLI measures text by running xelatex. The wasm never
  starts a process: plain text is measured by the HarfBuzz module
  (`TikzMetrics`, `HbBridge`), and `<latex>` formulas by an embedded XeTeX
  ([third-party/xetex/README.md](../third-party/xetex/README.md)), error messages included.
- PDF: the OpenPDF copy bundled in the PlantUML jar, with Type1 font
  widths from AFM files (`AfmDataGenerator`), the document id and dates
  pinned on both sides, raster images included. `PatchPdfStubs` removes
  OpenPDF paths no diagram reaches.
- EPS: text as glyph outlines, images through `colorimage`.
- VDX: text measured through sfntly, numbers printed with the JDK's
  `Double.toString` algorithm.
- Braille reuses the PNG pipeline, with the braille text measurement
  (`PatchBrailleStringBounder`).

Which code each format adds to the binary, and how a format left out is
removed: [`configurability.md`](configurability.md).
