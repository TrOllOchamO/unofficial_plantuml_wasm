#!/bin/sh
# PROVENANCE: our own build script. Category: GLUE (build/debug).
# Build the NATIVE debug host `wasmdbg` (host cc): wasmdbg.c STATICALLY linked
# against libwasmtime.a (prebuilt fetched C-API). No CMake, no Rust: just cc,
# like brotli-cli / the native dot. Output: wasmtime/wasmdbg (gitignored).
set -e
cd "$(dirname "$0")"
CC="${CC:-cc}"
OUT="wasmdbg"
INC="src/current/include"
LIB="src/current/lib"
if [ ! -f "$INC/wasmtime.h" ]; then ./fetch-wasmtime.sh; fi
if [ -x "$OUT" ] && [ "$OUT" -nt wasmdbg.c ] && [ "$OUT" -nt build-wasmdbg.sh ]; then exit 0; fi
echo "=== cc wasmdbg (native wasmtime C-API host, statically linked) ==="
"$CC" -O2 -I "$INC" wasmdbg.c "$LIB/libwasmtime.a" -o "$OUT" -lm -lpthread -ldl
echo "wasmdbg: $(pwd)/$OUT"
