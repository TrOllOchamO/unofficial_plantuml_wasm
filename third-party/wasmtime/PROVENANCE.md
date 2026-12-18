# wasmtime C-API (debug tool only)

Native debug tool `wasmdbg` only. Does not enter the shipped wasm;
outside the gate's `VendorCheck` (`VENDORS` list). Integrity = pinned
sha256 of the tarball.

- Origin: https://github.com/bytecodealliance/wasmtime (Apache-2.0 WITH LLVM-exception).
- Pinned version: `v43.0.1`, prebuilt C-API x86_64-linux.
- Tarball: `.../releases/download/v43.0.1/wasmtime-v43.0.1-x86_64-linux-c-api.tar.xz`
- sha256: `794a65220cf8de8903c367c938d156b0f894be60aaff35c02329e09792ecf927`

## Why the wasmtime C-API (prebuilt) and not wasm3/node

The shipped wasm is multi-memory (dozens of memories): minimalist C
interpreters (wasm3) refuse it (`only one memory per module`). wasmtime
handles it. We fetch the prebuilt lib (sha-pinned, like emsdk) and
write the host in pure C, statically linked: no Rust toolchain or CMake
required, we reuse the `cc` the repository already needs -> no new
dependency on a contributor's machine (unlike Node). Named backtraces
(name section) + index + offset via the C-API.

## Usage
```
sh third-party/wasmtime/build-wasmdbg.sh
third-party/wasmtime/wasmdbg dist/full/plantuml.wasm <source.puml|-> <format> [out]
```
