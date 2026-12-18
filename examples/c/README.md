# C example (minimal host)

Minimal C host of `plantuml.wasm` on the wasmtime C-API, everything
hardcoded: it shows the exact wiring (the two `typst_env` import shims,
the nine blob lengths) and nothing else. Source, date, locale and format
are raw strings; the other five ABI blobs are empty (empty = default).
For resources, fonts, seeds, cli or env, see the encodings in [../ABI.md](../ABI.md)
and the full-featured JS/Typst hosts.

Needs an unpacked [wasmtime C-API](https://github.com/bytecodealliance/wasmtime/releases)
(`*-c-api.tar.xz`). This repository pins one for Linux x86_64; fetch it once
from the repository root with `sh third-party/wasmtime/fetch-wasmtime.sh`.
Then, from this directory (after building the wasm, see the root [README](../../README.md)):

```sh
make                          # builds ./plantuml
make run                      # runs it (rebuilding if needed): writes demo.svg
make clean                    # removes ./plantuml and demo.svg
make WASMTIME_DIR=<dir>       # with another wasmtime C API (another platform)
```
