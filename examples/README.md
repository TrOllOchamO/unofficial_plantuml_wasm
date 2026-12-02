# Embedding examples

`dist/<name>/plantuml.wasm` is the product: a standalone, deterministic
PlantUML renderer, byte-identical to the pinned CLI across the harness
corpus ([docs/coverage.md](../docs/coverage.md)). Its ABI
follows the wasm-minimal-protocol convention (two imports to shim, one
export to call). [`ABI.md`](ABI.md) is the complete embedding contract;
each subdirectory is a minimal host:

| host              | entry                                                                      | run                                                                      |
| ----------------- | -------------------------------------------------------------------------- | ------------------------------------------------------------------------ |
| [Typst](typst/)   | `lib.typ` (the reference host, driven by the whole test harness; full API) | `typst compile --root . examples/typst/demo.typ examples/typst/demo.pdf` |
| [JavaScript](js/) | `plantuml.mjs` (pure Node >= 22; full API)                                 | `node examples/js/demo.mjs`                                              |
| [Rust](rust/)     | `src/main.rs` (wasmtime crate; minimal)                                    | `cd examples/rust && cargo run --release`                                |
| [C](c/)           | `plantuml.c` (wasmtime C-API; minimal)                                     | `cd examples/c && make run`                                              |

Every host does the same three things: shim the two `typst_env` imports,
pass the nine argument blobs, call `render` and read back the result. The
Typst and JS hosts expose the full API (resources, fonts, seeds, cli, env,
with the `keymap`/`list`/`seeds` encoders); the Rust and C hosts are
deliberately bare wiring demos, everything hardcoded: source/format/date/
locale as raw strings and every other blob empty (empty = default).

`Check.java` is the acceptance, run on your machine with the tools you have
(a host whose tool is missing is skipped): the JS host renders a corpus case
with the harness pins and must be byte-identical to the pinned PlantUML CLI
references; the C, Rust and Typst demos are then byte-compared against the JS
host on their exact inputs:

```sh
make build CONFIG=configs/full-redistributable.properties
make refs FAM=sequence-diagram FORMAT=svg && make refs FAM=sequence-diagram FORMAT=png
java examples/Check.java
```
