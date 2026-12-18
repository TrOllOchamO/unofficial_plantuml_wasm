# Typst example

`lib.typ` is the reference host of `plantuml.wasm`: the module's ABI
follows the wasm-minimal-protocol convention, which Typst understands
natively, so this file is both the reference implementation of the
argument encoding described in [../ABI.md](../ABI.md) and a working Typst host.

Compile the demo from the repository root (the wasm path inside `lib.typ`
resolves to `dist/full-redistributable/plantuml.wasm`, so build the wasm first):

```sh
typst compile --root . examples/typst/demo.typ examples/typst/demo.pdf
```

`render-puml(source, ..)` returns the diagram bytes in the requested
`format` (svg by default); see the argument documentation at the top of
`lib.typ`. This is a plain library file, not a packaged Typst plugin: a
publishable Typst package is a separate downstream project (consuming this
repository, e.g. as a git submodule) that pins its own wasm build with the
compile options preferable for Typst and carries the package metadata.
