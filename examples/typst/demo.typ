// PROVENANCE: our own code (embedding example). Category: GLUE (examples).
// Minimal Typst document embedding a PlantUML diagram via lib.typ.
//
// Compile from the repository root (the wasm path in lib.typ resolves to
// dist/full-redistributable/plantuml.wasm):
//   typst compile --root . examples/typst/demo.typ examples/typst/demo.pdf
#import "lib.typ": render-puml

#set page(width: auto, height: auto, margin: 1cm)

#let source = "@startuml\nAlice -> Bob : hello from Typst\n@enduml\n"

// render-puml returns bytes in the requested format; svg embeds directly.
#image(render-puml(source), format: "svg")
