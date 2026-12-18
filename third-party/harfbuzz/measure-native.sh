#!/bin/sh
# PROVENANCE: our own test script. Category: GLUE (test, native-only).
# Proves the shim's HarfBuzz-based measurement reproduces xelatex's box
# dimensions byte-for-byte, at the C level, before the wasm build. Compiles
# shim.c against the system HarfBuzz and compares (w,h,d) against real
# xelatex's \sbox0 measurement for a set of strings. Run inside a container
# with xelatex + Latin Modern (see the docker invocation in the harness).
set -e
cd "$(dirname "$0")"
FONT="$1"        # path to lmroman10-regular.otf
AT=655360        # 10pt in sp
cc -O2 -DHB_MEASURE_NATIVE_TEST shim.c $(pkg-config --cflags --libs harfbuzz) -o /tmp/hbmeasure
STRINGS="Hello AVA office jayp ABC Alice"
echo "=== shim (HarfBuzz) ==="
/tmp/hbmeasure "$FONT" "$AT" $STRINGS
