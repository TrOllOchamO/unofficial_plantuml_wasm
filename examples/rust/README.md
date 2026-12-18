# Rust example (minimal host)

Minimal Rust host of `plantuml.wasm` on the wasmtime crate, everything
hardcoded: it shows the exact wiring (the two `typst_env` import shims,
the nine blob lengths) and nothing else. Source, date, locale and format
are raw strings; the other five ABI blobs are empty (empty = default).
For resources, fonts, seeds, cli or env, see the encodings in [../ABI.md](../ABI.md)
and the full-featured JS/Typst hosts.

```sh
cd examples/rust
cargo run --release      # writes demo.svg
```
