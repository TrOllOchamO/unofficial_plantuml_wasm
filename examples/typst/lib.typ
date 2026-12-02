// PROVENANCE: our own code (Typst reference host). Category: GLUE (examples).
// Typst host of the standalone plantuml.wasm renderer.
//
// `render-puml(source, ...)` renders PlantUML source and returns the diagram as
// bytes (SVG by default). See the doc comment on `render-puml` below for the
// arguments. The wasm loaded is `../../dist/full-redistributable/plantuml.wasm`,
// or the path given by `typst ... --input plantuml-wasm=<path>`.
//
// ---------------------------------------------------------------------------
// Everything from here to "public api" is INTERNAL (maintainers of this file).
//
// Wire format (PRIVATE : this helper ↔ wasm side, evolve in lockstep). The wasm
// `render` export takes 9 blob lengths, blobs concatenated in this order:
// source, date, resources, fonts, seeds, locale, format, cli, env.
//   keymap (resources/env)          : [count u32LE] ( [klen u32LE][key][vlen u32LE][val] )×count
//   fontlist (fonts) / cli (argv)   : [count u32LE] ( [vlen u32LE][bytes] )×count
//   seeds                           : [count u32LE] ( [seed i64LE] )×count
//   source / date / locale / format : raw UTF-8 bytes
// The format blob is always sent as-is; when `cli` is non-empty the wasm side
// asks the upstream parser whether the argv itself selects a format
// (--format/-t*) and lets the explicit argv choice win: no flag knowledge
// lives here.

// --- internal encoders ------------------------------------------------------

// 4 LE bytes from a non-negative integer (clamped to u32). Typst has no
// bit-twiddling on bytes, so we go through calc.rem / calc.quo on integers.
#let _u32-le(n) = bytes((
  calc.rem(n, 256),
  calc.rem(calc.quo(n, 256), 256),
  calc.rem(calc.quo(n, 65536), 256),
  calc.rem(calc.quo(n, 16777216), 256),
))

// 8 LE bytes from a 64-bit integer, via two 32-bit halves so values near 2^31
// don't lose precision. Typst integers are 64-bit, so negatives round-trip.
#let _i64-le(n) = {
  let lo = calc.rem(calc.rem(n, 4294967296) + 4294967296, 4294967296)
  let hi = calc.quo(n - lo, 4294967296)
  let hi-u = calc.rem(hi + 4294967296, 4294967296)
  bytes((
    calc.rem(lo, 256),
    calc.rem(calc.quo(lo, 256), 256),
    calc.rem(calc.quo(lo, 65536), 256),
    calc.rem(calc.quo(lo, 16777216), 256),
    calc.rem(hi-u, 256),
    calc.rem(calc.quo(hi-u, 256), 256),
    calc.rem(calc.quo(hi-u, 65536), 256),
    calc.rem(calc.quo(hi-u, 16777216), 256),
  ))
}

// Coerce to bytes: pass bytes through (e.g. read(..., encoding: none)), else
// encode a string as UTF-8.
#let _to-bytes(v) = if type(v) == bytes { v } else { bytes(v) }

#let _encode-keymap(map) = {
  let entries = if map == none { () } else { map.pairs() }
  let out = _u32-le(entries.len())
  for (k, v) in entries {
    let kbytes = bytes(k)
    let vbytes = _to-bytes(v)
    out += _u32-le(kbytes.len()) + kbytes + _u32-le(vbytes.len()) + vbytes
  }
  out
}

#let _encode-fontlist(list) = {
  let entries = if list == none { () } else { list }
  let out = _u32-le(entries.len())
  for v in entries {
    let vbytes = _to-bytes(v)
    out += _u32-le(vbytes.len()) + vbytes
  }
  out
}

#let _encode-seeds(list) = {
  let out = _u32-le(list.len())
  for v in list {
    out += _i64-le(v)
  }
  out
}

// --- public api -------------------------------------------------------------

// Render a PlantUML diagram and return it as bytes.
//
// The bytes are encoded in the requested `format` (SVG by default); wrap them at
// the call site, e.g. `image(render-puml(src), format: "svg")`. If the source
// contains a PlantUML error, the returned bytes are an error diagram in that
// same format, as the CLI draws it. If the module itself fails (a format not
// compiled into this build, a malformed argument), compilation stops with its
// message.
//
//   source : the PlantUML source, as a string or bytes.
//
//   format : the output format: "svg" (default), "png", "pdf", "latex",
//            "atxt"/"utxt" (ASCII art), "eps", "eps-text", "vdx", "html5",
//            "braille", "xmi" (and variants), "scxml", "graphml"; the full
//            list is in examples/ABI.md. Pass the same value to
//            `image(..., format: …)` when it is an image type. A format not
//            compiled into the build stops compilation with an error.
//
//   date   : the date PlantUML uses for `%now`, `%date` and the Gantt "Today"
//            line, as an ISO-8601 string (e.g. "2026-07-09"). The signature
//            default is the Unix epoch : deterministic, but it makes Gantt
//            "Today" markers wrong: pass a real date when rendering Gantt.
//
//   locale : a BCP-47 language tag (e.g. "fr-FR", "ja-JP") that sets the
//            language of textual date fields (`%date(...)` weekday and month
//            names, am/pm). (A Gantt diagram's own `language` directive is
//            separate.)
//
//   resources : the external files and URLs the diagram references, as a
//            dict: key = the reference exactly as written in the source
//            (`!include x.iuml`, `!includesub x.iuml!PART`, `<img:logo.png>`,
//            `!theme corpo`, URLs too), value = the bytes (e.g.
//            `read("x.iuml", encoding: none)`). For a theme the key is its
//            name ("corpo"; the conventional file name "puml-theme-corpo.puml"
//            also works). The standard library is built in, nothing to
//            provide. A referenced but missing entry yields the usual
//            PlantUML error ("Cannot open URL", "Cannot load theme", ...).
//
//   fonts  : an array of font files (each as bytes, TTF or OpenType-CFF .otf)
//            to make available for this render. Each font's family and style
//            are read from the file itself; reference a family from the source
//            via `skinparam defaultFontName <Family>` or `<font:Family>`.
//            Provide a separate file for each style you use (regular, bold,
//            italic): a style you don't supply is approximated, not
//            synthesized.
//
//   random-seeds : an array of integers seeding the diagram's randomised
//            choices (`%random`, and similar). Seeds are reused cyclically and
//            the sequence restarts on each render; the default (or an empty
//            array) is the built-in rotation.
//
//   cli    : extra rendering options, written like the options of the
//            `plantuml` command, one string each. Typical uses:
//            `("-darkmode",)` for the dark colour scheme,
//            `("-SdefaultFontName=DejaVu Sans",)` for a global skinparam,
//            `("-DVAR=value",)` for a preprocessor define,
//            `("-pipeimageindex", "1")` to pick a `newpage` page,
//            `("-config", "house-style.puml")` to apply a file of settings to
//            the diagram (the file's bytes go in `resources`; `-I` with
//            wildcards works too).
//            See the PlantUML command-line documentation for the rest;
//            options about files, batch runs or the GUI have no meaning here
//            (ignored or refused). A format option inside `cli` overrides
//            the `format` argument.
//
//   env    : a dict of environment variables visible to the diagram: e.g.
//            `env: ("STAGE": "prod")` for a source using `%getenv("STAGE")`,
//            or `("PLANTUML_LIMIT_SIZE": "8192")` to raise the raster size
//            cap (png/braille, default 4096). Any name works with %getenv
//            (the variables are explicitly provided, nothing is hidden);
//            setting `"PLANTUML_SECURITY_PROFILE"` restores PlantUML's own
//            per-profile visibility rules.
//
// Returns: bytes, encoded in the requested `format`.
#let render-puml(
  source,
  date: "1970-01-01",
  resources: (:),
  fonts: (),
  random-seeds: (42, 420, 69, 7919, 31337, 1729, 8675309, 271828, 314159, 999983),
  locale: "en-US",
  format: "svg",
  cli: (),
  env: (:),
) = {
  let _p = plugin(sys.inputs.at("plantuml-wasm", default: "../../dist/full-redistributable/plantuml.wasm"))
  let src-bytes = _to-bytes(source)
  let date-bytes = bytes(date)
  let res-bytes = _encode-keymap(resources)
  let font-bytes = _encode-fontlist(fonts)
  let seeds-bytes = _encode-seeds(random-seeds)
  let locale-bytes = bytes(locale)
  let format-bytes = bytes(format)
  let cli-bytes = _encode-fontlist(cli)
  let env-bytes = _encode-keymap(env)
  _p.render(src-bytes, date-bytes, res-bytes, font-bytes, seeds-bytes, locale-bytes, format-bytes, cli-bytes, env-bytes)
}
