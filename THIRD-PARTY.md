# Third-party components

Every third-party component a wasm of this repository can contain, with its
license: the single record of what we use. The build reads it
(`build-tools/LicenseReport.java` writes each binary's
`licenses/LICENSE.md` from it) and checks it against the repository at every
build (`build-tools/ThirdParty.java`, see "Third-party components" in
[`ARCHITECTURE.md`](ARCHITECTURE.md)): a pin of the repository no record
claims, a pin that changed since its record was reviewed, a version its pins
do not fix, or a license text no record cites refuses the build. How the
licenses fit together: [`LICENSING.md`](LICENSING.md); the license texts:
[`licenses/`](licenses/).

## Licenses

`kind`: `permissive` (keep notices), `exception` (copyleft with a linking
exception: does not extend to the rest of the binary), `library` (LGPL:
the library stays LGPL, relinking must remain possible), `file` (file-scoped
copyleft), `strong` (the whole distributed binary must take this license),
`unknown` (no license established). `gpl3`: can code under this license be
part of a GPL-3.0 binary (FSF license list,
https://www.gnu.org/licenses/license-list.html). `Link`: where to read the license online (the report
lists it; the texts in `licenses/` are what a redistributor ships).

| License                          | kind       | gpl3 | Note                                                      | Link                                                    |
| -------------------------------- | ---------- | ---- | --------------------------------------------------------- | ------------------------------------------------------- |
| Apache-2.0                       | permissive | yes  |                                                           | https://spdx.org/licenses/Apache-2.0.html               |
| MIT                              | permissive | yes  |                                                           | https://spdx.org/licenses/MIT.html                      |
| BSD-3-Clause                     | permissive | yes  |                                                           | https://spdx.org/licenses/BSD-3-Clause.html             |
| Zlib                             | permissive | yes  |                                                           | https://spdx.org/licenses/Zlib.html                     |
| FTL                              | permissive | yes  | credit line required                                      | https://spdx.org/licenses/FTL.html                      |
| IJG                              | permissive | yes  | credit line required                                      | https://spdx.org/licenses/IJG.html                      |
| fdlibm                           | permissive | yes  | keep the notice                                           | https://www.netlib.org/fdlibm/                          |
| W3C                              | permissive | yes  |                                                           | https://spdx.org/licenses/W3C.html                      |
| Unicode-3.0                      | permissive | yes  |                                                           | https://spdx.org/licenses/Unicode-3.0.html              |
| Libpng                           | permissive | yes  |                                                           | https://spdx.org/licenses/Libpng.html                   |
| Knuth                            | permissive | yes  | rename on modification                                    | https://spdx.org/licenses/Knuth-CTAN.html               |
| Adobe-AFM                        | permissive | yes  | ship the notice with the AFM files                        | https://spdx.org/licenses/APAFML.html                   |
| Bitstream-Vera                   | permissive | yes  | font: do not sell alone, rename on modification           | https://spdx.org/licenses/Bitstream-Vera.html           |
| OFL-1.1                          | permissive | yes  | font: FSF-incompatible as software, fine for fonts        | https://spdx.org/licenses/OFL-1.1.html                  |
| GFL                              | permissive | yes  | font (GUST Font License, LPPL-based)                      | https://www.gust.org.pl/projects/e-foundry/licenses     |
| LPPL-1.3c                        | permissive | no   | FSF: modified versions must point to the original         | https://spdx.org/licenses/LPPL-1.3c.html                |
| CC-BY-4.0                        | permissive | yes  | attribution                                               | https://spdx.org/licenses/CC-BY-4.0.html                |
| CC-BY-SA-4.0                     | permissive | yes  | attribution, share-alike (one-way GPLv3)                  | https://spdx.org/licenses/CC-BY-SA-4.0.html             |
| CC-BY-SA                         | permissive | no   | version not stated upstream                               | https://creativecommons.org/licenses/by-sa/4.0/         |
| CC-BY-ND-2.0                     | permissive | no   | attribution, no derivatives                               | https://spdx.org/licenses/CC-BY-ND-2.0.html             |
| Pictogrammers                    | permissive | yes  |                                                           | https://pictogrammers.com/docs/general/license/         |
| Apache-2.0-WITH-LLVM-exception   | permissive | yes  | the LLVM exception waives the attribution of binary forms | https://spdx.org/licenses/LLVM-exception.html           |
| NCSA                             | permissive | yes  |                                                           | https://spdx.org/licenses/NCSA.html                     |
| CC0-1.0                          | permissive | yes  | public domain dedication                                  | https://spdx.org/licenses/CC0-1.0.html                  |
| GPL-2.0-with-classpath-exception | exception  | yes  |                                                           | https://openjdk.org/legal/gplv2+ce.html                 |
| GPL-2.0-with-linking-exception   | exception  | yes  |                                                           | https://www.gnu.org/licenses/old-licenses/gpl-2.0.html  |
| LGPL-2.1                         | library    | yes  |                                                           | https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html |
| LGPL-3.0                         | library    | yes  |                                                           | https://www.gnu.org/licenses/lgpl-3.0.html              |
| MPL-2.0                          | file       | yes  | GPL compatibility through its secondary-license clause    | https://spdx.org/licenses/MPL-2.0.html                  |
| EPL-1.0                          | file       | no   | FSF: weak copyleft and choice-of-law clause               | https://spdx.org/licenses/EPL-1.0.html                  |
| GPL-3.0                          | strong     | yes  |                                                           | https://www.gnu.org/licenses/gpl-3.0.html               |
| NONE                             | unknown    | no   | no license file or statement upstream                     | -                                                       |

## Components

Each entry is `### \`id\`: title` followed by fields (a value continues on
lines indented by two spaces):

- `license`: one or more ids of the table above, all apply;
- `nature`: `code` (linked with the rest of the binary) or `data` (embedded
  as separate files, an aggregation that does not make the binary a
  derivative of it);
- `present`: when the binary contains it: alternatives separated by `|`,
  conditions joined by `&`; `always`, `module <C module>`, `res <resource
  module>`, `java <class>` (a linked TeaVM function of that class), `stdlib
  <library>`, `theme <name>`, `locale <language>` (named by
  `feature.locales`, or `all`), `config <key>=<value>`;
- `contains`: the resource modules it brings besides those of `present`
  (every module of a binary must be claimed by some record);
- `copyright`, `texts` (files of `licenses/` to ship);
- `pins`: what of the repository fixes its content (a `third-party/<dir>`,
  a `patches/upstream/<origin>`, `maven/<group>:<artifact>`,
  `image/<name>` of the Dockerfile, a `build-tools/Fetch*.java`,
  `file/<path>`, or `builder`); `ThirdParty --check` names any pin no
  record claims;
- `reviewed`: the stamp `make license-review ID=<id>` writes after the
  record was checked against what its pins fix; a pin that changes
  invalidates it and refuses the build until someone reviews again;
- `version` (checked against the pins), `source`, `use`, `notes`: what it
  is, where it comes from, what it does in the wasm;
- `duty`: obligations beyond keeping notices (the report groups a duty
  containing `offer the corresponding source` under "source code" and one
  starting with `credit` under "credit lines"); `remove`: keys that drop it.

### `plantuml`: PlantUML
- license: Apache-2.0
- nature: code
- present: always
- copyright: (C) Copyright 2009-2024, Arnaud Roques
- texts: Apache-2.0.txt
- duty: used under its Apache-2.0 terms (PlantUML is multi-licensed; its GPL-only files are the separate parts plantuml-qr, plantuml-sudoku and javavp8decoder)
- version: 1.2026.6
- source: https://plantuml.com, https://github.com/plantuml/plantuml
- pins: maven/net.sourceforge.plantuml:plantuml,
  patches/upstream/plantuml-v1.2026.6
- contains: res LogoData, res VersionImagesData, res DedicationData, res
  StdlibData, res ThemeData
- use: the diagram engine itself: the upstream jar from Maven Central,
  tree-shaken to the configured diagram types and formats, plus the classes
  materialized at build time under `net/sourceforge/plantuml/` (pinned origin
  and diff in `patches/upstream/plantuml-v1.2026.6/`, traced in
  [patches/MANIFEST.md](patches/MANIFEST.md)). Its logo, version images and dedication pictures
  are embedded data of the jar; the standard library and themes are recorded
  per library and per theme below.
- notes: The materialized overlays are derivative works of PlantUML, kept
  minimal; they come from the upstream GitHub tree, whose files carry the
  GPL-edition header, and the Apache-2.0 election applies to them except for
  the GPL-only files (`plantuml-qr`, `plantuml-sudoku`, `javavp8decoder`,
  `jcckit`). PlantUML's ASL distribution is the *IGY* ("Install GraphViz by
  Yourself") one: upstream Apache PlantUML does not bundle Graphviz; here
  Graphviz is a separate EPL component (`graphviz`).
- reviewed: a05344634ae8

### `plantuml-qr`: PlantUML crash-panel QR (flashcode/FlashCodeUtilsZxing)
- license: GPL-3.0
- nature: code
- present: java net.sourceforge.plantuml.flashcode.FlashCodeUtilsZxing
- copyright: (C) Copyright 2009-2024, Arnaud Roques
- texts: GPL-3.0.txt
- duty: GPL-only upstream (absent from plantuml-asl)
- remove: feature.crash.qrcode=false
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the QR code ("flashcode") of the diagram source on the panel PlantUML
  draws when it crashes, with `feature.crash.qrcode`. Upstream marks the file
  GPL-only (`::remove ... when __ASL__`), absent from `plantuml-asl`; without
  it the crash panel has no QR, as in upstream's non-GPL editions
  (`FlashCodeFactory` falls back to `FlashCodeUtilsNone`).
- notes: A binary containing any GPL-only component (`plantuml-qr`,
  `plantuml-sudoku`, `javavp8decoder`) is a work based on GPLv3 code,
  distributable only under GPLv3 as a whole. Apache-2.0, MPL-2.0, LGPL,
  OpenJDK's GPLv2 with Classpath Exception and JLaTeXMath (linking exception)
  are compatible with that; Graphviz and Smetana (EPL-1.0) are not.
  `configs/full.properties` contains both sides (it is the test reference,
  not redistributable); the other ready-made configurations leave the
  GPL-only components out.
- reviewed: 21e52ffefdcc

### `plantuml-sudoku`: PlantUML sudoku egg (sudoku/*)
- license: GPL-3.0
- nature: code
- present: java net.sourceforge.plantuml.sudoku.GraphicsSudoku
- copyright: (C) Copyright 2009-2024, Arnaud Roques
- texts: GPL-3.0.txt
- duty: GPL-only upstream (absent from plantuml-asl)
- remove: feature.misc.sudoku=false
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the sudoku easter egg (`sudoku/*`), with `feature.misc.sudoku`.
  GPL-only upstream, absent from `plantuml-asl`.
- reviewed: 21e52ffefdcc

### `javavp8decoder`: javavp8decoder WebP decoder (webp/*, dedication egg)
- license: GPL-3.0
- nature: code
- present: java net.sourceforge.plantuml.webp.VP8Decoder
- copyright: javavp8decoder authors
- texts: GPL-3.0.txt
- duty: GPL-only upstream (absent from plantuml-asl)
- remove: feature.misc.dedication=false
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the WebP decoder (`webp/*`) of the dedication easter egg, with
  `feature.misc.dedication`. GPL-only upstream, absent from `plantuml-asl`.
- reviewed: 21e52ffefdcc

### `jcckit`: JCCKit chart library and its PlantUML wrapper
- license: GPL-3.0, LGPL-2.1
- nature: code
- present: java jcckit.GraphicsPlotCanvas | java net.sourceforge.plantuml.jcckit.PSystemJcckit
- copyright: (C) 2003-2004 Franz-Josef Elmer; (C) Copyright 2009-2024, Arnaud Roques
- texts: GPL-3.0.txt, LGPL-2.1.txt
- duty: never linked today (upstream comments out its factory); listed so a future upstream change cannot slip in unnoticed
- pins: maven/net.sourceforge.plantuml:plantuml
- use: never linked: the jar carries the GPL-only `jcckit` wrapper and the
  JCCKit library (LGPL-2.1+), but upstream comments out
  `PSystemJcckitFactory` in `PSystemBuilder`, so TeaVM never links them.
  Recorded so that an upstream change linking them is reported.
- reviewed: 21e52ffefdcc

### `zxing`: ZXing (PlantUML's zext fork)
- license: Apache-2.0
- nature: code
- present: java zext.plantuml.com.google.zxing.qrcode.QRCodeWriter
- copyright: Copyright 2007-2008 ZXing authors
- texts: Apache-2.0.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: QR code encoding for the crash panel (`feature.crash.qrcode`): the
  jar's `zext.plantuml.com.google.zxing` fork, re-packaged by PlantUML
  upstream with its headers. Its PlantUML caller is GPL-only (`plantuml-qr`).
- reviewed: 21e52ffefdcc

### `teavm`: TeaVM runtime and class library
- license: Apache-2.0
- nature: code
- present: always
- copyright: Alexey Andreev and TeaVM contributors
- texts: Apache-2.0.txt
- version: 0.13.1
- source: https://teavm.org, https://github.com/konsoletyper/teavm
- pins: image/teavm, maven/org.teavm:teavm-classlib
- use: the Java-to-WebAssembly compiler and the runtime/class library it
  emits into every wasm, built in the image from the pinned tag with
  `patches/teavm/` applied (WASI support and the fixes documented in
  [patches/teavm/README.md](patches/teavm/README.md)).
- reviewed: c6b1dc748f7b

### `jdk-locale-data`: the JDK's locale data (CLDR-derived)
- license: Unicode-3.0, GPL-2.0-with-classpath-exception
- nature: data
- present: java org.plantumlwasm.embed.JdkLocaleData
- contains: res JdkLocaleData
- copyright: Copyright 1991-2025 Unicode, Inc.; Copyright (c) Oracle and/or its affiliates
- texts: Unicode-v3.txt, GPL-2.0.txt, Classpath-exception-2.0.txt
- source: the jdk.localedata and java.base resources of the JDK in the
  toolchain image (generated by the JDK build from the Unicode CLDR),
  https://cldr.unicode.org
- pins: image/eclipse-temurin:25.0.5_8-jdk
- use: what the JDK's java.text classes read for each locale of
  `feature.locales` (decimal format symbols, number and date-time patterns,
  date format symbols, calendar names, time zone names, week data, the word
  break iterator rules and, for Thai, the word dictionary of
  `thai-dictionary`) and the time zone rules (`lib/tzdb.dat`), taken from
  that JDK by `build-tools/JdkLocaleDataGenerator.java` and read by the
  ported java.text, java.util calendar and java.util.Formatter classes, so
  the wasm formats dates, numbers and `String.format` as the CLI does in
  every locale.
- notes: The CLDR-derived data is Unicode's; the root data of the JRE
  provider and the compiled word break rules come from Oracle's GPLv2 with
  the Classpath Exception sources of `java.base` (`sun.text.resources`).
  The JDK build compiles `tzdb.dat` from the IANA time zone database, which
  is in the public domain.
- reviewed: 8ebbbb4540ae

### `thai-dictionary`: the JDK's Thai word dictionary
- license: MIT
- nature: data
- present: locale th
- copyright: Copyright (C) 1982 The Royal Institute, Thai Royal Government; Copyright (C) 1998 National Electronics and Computer Technology Center, National Science and Technology Development Agency, Ministry of Science Technology and Environment, Thai Royal Government
- texts: MIT.txt
- source: the JDK in the toolchain image (`legal/jdk.localedata/thaidict.md`)
- pins: image/eclipse-temurin:25.0.5_8-jdk
- use: the dictionary the JDK's word `BreakIterator` reads for Thai, in the
  locale data (`JdkLocaleData`) when `feature.locales` includes `th`.
- reviewed: 8ebbbb4540ae
### `fdlibm`: fdlibm (TeaVM Math port)
- license: fdlibm
- nature: code
- present: always
- copyright: Copyright (C) 1993 by Sun Microsystems, Inc. All rights reserved.
- texts: fdlibm.txt
- source: https://www.netlib.org/fdlibm/
- pins: image/teavm
- use: the fdlibm functions of the TeaVM patch (`TFdLibm`, called by
  `TMath`), so `Math` matches the JDK's `StrictMath`: some translated from
  the fdlibm C sources (`k_sin.c`, `k_cos.c`, `e_rem_pio2.c`, `e_acos.c`,
  `s_atan.c`, `e_exp.c`, `e_log.c`, `e_atan2.c`), the others from the JDK's
  Java translation (`openjdk`). The notice is preserved in
  `licenses/fdlibm.txt` and in `TFdLibm`.
- reviewed: b9529aa4785f

### `openjdk`: OpenJDK class ports (number formatting, calendars, geometry, Marlin, fonts, XML, bidi, charsets)
- license: GPL-2.0-with-classpath-exception
- nature: code
- present: always
- copyright: Copyright (c) Oracle and/or its affiliates; Copyright (c) 2024, Alibaba Group Holding Limited
- texts: GPL-2.0.txt, Classpath-exception-2.0.txt
- duty: offer the corresponding source (the OpenJDK tags its `pins` name)
- source: https://github.com/openjdk/jdk, https://github.com/openjdk/jdk25u
- pins: patches/upstream/openjdk-jdk25u-jdk-25.0.5-ga,
  third-party/jdk-charsets, image/teavm, image/eclipse-temurin:25.0.5_8-jdk
- contains: res CharsetData
- use: JDK runtime classes TeaVM does not provide, ported or shadowed so the
  wasm renders like the CLI: `java.awt` / `java.awt.geom` geometry and
  rendering, the Marlin renderer (`sun.java2d.marlin.*`) of the raster
  pipeline, the `sun.font.*` / `FontDesignMetrics` font metrics,
  `javax.xml.*` (JAXP) and `org.xml.sax.*`, the date and number formatting
  of `java.text` (`SimpleDateFormat`, `DateFormat`, `DecimalFormat`,
  `NumberFormat` and their symbols), the calendars and time zones of
  `java.util` (`Calendar`, `GregorianCalendar`, `JapaneseImperialCalendar`,
  `TimeZone`, `SimpleTimeZone`, with `sun.util.calendar` and
  `sun.util.BuddhistCalendar`), `java.util.Formatter` and the decimal
  conversions of `jdk.internal.math` behind them, the word `BreakIterator`
  (`sun.text.RuleBasedBreakIterator` and its dictionary variant) and, in
  the TeaVM patch, the `String` case mapping (`StringUTF16` and
  `ConditionalSpecialCasing`), `java.util.Random`, the week dates of
  TeaVM's own `GregorianCalendar`, `Character.UnicodeBlock`, the PNG writer
  (`PNGImageWriter`, `RowFilter`), the `jdk.internal.icu` bidi
  chain, charset decoders, and the Schubfach shortest double/float to decimal
  algorithm (`RyuDouble` in the TeaVM patch). The charset tables
  (`res_CharsetData`, `feature.embed.charsets`) are probed from the image's
  JDK 25 decoders, and the stateful charset tables are generated by the JDK's
  own charsetmapping tool (`third-party/jdk-charsets`).
- notes: Every file holding OpenJDK code, whole or in part, ported or
  transposed from C, is a file of its own under the upstream terms: Oracle's
  copyright and GPLv2 with the Classpath Exception header, and an
  `UPSTREAM:` line naming the upstream files. They are the ports of
  `patches/upstream/openjdk-*` (exact file list and pristine sha256 in
  `files.list`), the files of `src/` and the C shims that carry that header
  (`ProvenanceGate` refuses an `UPSTREAM: openjdk` pin without it), and the
  classes the TeaVM patch adds (`TStringUTF16`, `TConditionalSpecialCasing`,
  `TFdLibm`, `TGregorianWeekDates`, `TRandom`, `RyuDouble`, the
  `java.awt` stubs). No OpenJDK code sits in a file under another license:
  TeaVM's own classes, under Apache-2.0, only call these ones, which the
  Classpath Exception allows (linking with independent modules). These files
  are not relicensed. SAX core is public domain; the OpenJDK packaging wraps
  it in the GPL+CE header. The port of `java.time.ZoneId` keeps its short
  zone ids alone, with the notice of the ThreeTen project that accompanies
  that file in OpenJDK, which distributes it under GPLv2.
- reviewed: 829e1145f7d9

### `w3c-dom`: W3C DOM interfaces
- license: W3C
- nature: code
- present: java org.w3c.dom.Node
- copyright: Copyright (c) 2000-2004 World Wide Web Consortium (MIT, ERCIM, Keio, Beihang)
- texts: W3C-Software-and-Document.txt
- source: https://www.w3.org/
- pins: patches/upstream/openjdk-jdk25u-jdk-25.0.5-ga
- use: the `org.w3c.dom.*` interface definitions (DOM Level 3) as shipped by
  OpenJDK, reused for the XML exports; these files also carry the OpenJDK
  GPL+CE wrapper header (`openjdk`).
- reviewed: d522e5d7c39b

### `sfntly`: sfntly
- license: Apache-2.0
- nature: code
- present: java com.google.typography.font.sfntly.Font
- copyright: Copyright Google Inc. and contributors
- texts: Apache-2.0.txt
- version: 1.0.1
- source: https://github.com/googlefonts/sfntly
- pins: maven/com.jaredrummler:sfntly
- use: SFNT/TrueType font reading and metrics (Java), tree-shaken into the
  wasm: `com.jaredrummler:sfntly`, a fork of Google sfntly.
- reviewed: bb3f84a59ee5

### `re2j`: re2j
- license: BSD-3-Clause
- nature: code
- present: java com.google.re2j.Compiler
- copyright: Copyright (c) 2009 The Go Authors; Copyright Google Inc.
- texts: re2j-BSD-3-Clause.txt
- version: 1.8
- source: https://github.com/google/re2j
- pins: maven/com.google.re2j:re2j
- use: linear-time regular expressions (Java), used by PlantUML's regex and
  SVG paths.
- reviewed: fc1024b14473

### `pngj`: PNGJ
- license: Apache-2.0
- nature: code
- present: java ar.com.hjg.pngj.ChunkReader
- copyright: Copyright (c) Hernan J. Gonzalez
- texts: Apache-2.0.txt
- version: 2.1.0
- source: https://github.com/leonbloy/pngj
- pins: maven/ar.com.hjg:pngj
- use: PNG encoding (Java) for the raster output.
- reviewed: 16cbd901ab86

### `jzlib`: JZlib (TeaVM classlib Deflater/Inflater)
- license: BSD-3-Clause
- nature: code
- present: java com.jcraft.jzlib.Inflater
- copyright: Copyright (c) 2000-2011 ymnk, JCraft, Inc.
- texts: JZlib-BSD-3-Clause.txt
- source: http://www.jcraft.com/jzlib/
- pins: image/teavm
- use: the pure-Java zlib behind `java.util.zip.Deflater/Inflater` in the
  TeaVM classlib, reached by every inflate/deflate outside the byte-pinned
  PNG data (which uses `zlib`).
- reviewed: b9529aa4785f

### `unicode-ucd`: Unicode Character Database tables (Arabic shaping)
- license: Unicode-3.0
- nature: code
- present: java org.plantumlwasm.shim.sun_font.ArabicShaping | java sun.font.ArabicShaping
- copyright: Copyright 1991-2022 Unicode, Inc.
- texts: Unicode-v3.txt
- source: https://www.unicode.org/ucd/
- pins: file/src/main/java/org/plantumlwasm/shim/sun_font/ArabicShaping.java
- use: the Arabic contextual-shaping tables of `ArabicShaping.java` (base
  letters, joining types, presentation forms, lam-alef ligatures), derived
  from the Unicode Character Database 15.0.0; the shaping algorithm itself is
  our own code (Apache-2.0).
- reviewed: 822dac2787d6

### `openpdf`: OpenPDF
- license: MPL-2.0
- nature: code
- present: java org.openpdf.text.Document
- copyright: OpenPDF contributors (LibrePDF); originally iText 4, Bruno Lowagie and Paulo Soares
- texts: MPL-2.0.txt
- duty: offer the corresponding source of the MPL files (dual MPL-2.0 / LGPL-2.1, MPL-2.0 elected)
- remove: feature.format.pdf=false
- source: https://github.com/LibrePDF/OpenPDF
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the PDF output (`feature.format.pdf`): OpenPDF is vendored inside the
  PlantUML jar (`org/openpdf/**`). Dual MPL-2.0 / LGPL-2.1; this distribution
  elects MPL-2.0 (file-scoped copyleft, satisfied by the public pinned
  sources).
- reviewed: 21e52ffefdcc

### `bouncycastle`: Bouncy Castle subset vendored by OpenPDF
- license: MIT
- nature: code
- present: java org.openpdf.bouncycastle.BouncyCastleHelper
- copyright: Copyright (c) 2000-2024 The Legion of the Bouncy Castle Inc.
- texts: MIT.txt
- source: https://www.bouncycastle.org/
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the Bouncy Castle subset OpenPDF vendors
  (`org/openpdf/bouncycastle/**`), linked with the PDF output.
- reviewed: 21e52ffefdcc

### `jlatexmath`: JLaTeXMath
- license: GPL-2.0-with-linking-exception
- nature: code
- present: java org.scilab.forge.jlatexmath.TeXFormula
- copyright: (c) 2004-2007 Universite de Savoie; (c) 2009-2011 DENIZET Calixte, and contributors
- texts: GPL-2.0.txt, JLaTeXMath-GPL-linking-exception.txt
- duty: offer the corresponding source
- remove: feature.factory.math=false
- version: 1.0.7
- source: https://github.com/opencollab/jlatexmath
- pins: maven/net.sourceforge.plantuml:plantuml,
  patches/upstream/jlatexmath-1.0.7
- use: math formulas (`feature.factory.math`: `@startmath`, `@startlatex`,
  inline `<math>` / `<latex>`): vendored inside the PlantUML jar
  (`org/scilab/forge/jlatexmath/**`), with our overlays
  (`patches/upstream/jlatexmath-1.0.7`) keeping its headers. GPL v2 or later
  with the linking exception of its source headers, which, like OpenJDK's
  Classpath Exception, does not extend the GPL to the combined work.
- reviewed: 7e681446fec4

### `ditaa`: ditaa (org.stathissideris)
- license: LGPL-3.0
- nature: code
- present: java org.stathissideris.ascii2image.core.ConversionOptions
- copyright: Copyright (C) 2004-2011 Efstathios Sideris
- texts: LGPL-3.0.txt, GPL-3.0.txt
- duty: offer the corresponding source; the reproducible build lets a recipient relink a modified ditaa
- remove: feature.factory.ditaa=false
- source: https://github.com/stathissideris/ditaa
- pins: maven/net.sourceforge.plantuml:plantuml,
  patches/upstream/plantuml-v1.2026.6
- use: `@startditaa` (`feature.factory.ditaa`): the ASCII-art engine
  `org.stathissideris.ascii2image` vendored in the PlantUML jar, with two
  overlays (`patches/upstream/plantuml-v1.2026.6`). Upstream's ASL edition
  ships the classes but does not register the factory. The library stays
  LGPL; its source is the pinned PlantUML tree, and the reproducible build
  lets a recipient relink a modified ditaa.
- reviewed: a05344634ae8

### `smetana`: Smetana (PlantUML's Java translation of Graphviz dot)
- license: EPL-1.0
- nature: code
- present: java gen.lib.dotgen.position__c
- copyright: (C) Copyright 2009-2022, Arnaud Roques; Copyright (c) 2011 AT&T Intellectual Property
- texts: EPL-1.0.txt
- duty: offer the corresponding source (EPL-1.0, see [LICENSING.md, EPL-1.0: Graphviz and Smetana](LICENSING.md#epl-10-graphviz-and-smetana))
- remove: feature.layout.smetana=false
- source: https://github.com/plantuml/plantuml
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the alternative layout engine (`feature.layout.smetana`), PlantUML's
  Java translation of Graphviz `dot` (`gen/lib/**`, `h/**`,
  `smetana/core/**`), "distributed under the same License as the original C
  program": EPL-1.0, not covered by the PlantUML ASL election. Its source is
  the unmodified PlantUML tree.
- reviewed: 21e52ffefdcc

### `graphviz`: Graphviz
- license: EPL-1.0
- nature: code
- present: module graphviz
- copyright: Copyright (c) 2011 AT&T Intellectual Property and the Graphviz contributors
- texts: EPL-1.0.txt
- duty: offer the corresponding source (see [LICENSING.md, EPL-1.0: Graphviz and Smetana](LICENSING.md#epl-10-graphviz-and-smetana)); a commercial distributor indemnifies the other contributors (EPL-1.0 §4)
- remove: no layout family (class, state, component, deployment, usecase, er, archimate)
- version: 14.1.5
- source: https://gitlab.com/graphviz/graphviz
- pins: third-party/graphviz
- use: the `dot` layout engine compiled to a wasm module
  (`third-party/graphviz`), merged only for diagram types that need it. Local
  changes: the WASI build shims `third-party/graphviz/shim-emcc.c` and
  `third-party/graphviz/wasi-compat.h`, in this repository.
- reviewed: 4b89d16ad5f9

### `expat`: Expat (inside Graphviz)
- license: MIT
- nature: code
- present: module graphviz
- copyright: Copyright (c) 1998-2000 Thai Open Source Software Center Ltd and Clark Cooper; Copyright (c) 2001-2024 Expat maintainers
- texts: expat-MIT.txt
- version: 2.6.4
- source: https://libexpat.github.io
- pins: third-party/graphviz/expat, third-party/graphviz
- use: XML parsing inside Graphviz.
- reviewed: 9d8f70afc8db

### `freetype`: FreeType
- license: FTL
- nature: code
- present: module freetype
- copyright: Copyright (C) 1996-2026 David Turner, Robert Wilhelm, and Werner Lemberg (The FreeType Project, https://freetype.org)
- texts: FreeType-FTL.txt
- duty: credit "This software is based in part on the work of the FreeType Team" in the documentation
- version: 2.14.3
- source: https://freetype.org
- pins: third-party/freetype
- use: font rasterization and advances, compiled to a wasm module
  (`third-party/freetype`). Dual FTL / GPLv2; this distribution elects FTL.
- reviewed: 1890212cb450

### `zlib`: zlib (OpenJDK copy)
- license: Zlib, GPL-2.0-with-classpath-exception
- nature: code
- present: module zlib
- copyright: Copyright (C) 1995-2026 Jean-loup Gailly and Mark Adler
- texts: Zlib.txt, GPL-2.0.txt, Classpath-exception-2.0.txt
- version: 1.3.2
- source: https://zlib.net
- pins: third-party/zlib
- use: DEFLATE/zlib compiled to a wasm module (`third-party/zlib`), sourced
  from OpenJDK jdk25u (`src/java.base/share/native/libzip/zlib`) so the PNG
  data is byte-identical to the CLI's. The OpenJDK copy carries Oracle's
  GPLv2 with the Classpath Exception file header above zlib's own notice.
- reviewed: 1d77b26503cb

### `brotli`: Brotli decoder
- license: MIT
- nature: code
- present: module brotli
- copyright: Copyright (c) 2009-2016 by the Brotli Authors
- texts: brotli-MIT.txt
- version: 1.1.0
- source: https://github.com/google/brotli
- pins: third-party/brotli
- use: on-demand decompression of the embedded data (fonts, standard library,
  sprites, emoji, icons): the C decoder compiled to a wasm module
  (`third-party/brotli`).
- reviewed: 8f6c055cc78f

### `emscripten-runtime`: Emscripten runtime and system libraries
- license: MIT, NCSA, Apache-2.0-WITH-LLVM-exception, CC0-1.0
- nature: code
- present: module freetype | module graphviz | module zlib | module brotli | module harfbuzz | module libjpeg | module xetex
- copyright: Emscripten authors (MIT / NCSA); musl: Copyright (c) 2005-2020 Rich Felker, et al.; LLVM Project contributors (compiler-rt, libc++, libc++abi); dlmalloc: Doug Lea (public domain)
- texts: Emscripten-MIT-NCSA.txt, musl-MIT.txt, LLVM-compiler-rt.txt, LLVM-libcxx.txt, LLVM-libcxxabi.txt, dlmalloc-public-domain.txt
- version: 5.0.6
- source: https://github.com/emscripten-core/emscripten
- pins: image/emsdk
- use: what emcc links into every C module it compiles (`-sSTANDALONE_WASM`):
  the musl C library, the dlmalloc allocator, the compiler-rt builtins and,
  for the C++ code (HarfBuzz, XeTeX, graphite2, TECkit), libc++ and
  libc++abi. Emscripten itself is dual MIT / NCSA.
- reviewed: 430b090f9ae6

### `harfbuzz`: HarfBuzz
- license: MIT
- nature: code
- present: module harfbuzz | module xetex
- copyright: Copyright (c) 2010-2023 Google, Inc., Behdad Esfahbod, and others
- texts: HarfBuzz-MIT.txt
- version: 14.2.0
- source: https://github.com/harfbuzz/harfbuzz
- pins: third-party/harfbuzz, third-party/xetex
- use: text shaping, compiled to a wasm module (`third-party/harfbuzz`) for
  the TikZ/LaTeX text measurement (XeTeX-equivalent shaping of the Latin
  Modern faces) and the complex-text raster layout (a replica of the JDK's
  own HarfBuzz integration); XeTeX also links its in-tree TeX Live copy.
- reviewed: b3bdec721a01

### `libjpeg`: libjpeg (IJG, OpenJDK libjavajpeg tree)
- license: IJG, GPL-2.0-with-classpath-exception
- nature: code
- present: module libjpeg
- copyright: Copyright (C) 1991-1998 Thomas G. Lane and the Independent JPEG Group
- texts: IJG-libjpeg.txt, GPL-2.0.txt, Classpath-exception-2.0.txt
- duty: credit "This software is based in part on the work of the Independent JPEG Group"
- remove: feature.embed.images=false
- source: https://ijg.org
- pins: third-party/libjpeg
- use: the JPEG decoder of `<img:*.jpg>` (`feature.embed.images`), compiled
  to a wasm module from the OpenJDK `libjavajpeg` tree (IJG jpeg-6b with Sun
  patches; the OpenJDK copies carry Oracle's GPLv2 with the Classpath
  Exception file header above the IJG notice).
- reviewed: ae2b49c13ee2

### `xetex`: XeTeX
- license: MIT
- nature: code
- present: module xetex
- copyright: Copyright (c) 1994-2008 SIL International; Copyright (c) 2009 Jonathan Kew; Han The Thanh, Khaled Hosny, Jiang Jiang
- texts: XeTeX-MIT.txt
- remove: feature.format.latex=false
- source: https://tug.org/texlive/
- pins: third-party/xetex
- use: the real XeTeX engine (`feature.format.latex`), measuring `<latex>`
  formulas byte-identically to the reference `xelatex`, built from the pinned
  TeX Live `branch2025` sources with their in-tree libraries
  (`third-party/xetex`).
- notes: pplib (P. Jackowski) is not linked: no license is stated upstream
  (Debian labels it GPL-2+), so its only callers, XeTeX's PDF-image entry
  points `pdf_get_rect`/`pdf_count_pages`, are replaced at link time by stubs
  that say why PDF reading is unavailable (`third-party/xetex/tex-bridge.c`);
  the build fails if a pplib symbol reappears. PlantUML never includes a PDF
  in a formula. LGPL compliance (kpathsea, graphite2, TECkit): the complete
  corresponding source is public and pinned, and the reproducible build lets
  a recipient relink modified versions.
- reviewed: cd69189934a6

### `tex`: TeX and the web2c runtime
- license: Knuth
- nature: code
- present: module xetex
- copyright: D. E. Knuth (TeX); web2c contributors
- texts: JLaTeXMath-fonts-Knuth_License.txt
- source: https://tug.org/texlive/
- pins: third-party/xetex
- use: D. E. Knuth's TeX program and the web2c runtime inside the XeTeX
  module; the web2c runtime files carry public-domain or permissive headers.
  The GPL parts of web2c (tangle and co.) are build tools only, never
  distributed.
- reviewed: cd69189934a6

### `kpathsea`: kpathsea
- license: LGPL-2.1
- nature: code
- present: module xetex
- copyright: Copyright 1993-2024 Karl Berry, Olaf Weber and contributors
- texts: LGPL-2.1.txt
- duty: offer the corresponding source; the reproducible build lets a recipient relink a modified library
- source: https://tug.org/texlive/
- pins: third-party/xetex
- use: the TeX file-lookup library inside the XeTeX module.
- reviewed: cd69189934a6

### `graphite2`: graphite2 (LGPL-2.1+ elected)
- license: LGPL-2.1
- nature: code
- present: module xetex
- copyright: Copyright 2010 SIL International
- texts: LGPL-2.1.txt
- duty: offer the corresponding source; relinking possible through the reproducible build
- source: https://github.com/silnrsi/graphite
- pins: third-party/xetex
- use: the Graphite font engine inside the XeTeX module; tri-licensed
  LGPL-2.1+ / MPL / GPL-2+, LGPL-2.1+ elected.
- reviewed: cd69189934a6

### `teckit`: TECkit (LGPL-2.1+ elected)
- license: LGPL-2.1
- nature: code
- present: module xetex
- copyright: Copyright (c) 2002-2016 SIL International, Jonathan Kew
- texts: LGPL-2.1.txt
- duty: offer the corresponding source; relinking possible through the reproducible build
- source: https://github.com/silnrsi/teckit
- pins: third-party/xetex
- use: the TECkit encoding converter inside the XeTeX module (and its
  `tex-text.tec` mapping); dual LGPL-2.1+ / CPL-0.5+, LGPL-2.1+ elected.
- reviewed: cd69189934a6

### `icu`: ICU (library inside XeTeX, bidi data)
- license: Unicode-3.0
- nature: code
- present: module xetex | res UBidiData
- copyright: Copyright (c) 2016-2024 Unicode, Inc. and others; portions Copyright IBM Corporation and others
- texts: Unicode-v3.txt
- source: https://icu.unicode.org
- pins: third-party/xetex, patches/upstream/openjdk-jdk25u-jdk-25.0.5-ga
- use: two places: the ICU library compiled inside the XeTeX module (with a
  minimal converter data set, `cnvalias.icu` and `macos-0_2-10.2.cnv`), and
  the bidi property data `ubidi.icu` as shipped inside OpenJDK, embedded raw
  (`res_UBidiData`) for the ported `jdk.internal.icu` bidi chain (the code
  side is `openjdk`).
- reviewed: 500c253c3323

### `libpng`: libpng (inside XeTeX)
- license: Libpng
- nature: code
- present: module xetex
- copyright: Copyright (c) 1995-2024 The PNG Reference Library Authors
- texts: libpng.txt
- source: http://www.libpng.org/pub/png/libpng.html
- pins: third-party/xetex
- use: PNG reading inside the XeTeX module.
- reviewed: cd69189934a6

### `dejavu`: DejaVu fonts
- license: Bitstream-Vera
- nature: data
- present: res DejaVu | res XetexPackData
- copyright: Copyright (c) 2003 Bitstream, Inc.; Copyright (c) 2006 Tavmjong Bah; DejaVu changes are in the public domain
- texts: Bitstream-Vera.txt
- duty: do not sell the fonts on their own
- remove: feature.fonts.default without dejavu-* (and feature.format.latex=false)
- source: https://dejavu-fonts.github.io
- pins: build-tools/FetchFonts.java, file/tests/fonts/DejaVuSans-Bold.ttf,
  file/tests/fonts/DejaVuSans-BoldOblique.ttf,
  file/tests/fonts/DejaVuSans-Oblique.ttf, file/tests/fonts/DejaVuSans.ttf,
  file/tests/fonts/DejaVuSansMono-Bold.ttf,
  file/tests/fonts/DejaVuSansMono-BoldOblique.ttf,
  file/tests/fonts/DejaVuSansMono-Oblique.ttf,
  file/tests/fonts/DejaVuSansMono.ttf, file/tests/fonts/DejaVuSerif-Bold.ttf,
  file/tests/fonts/DejaVuSerif-BoldItalic.ttf,
  file/tests/fonts/DejaVuSerif-Italic.ttf, file/tests/fonts/DejaVuSerif.ttf,
  third-party/xetex
- use: the 12 DejaVu faces, embedded unmodified (`res_DejaVu*`) when
  `feature.fonts.default` names DejaVu families, for text measured like the
  CLI; also inside the XeTeX resource pack, and committed under
  `tests/fonts/` for the reference harness.
- reviewed: e7e38711138b

### `noto-emoji`: Noto Emoji font
- license: OFL-1.1
- nature: data
- present: res NotoEmojiData
- copyright: Copyright 2013 Google LLC
- texts: OFL-1.1.txt
- remove: feature.fonts.default without noto-emoji
- source: https://github.com/googlefonts/noto-emoji
- pins: file/tests/fonts/NotoEmoji-Regular.ttf
- use: the monochrome `NotoEmoji-Regular.ttf` face (committed under
  `tests/fonts/`), embedded unmodified (`res_NotoEmojiData`) when
  `feature.fonts.default` names `noto-emoji`, to match plantuml.com's
  `<font:Noto Emoji>` rendering; embedded under its original name (OFL
  font-name protection).
- reviewed: a405b165a0eb

### `jlatexmath-fonts`: JLaTeXMath fonts (Computer Modern, AMS Euler, dsrom)
- license: Knuth, OFL-1.1
- nature: data
- present: res JlmData
- copyright: D. E. Knuth (Computer Modern); Copyright (c) 1997, 2009 American Mathematical Society; dsrom authors
- texts: JLaTeXMath-fonts-Knuth_License.txt, JLaTeXMath-fonts-License_for_dsrom.txt, JLaTeXMath-fonts-OFL.txt
- source: https://github.com/opencollab/jlatexmath
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the TeX fonts of JLaTeXMath (`res_JlmData`, with
  `feature.factory.math`): Computer Modern, AMS Euler and dsrom; license
  texts copied from the jar's `org/scilab/forge/jlatexmath/fonts/licences/`.
- reviewed: 21e52ffefdcc

### `adobe-afm`: Adobe Core 14 AFM font metrics (via OpenPDF)
- license: Adobe-AFM
- nature: data
- present: res AfmData
- copyright: Copyright (c) 1985-1997 Adobe Systems Incorporated. All Rights Reserved.
- texts: Adobe-Core14-AFM.txt
- duty: keep Adobe's notice with the AFM files (Adobe-Core14-AFM.txt, in licenses/)
- source: https://github.com/LibrePDF/OpenPDF
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the 14 standard PDF font metric files of OpenPDF (`res_AfmData`, with
  `feature.format.pdf`).
- reviewed: 21e52ffefdcc

### `latin-modern`: Latin Modern and Latin Modern Math fonts
- license: GFL
- nature: data
- present: res XetexPackData
- copyright: Copyright 2003-2009 B. Jackowski and J. M. Nowacki (GUST e-foundry)
- texts: GUST-Font-License.txt
- source: https://www.gust.org.pl/projects/e-foundry/latin-modern
- pins: third-party/xetex, third-party/harfbuzz
- use: the 72 Latin Modern and Latin Modern Math OpenType faces of the XeTeX
  resource pack (`res_XetexPackData`, with `feature.format.latex`), and the
  four faces the TikZ measurement shapes
  (`third-party/harfbuzz/fetch-lmodern.sh`).
- reviewed: b3bdec721a01

### `latex-format`: LaTeX kernel format (plantuml.fmt) and mylatexformat
- license: LPPL-1.3c
- nature: data
- present: res XetexPackData
- copyright: Copyright 1993-2025 The LaTeX Project and others
- texts: LPPL-1.3c.txt
- source: https://ctan.org/pkg/latex-base
- pins: third-party/xetex
- use: `plantuml.fmt`, a dump of the LaTeX kernel and `mylatexformat` in the
  XeTeX resource pack, regenerated from the pinned sources at build (LPPL's
  maintained-component terms are met by pointing at the unmodified CTAN/TeX
  Live originals).
- reviewed: cd69189934a6

### `cm-tfm`: Computer Modern font metrics (TFM)
- license: Knuth
- nature: data
- present: res XetexPackData
- copyright: D. E. Knuth
- texts: JLaTeXMath-fonts-Knuth_License.txt
- source: https://ctan.org/pkg/cm
- pins: third-party/xetex
- use: the Computer Modern font metrics (TFM) of the XeTeX resource pack.
- reviewed: cd69189934a6

### `emoji-twemoji`: Twemoji
- license: CC-BY-4.0
- nature: data
- present: res EmojiData & config feature.emoji.set=twemoji & config feature.emoji.source=
- copyright: Copyright 2019 Twitter, Inc and other contributors
- texts: CC-BY-4.0.txt
- duty: credit "The emoji are Twemoji graphics by Twitter, Inc and other contributors, under CC BY 4.0"
- remove: feature.embed.emoji=false, or feature.emoji.set=fluent
- source: https://github.com/twitter/twemoji
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the emoji glyphs of the jar (`feature.embed.emoji`, default set):
  identical to the CLI.
- notes: The emoji set is a build choice (`feature.emoji.set`,
  `feature.emoji.source`): a set other than Twemoji changes the license and
  is not identical to the CLI by nature. The default SVG reader draws flat
  shapes only (`path`, `circle`, `ellipse`, `g`, `transform`; no gradients or
  masks) in a 36x36 coordinate system, hence the rescaled sets;
  gradient-based sets (Noto, Blobmoji) are not offered, since their radial
  gradients would be flattened to the first stop color (as the upstream CLI
  does). Fluent (MIT, flat) is the choice for a permissive build without
  attribution beyond the notice.
- reviewed: 21e52ffefdcc

### `emoji-fluent`: Fluent Emoji (Flat)
- license: MIT
- nature: data
- present: res EmojiData & config feature.emoji.set=fluent & config feature.emoji.source=
- copyright: Copyright (c) Microsoft Corporation
- texts: Fluent-MIT.txt
- source: https://github.com/microsoft/fluentui-emoji
- pins: build-tools/FetchEmojiSet.java
- use: the Fluent Emoji (Flat) set, with `feature.emoji.set=fluent`, prepared
  by `build-tools/FetchEmojiSet.java`: flat glyphs rescaled 32 to 36, MIT.
  Not identical to the CLI by nature.
- reviewed: 2d6fc6cd4e19

### `emoji-openmoji`: OpenMoji
- license: CC-BY-SA-4.0
- nature: data
- present: res EmojiData & config feature.emoji.set=openmoji & config feature.emoji.source=
- copyright: OpenMoji, HfG Schwaebisch Gmuend
- texts: CC-BY-SA-4.0.txt
- duty: credit "The emoji are OpenMoji graphics by HfG Schwaebisch Gmuend, under CC BY-SA 4.0"
- source: https://openmoji.org
- pins: build-tools/FetchEmojiSet.java
- use: the OpenMoji set, with `feature.emoji.set=openmoji`, prepared by
  `build-tools/FetchEmojiSet.java`: flat glyphs rescaled 72 to 36. Not
  identical to the CLI by nature.
- reviewed: 2d6fc6cd4e19

### `emoji-custom`: emoji set from feature.emoji.source
- license: NONE
- nature: data
- present: res EmojiData & config feature.emoji.source!=
- copyright: as provided by you
- texts:
- duty: the license of your own emoji directory is yours to establish
- pins: builder
- use: an emoji folder of the builder's choice (`feature.emoji.source`).
- reviewed: b0d72d1942b7

### `openiconic`: OpenIconic icons
- license: MIT
- nature: data
- present: res OpenIconicData
- copyright: Copyright (c) 2014 Waybury
- texts: MIT.txt
- source: https://github.com/iconic/open-iconic
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the 223 Open Iconic SVG icons of the jar (`<&name>`,
  `feature.embed.openiconic`). The optional Open Iconic font (SIL OFL) is not
  used.
- reviewed: 21e52ffefdcc

### `themes-mit`: PlantUML bundled themes under MIT (31 themes)
- license: MIT
- nature: data
- present: theme aws-orange | theme black-knight | theme bluegray | theme cerulean | theme cerulean-outline | theme cloudscape-design | theme cyborg | theme cyborg-outline | theme hacker | theme lightgray | theme materia | theme materia-outline | theme metal | theme minty | theme reddress-darkblue | theme reddress-darkgreen | theme reddress-darkorange | theme reddress-darkred | theme reddress-lightblue | theme reddress-lightgreen | theme reddress-lightorange | theme reddress-lightred | theme sandstone | theme silver | theme sketchy | theme sketchy-outline | theme spacelab | theme spacelab-white | theme superhero | theme superhero-outline | theme united
- copyright: Brett Schwarz (puml-themes); Drakemor (reddress-*); KingPlus-lang (spacelab-white)
- texts: MIT.txt
- remove: leave the theme out of feature.embed.themes
- source: https://github.com/bschwarz/puml-themes
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the MIT themes of the jar named in `feature.embed.themes`, unmodified.
- reviewed: 21e52ffefdcc

### `themes-apache`: PlantUML bundled themes under Apache-2.0 (mars, toy, vibrant)
- license: Apache-2.0
- nature: data
- present: theme mars | theme toy | theme vibrant
- copyright: future-architect (github.com/future-architect)
- texts: Apache-2.0.txt
- remove: leave the theme out of feature.embed.themes
- source: https://github.com/future-architect
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the Apache-2.0 themes of the jar named in `feature.embed.themes`,
  unmodified.
- reviewed: 21e52ffefdcc

### `theme-sunlust`: PlantUML bundled theme sunlust
- license: GPL-3.0
- nature: data
- present: theme sunlust
- copyright: Artem V. Ageev
- texts: GPL-3.0.txt
- duty: offer the corresponding source (the theme file, shipped unmodified like every PlantUML edition does)
- remove: leave sunlust out of feature.embed.themes
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the theme `sunlust` of the jar when `feature.embed.themes` names it,
  unmodified.
- reviewed: 21e52ffefdcc

### `themes-unlicensed`: PlantUML bundled themes without a license (_none_, amiga, blueprint, carbon-gray, crt-amber, crt-green, mimeograph, mono, plain)
- license: NONE
- nature: data
- present: theme _none_ | theme amiga | theme blueprint | theme carbon-gray | theme crt-amber | theme crt-green | theme mimeograph | theme mono | theme plain
- copyright: Matthew Leather; Bharat Rajagopalan (carbon-gray); Denis Bondarenko (mono); The-Lum (_none_)
- texts:
- duty: no license in the theme header; redistributed by every PlantUML edition (asl, mit, epl, lgpl, gpl)
- remove: leave these themes out of feature.embed.themes
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the themes of the jar whose header states no license, when
  `feature.embed.themes` names them, unmodified.
- reviewed: 21e52ffefdcc

### `archimate-sprites`: ArchiMate sprites
- license: MIT
- nature: data
- present: res ArchimateSpriteData
- copyright: Copyright (c) 2019 Ebby Peter (Archimate-PlantUML)
- texts: MIT.txt
- duty: "ArchiMate is a registered trademark of The Open Group" where the sprites appear
- source: https://www.archimatetool.com
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the ArchiMate sprite images of the jar (`res_ArchimateSpriteData`,
  with `feature.embed.stdlib`), as PlantUML ships them.
- reviewed: 21e52ffefdcc

### `stdlib-adaml`: AdaML 0.1.2 (https://github.com/rocher/AdaML)
- license: GPL-3.0
- nature: data
- present: stdlib adaml
- copyright: Francesc Rocher
- texts: GPL-3.0.txt
- duty: offer the corresponding source (PlantUML macro files, shipped unmodified like upstream's plantuml-asl jar)
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-archimate`: Archimate-PlantUML 3.2.2
- license: MIT
- nature: data
- present: stdlib archimate
- copyright: Copyright (c) 2019 Ebby Peter
- texts: MIT.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-aws`: AWS-PlantUML 18.02.22
- license: MIT
- nature: data
- present: stdlib aws
- copyright: Copyright (c) 2015 Chris Passarello
- texts: MIT.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-awslib`: AWS Icons for PlantUML (awslib, awslib10, awslib14, awslib20)
- license: CC-BY-ND-2.0, MIT
- nature: data
- present: stdlib awslib | stdlib awslib10 | stdlib awslib14 | stdlib awslib20
- copyright: Copyright Amazon.com, Inc. or its affiliates
- texts: CC-BY-ND-2.0.txt, MIT.txt
- duty: do not modify the icons (CC-BY-ND-2.0; the code is MIT)
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-azure`: Azure-PlantUML 2.2.0
- license: MIT
- nature: data
- present: stdlib azure
- copyright: Copyright (c) 2018-2022 Ricardo Niepel and contributors
- texts: MIT.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-bootstrap`: Bootstrap Icons (bootstrap, bootstrap1.12.1, bootstrap1.13.1)
- license: MIT
- nature: data
- present: stdlib bootstrap | stdlib bootstrap1.12.1 | stdlib bootstrap1.13.1
- copyright: Copyright (c) 2019-2024 The Bootstrap Authors
- texts: MIT.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-c4`: C4-PlantUML 2.13.0
- license: MIT
- nature: data
- present: stdlib c4
- copyright: (c) 2018-2026 Ricardo Niepel, kirchsth and contributors
- texts: MIT.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-classy`: classy-plantuml 1.0.2 and classy-c4 1.0.3
- license: NONE
- nature: data
- present: stdlib classy | stdlib classy-c4
- copyright: James Gadrow
- texts:
- duty: no license stated upstream (github.com/james-gadrow-kr); redistributed by PlantUML in all its editions
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-cloudinsight`: cicon-plantuml-sprites 1.0.0
- license: MIT
- nature: data
- present: stdlib cloudinsight
- copyright: Copyright (c) 2017 rabelenda
- texts: MIT.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-cloudogu`: plantuml-cloudogu-sprites 1.0.2
- license: NONE
- nature: data
- present: stdlib cloudogu
- copyright: Cloudogu GmbH
- texts:
- duty: no license file upstream (the README states the Cloudogu EcoSystem is MIT); redistributed by PlantUML in all its editions
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-domainstory`: DomainStory-PlantUML 0.4.0
- license: MIT
- nature: data
- present: stdlib domainstory
- copyright: Copyright (c) 2021 Johannes Thorn
- texts: MIT.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-edgy`: EDGY for PlantUML 0.8.0 (boessu/plantuml-stdlib)
- license: NONE
- nature: data
- present: stdlib edgy
- copyright: boessu
- texts:
- duty: no license stated upstream; redistributed by PlantUML in all its editions
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-eip`: EIP-PlantUML 1.0.0
- license: MIT
- nature: data
- present: stdlib eip
- copyright: Copyright (c) 2018 Andreas Heil
- texts: MIT.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-crashedmind`: PlantUML Elastic, GCP and Open Security Architecture icons (elastic, gcp, osa, osa2)
- license: NONE, CC-BY-SA
- nature: data
- present: stdlib elastic | stdlib gcp | stdlib osa | stdlib osa2
- copyright: Crashedmind; icon artwork by Elastic, Google, opensecurityarchitecture.org
- texts: CC-BY-SA-4.0.txt
- duty: no license file upstream; the osa icons are "Creative Commons share-alike" (version not stated); redistributed by PlantUML in all its editions
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-ibm`: IBM icons for PlantUML 1.0.1
- license: CC-BY-ND-2.0
- nature: data
- present: stdlib ibm
- copyright: XReyRobert; icon artwork IBM
- texts: CC-BY-ND-2.0.txt
- duty: do not modify the icons (CC-BY-ND-2.0)
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-k8s`: kubernetes-PlantUML 1.0.0
- license: MIT
- nature: data
- present: stdlib k8s
- copyright: Copyright (c) 2020 Diego Casati
- texts: MIT.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-kubernetes`: plantuml-kubernetes-sprites 5.3.45
- license: Apache-2.0
- nature: data
- present: stdlib kubernetes
- copyright: plantuml-stdlib contributors
- texts: Apache-2.0.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-logos`: gilbarbara-plantuml-sprites 1.1.0
- license: MIT
- nature: data
- present: stdlib logos
- copyright: Copyright (c) 2020 rabelenda
- texts: MIT.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-material`: Material Design Icons (material, material2, material2.1.19, material7, material7.4.47)
- license: Pictogrammers
- nature: data
- present: stdlib material | stdlib material2 | stdlib material2.1.19 | stdlib material7 | stdlib material7.4.47
- copyright: Pictogrammers (Templarian/MaterialDesign)
- texts: Pictogrammers-Free-License.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-office`: plantuml-office 1.0.0
- license: MIT
- nature: data
- present: stdlib office
- copyright: Copyright (c) 2018 Roman (Roemer)
- texts: MIT.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

### `stdlib-tupadr3`: plantuml-icon-font-sprites 3.0.0
- license: MIT
- nature: data
- present: stdlib tupadr3
- copyright: Copyright (c) 2017 tupadr3
- texts: MIT.txt
- pins: maven/net.sourceforge.plantuml:plantuml
- use: the library's macro and sprite files of the jar's standard library
  (`feature.embed.stdlib`), embedded unmodified and read by
  `!include <lib/...>`.
- reviewed: 21e52ffefdcc

## Not shipped

Pins of the repository whose content never reaches a wasm (`build-tools/ThirdParty.java`
requires every pin to be either recorded by a component above or listed here):

- `third-party/wasmtime`: the wasmtime C API the C example host (`examples/c`) and the `wasmdbg` debugging tool link, not part of the wasm
- `image/eclipse-temurin:21.0.13_9-jdk`: the image stage that builds TeaVM; its JDK never reaches the wasm
- `image/typst`: the Typst host used by the test harness and the examples
- `image/wasmtime`: wasmtime C API, a test runtime of `make runtimes`
- `image/wasmer`: wasmer C API, a test runtime of `make runtimes`
- `image/wasm3`: wasm3 source, a test runtime of `make runtimes`
- `image/node`: Node.js, a test runtime of `make runtimes`
