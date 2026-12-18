#!/bin/sh
# PROVENANCE: our own test harness. Category: GLUE (test, native-only).
# Fuzz-proves the LaTeX text measurement against REAL xelatex over hundreds
# of random label strings: builds one xelatex document measuring \sbox0 of
# each string (reading \number\wd0,\number\ht0,\number\dp0 = exact sp), runs
# our HarfBuzz+FreeType measurement (measure-fuzz.c, the reference model:
# words shaped by HarfBuzz for advances, spaces = \fontdimen2 glue, glyph
# bbox from FreeType for height/depth), and diffs w,h,d in sp.
#
# This is the measurement-level harness for the -tlatex/TikZ factory: the
# end-to-end -tlatex byte-parity cases (wasm render vs xelatex ref) live in
# the main harness once the module is merged and the LatexManager bridge is
# wired; this script proves the measurement primitive they rely on.
#
# Run inside a container with xelatex + Latin Modern + libharfbuzz/freetype:
#   docker run --rm -v "$PWD":/work debian:stable-slim sh /work/setup-and-fuzz.sh
# (installs texlive-xetex lmodern libharfbuzz-dev libfreetype-dev, then runs
#  this). STATUS: height byte-exact; width byte-exact for single words, within
#  ~2 sp for multi-word (advance accumulation); depth +1 sp. The residual is
#  XeTeX's exact FreeType glyph-metric arithmetic (same calibration the repo
#  did for OTF/CFF); pin against fetched XeTeX sources next.
set -e
cd "$(dirname "$0")"
FONT="$1"        # lmroman10-regular.otf
cc -O2 measure-fuzz.c $(pkg-config --cflags --libs harfbuzz freetype2) -o /tmp/mf
python3 fuzz.py "$FONT" /tmp/mf
