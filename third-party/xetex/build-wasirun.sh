#!/bin/sh
# PROVENANCE: our own build script. Category: GLUE (build/test).
# Build the generic native WASI host `wasirun` (host cc), statically linked
# to the prebuilt wasmtime C-API fetched by ../wasmtime/fetch-wasmtime.sh.
# Same pattern as ../wasmtime/build-wasmdbg.sh. Output: xetex/wasirun.
set -e
cd "$(dirname "$0")"
CC="${CC:-cc}"
OUT="wasirun"
WT="../wasmtime"
INC="$WT/src/current/include"
LIB="$WT/src/current/lib"
if [ ! -f "$INC/wasmtime.h" ]; then (cd "$WT" && ./fetch-wasmtime.sh); fi
if [ -x "$OUT" ] && [ "$OUT" -nt wasirun.c ] && [ "$OUT" -nt build-wasirun.sh ]; then exit 0; fi
echo "=== cc wasirun (native wasmtime C-API WASI host, static) ==="
"$CC" -O2 -I "$INC" wasirun.c "$LIB/libwasmtime.a" -o "$OUT" -lm -lpthread -ldl
echo "wasirun: $(pwd)/$OUT"
