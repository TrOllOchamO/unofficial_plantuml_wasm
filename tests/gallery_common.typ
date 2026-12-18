// PROVENANCE: our own code (harness Typst helpers). Category: GLUE (test).
// Preview-PDF layout: for each entry of a family, PlantUML source / our SVG
// (wasm) / reference SVG (CLI) side by side, a banner colored by Compare
// status, a clickable per-family table of contents. Entry pages use AUTO
// height (each page takes exactly its content's height); only the summary
// pages keep a fixed A4 landscape (the `columns()` flow would collapse on an
// infinite auto-height page).
//
// Typst cannot list a directory: the data (names, statuses, paths) is
// generated explicitly by tests/GenGallery.java, which then compiles:
//   java tests/GenGallery.java              → target/gallery/<family>.pdf ×N
//                                             + all.pdf + imperfect.pdf
// Each entry is a dict (name, status, why, src, ours, ref); missing paths
// (NO_OURS/NO_REF) are none and show an empty panel.
// Adaptive per-entry layout (carried over from the reference project):
//   1. WIDE source (≥ 50% of the page): full-width source on top, the two
//      SVGs side by side below;
//   2. otherwise, 3 columns (auto, 1fr, 1fr) source / ours / ref;
//   3. variant: ours/ref STACKED to the right of the source when that does
//      not make the page taller (dominant vertical source + wide flat SVGs).

#let statuses = (
  IDENTICAL: (bg: rgb("#6ee7b7"), fg: rgb("#064e3b")),
  DIMS_DIFFER: (bg: rgb("#fde68a"), fg: rgb("#854d0e")),
  CONTENT_DIFFER: (bg: rgb("#fecaca"), fg: rgb("#991b1b")),
  STRUCT_DIFFER: (bg: rgb("#fca5a5"), fg: rgb("#7f1d1d")),
  NO_OURS: (bg: rgb("#fef9c3"), fg: rgb("#713f12")),
  NO_REF: (bg: rgb("#e2e8f0"), fg: rgb("#475569")),
  // ENV: environment diagrams (version, listfonts...), deliberately OUT of
  // byte scope (family marked tests/corpus/<f>/.no-byte): rendered for
  // visual inspection only.
  ENV: (bg: rgb("#bfdbfe"), fg: rgb("#1e40af")),
)
#let style-for(status) = statuses.at(status, default: (bg: rgb("#e2e8f0"), fg: rgb("#475569")))

#let page-fixed = (width: 29.7cm, height: 21cm, margin: 0.7cm)

#let banner(e) = {
  let st = style-for(e.status)
  block(width: 100%, fill: st.bg, inset: (x: 6pt, y: 3pt), radius: 2pt)[
    #text(fill: st.fg, weight: "bold", size: 9pt)[#e.name]
    #if e.why != "" [ #text(fill: st.fg, size: 7pt)[(#e.why)] ]
    #h(1fr)
    #text(fill: st.fg, weight: "bold", size: 9pt)[#e.status]
  ]
}

#let panel-title(t) = text(size: 6pt, fill: rgb("#64748b"), weight: "bold")[#t]
#let absent = text(fill: rgb("#94a3b8"))[missing]

// Image bounded by its column but NEVER upscaled beyond its natural size
// (PlantUML SVGs carry their px dimensions on the root element, read by
// measure(); a small diagram inflated to the column width would be
// unreadable). `fmt` forces decoding for extensions typst does not know
// (e.g. `.braille` = PNG bytes); none = inference by extension (svg/png).
#let svg-fit(path, fmt: none) = layout(size => {
  let img = if fmt == none { image(path) } else { image(path, format: fmt) }
  let m = measure(img)
  if m.width >= size.width {
    if fmt == none { image(path, width: 100%, fit: "contain") }
    else { image(path, format: fmt, width: 100%, fit: "contain") }
  }
  else { align(center, img) }
})

// Bounded text block: text outputs (latex/xmi/...) sometimes run to
// thousands of lines; past max-lines we truncate with a note. The "visual"
// outputs (atxt/utxt = ASCII art) fit under the limit.
#let text-fit(path, max-lines: 220) = {
  let lines = read(path).split("\n")
  let body = if lines.len() > max-lines {
    lines.slice(0, max-lines).join("\n") + "\n… (" + str(lines.len() - max-lines) + " lines truncated)"
  } else { lines.join("\n") }
  text(size: 5.5pt, raw(body, block: true))
}

// Colored unified diff (produced by GenGallery via `diff -u ref ours`).
#let diff-colored(path, max-lines: 400) = {
  let lines = read(path).split("\n")
  let shown = if lines.len() > max-lines {
    lines.slice(0, max-lines) + ("… (" + str(lines.len() - max-lines) + " lines truncated)",)
  } else { lines }
  text(size: 5.5pt, shown.map(l => {
    let c = if l.starts-with("+") { rgb("#166534") }
      else if l.starts-with("-") { rgb("#991b1b") }
      else if l.starts-with("@@") { rgb("#1e40af") }
      else { rgb("#475569") }
    text(fill: c, raw(l))
  }).join(linebreak()))
}

// A TEXT-format entry (atxt/utxt/latex/eps/vdx/xmi/scxml/graphml/html5):
// full-width source, ref | ours side by side as raw, colored diff below when
// the entry diverges.
#let entry-text(e) = {
  let src-body = if e.src == none { absent }
    else { text(size: 5.5pt, raw(read(e.src), block: true)) }
  let ours-body = if e.ours == none { absent } else { text-fit(e.ours) }
  let ref-body = if e.ref == none { absent } else { text-fit(e.ref) }
  let diff = e.at("diff", default: none)
  stack(dir: ttb, spacing: 6pt,
    [#panel-title("source") #linebreak() #src-body],
    grid(columns: (1fr, 1fr), column-gutter: 0.5cm, align: top,
      [#panel-title("ref (CLI)") #linebreak() #ref-body],
      [#panel-title("ours (wasm)") #linebreak() #ours-body]),
    ..if diff != none {
      ([#panel-title("diff -u (ref → ours)") #linebreak() #diff-colored(diff)],)
    } else { () })
}

#let entry-img(e) = [
  #layout(size => {
    let W = size.width
    let gutter = 0.5cm
    let src-body = if e.src == none { absent }
      else { text(size: 5.5pt, raw(read(e.src), block: true)) }
    let src-block = [#panel-title("source") #linebreak() #src-body]
    let oursfmt = e.at("oursfmt", default: none)
    let reffmt = e.at("reffmt", default: none)
    let ours-body = if e.ours == none { absent } else { svg-fit(e.ours, fmt: oursfmt) }
    let ours-block = [#panel-title("ours (wasm)") #linebreak() #ours-body]
    // NB: conditional in CODE MODE - in markup mode, an `else` at the start
    // of a line detaches the #if and its "then" branch from the rest, which
    // becomes text whose #expressions evaluate unconditionally.
    // ENV: out of byte scope (the output depends on the environment, wasm vs
    // JVM); when a CLI model exists we still show it, to VISUALLY compare
    // the information reported on each side.
    let ref-body = if e.status == "ENV" and e.ref == none {
      text(fill: rgb("#1e40af"), size: 6pt)[out of byte scope: the output depends on the environment (wasm vs JVM), visual inspection only]
    } else if e.ref == none { absent } else { svg-fit(e.ref, fmt: reffmt) }
    let ref-title = if e.status == "ENV" { "CLI model (JVM): visual comparison, out of byte scope" } else { "ref (CLI)" }
    let ref-block = [#panel-title(ref-title) #linebreak() #ref-body]
    let src-m = measure(src-body)

    if src-m.width > W * 0.5 {
      // Mode 1: wide source stacked on top.
      stack(dir: ttb, spacing: 6pt,
        src-block,
        grid(columns: (1fr, 1fr), column-gutter: gutter, align: top,
          ours-block, ref-block))
    } else {
      // Heights predicted per svg-fit's no-upscale rule, to choose between
      // side-by-side (mode 2) and stacked-right (mode 3) without ever making
      // the page taller than mode 2.
      let m-of(p, f) = if p == none { (width: 0pt, height: 0pt) }
        else if f == none { measure(image(p)) }
        else { measure(image(p, format: f)) }
      let ours-m = m-of(e.ours, oursfmt)
      let ref-m = m-of(e.ref, reffmt)
      let scaled-h(m, target-w) = {
        if m.width <= 0pt { 0pt }
        else if m.width <= target-w { m.height }
        else { m.height * (target-w / m.width) }
      }
      let side-w = (W - src-m.width - 2 * gutter) / 2
      let full-w = W - src-m.width - gutter
      let inter = 0.2cm
      let h-side = calc.max(scaled-h(ours-m, side-w), scaled-h(ref-m, side-w))
      let h-stack = scaled-h(ours-m, full-w) + scaled-h(ref-m, full-w) + inter
      let page-side = calc.max(src-m.height, h-side)
      let page-stack = calc.max(src-m.height, h-stack)

      if page-stack <= page-side {
        grid(columns: (auto, 1fr), column-gutter: gutter, align: top,
          src-block,
          stack(dir: ttb, spacing: inter, ours-block, ref-block))
      } else {
        grid(columns: (auto, 1fr, 1fr), column-gutter: gutter, align: top,
          src-block, ours-block, ref-block)
      }
    }
  })
]

#let entry(e) = [
  #metadata(none) #label(e.name)
  #banner(e)
  #v(3pt)
  #if e.at("kind", default: "img") == "text" { entry-text(e) } else { entry-img(e) }
  #pagebreak(weak: true)
]

#let chips(entries) = {
  let counts = (:)
  for e in entries { counts.insert(e.status, counts.at(e.status, default: 0) + 1) }
  grid(columns: statuses.keys().filter(s => s in counts).len(), gutter: 6pt,
    ..statuses.keys().filter(s => s in counts).map(s => {
      let st = style-for(s)
      block(fill: st.bg, inset: 5pt, radius: 2pt,
        text(fill: st.fg, weight: "bold")[#s : #counts.at(s)])
    }))
}

// Dense-flow entry list: colored chip + suffix (the family prefix is carried
// by the section title), each item is a link.
#let toc(family, entries) = par(leading: 4pt, entries.map(e => {
  let st = style-for(e.status)
  let suffix = if e.name.starts-with(family + "-") { e.name.slice(family.len() + 1) } else { e.name }
  link(label(e.name), box[#box(width: 5pt, height: 5pt, fill: st.bg, radius: 1pt)#h(2pt)#suffix])
}).join(h(7pt)))

// Compact global index (all/imperfect aggregates): every entry of every
// family, reduced to its suffix (sequence-diagram-001 → 001), in a dense
// multi-column flow; every number and family name is a link.
#let index(sections) = columns(4, gutter: 10pt, {
  set text(size: 5.5pt)
  for s in sections {
    block(above: 5pt, below: 2pt,
      link(label(s.entries.first().name),
        text(weight: "bold", size: 6.5pt)[#s.family (#s.entries.len())]))
    par(leading: 3pt, s.entries.map(e => {
      let st = style-for(e.status)
      let suffix = if e.name.starts-with(s.family + "-") { e.name.slice(s.family.len() + 1) } else { e.name }
      link(label(e.name), box[#box(width: 4pt, height: 4pt, fill: st.bg, radius: 1pt)#h(1.5pt)#text(fill: st.fg)[#suffix]])
    }).join(h(5pt)))
  }
})

// Summary (fixed page) then entries (auto-height pages) of one family.
#let section(family, entries) = {
  set page(..page-fixed)
  heading(level: 1, family)
  chips(entries)
  v(4pt)
  toc(family, entries)
  pagebreak(weak: true)
  set page(width: page-fixed.width, height: auto, margin: page-fixed.margin)
  for e in entries { entry(e) }
}

#let doc-setup(title, body) = {
  set document(title: title)
  set text(size: 7pt, font: "DejaVu Sans")
  show raw: set text(font: "DejaVu Sans Mono")
  body
}

// Single-family PDF.
#let gallery(family, entries) = doc-setup("unofficial_plantuml_wasm: preview " + family,
  section(family, entries))

// Multi-family PDF (all.pdf / imperfect.pdf): global summary (aggregated
// counters + compact index of ALL the entries, to jump anywhere in the
// document) then one section per family.
#let gallery-multi(title, sections) = doc-setup("unofficial_plantuml_wasm: " + title, {
  set page(..page-fixed)
  heading(level: 1, title)
  let all = sections.map(s => s.entries).flatten()
  if all.len() == 0 [
    No entries. (Under an imperfect filter: everything is byte-identical.)
  ] else {
    chips(all)
    v(4pt)
    index(sections)
    pagebreak(weak: true)
    for s in sections { section(s.family, s.entries) }
  }
})
