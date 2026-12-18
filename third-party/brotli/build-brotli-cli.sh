#!/bin/sh
# PROVENANCE: our own build script. Category: GLUE (build).
# Build the NATIVE brotli CLI (host cc) from the vendored brotli sources, for
# COMPRESSING the embedded resources at build time (fonts/emoji/...).
# Byte-identical to the Python brotli module with `-q 11 -w 22` (lgwin=22,
# like the Python default).
#
# Category: build (C toolchain, like build-emcc.sh). Output: brotli/brotli-cli
# (gitignored, rebuildable). CACHE: only recompiles if absent or a source is newer.
set -e
cd "$(dirname "$0")"
CC="${CC:-cc}"
OUT="brotli-cli"
SRC="src/current"
if [ ! -f "$SRC/enc/encode.c" ]; then ./fetch-brotli.sh; fi
# cache: skip if the binary is up to date (newer than a witness source)
if [ -x "$OUT" ] && [ "$OUT" -nt "$SRC/enc/encode.c" ] && [ "$OUT" -nt "build-brotli-cli.sh" ]; then
    exit 0
fi
echo "=== cc native brotli CLI (build-time resource compression) ==="
"$CC" -O2 -I "$SRC/include" \
    "$SRC/common/"*.c "$SRC/enc/"*.c "$SRC/dec/"*.c "$SRC/tools/brotli.c" \
    -o "$OUT" -lm
echo "brotli CLI: $(pwd)/$OUT"
