#!/bin/sh
# PROVENANCE: our own build script. Category: GLUE (build).
# Build the LaTeX text-measurement module: HarfBuzz (single-file amalgam
# src/harfbuzz.cc, for shaping) + a FreeType subset (from the vendored
# third-party/freetype tree, for glyph control boxes and advances) + our
# shim, as a STANDALONE_WASM module. Output: ./harfbuzz-emcc.wasm, merged by
# the postprocess when feature.format.latex is on (same play as libjpeg).
#
# Both HarfBuzz and FreeType read the same in-memory OTF: HarfBuzz shapes
# (kerning + ligatures) exactly as XeTeX does, FreeType supplies the CBox and
# nominal advances XeTeX's metrics use. No ICU, no autotools, no XeTeX engine.

set -e
cd "$(dirname "$0")"
PROJECT_ROOT="$(cd ../.. && pwd)"

EMSDK="${EMSDK:-/opt/emsdk}"
EMCC="${EMSDK}/upstream/emscripten/emcc"
if [ ! -x "${EMCC}" ]; then
    echo "emsdk missing (tried ${EMSDK}); run inside the toolchain image" >&2
    exit 1
fi
if [ ! -f src/current/src/harfbuzz.cc ]; then
    ./fetch-harfbuzz.sh
fi
if [ ! -f lmodern/lmroman10-regular.otf ]; then
    ./fetch-lmodern.sh
fi
FT="${PROJECT_ROOT}/third-party/freetype"
if [ ! -d "${FT}/src/current" ]; then
    (cd "${FT}" && ./fetch-freetype.sh)
fi
FTSRC="${FT}/src/current"

# Bake the four faces into fonts_data.c (a C array per face + a dispatch
# table). Regenerated from the sha-pinned OTFs; never committed.
echo "=== generate fonts_data.c ==="
{
    i=0
    for face in regular bold italic bolditalic; do
        printf 'static const unsigned char lm_f%d[] = {' "$i"
        od -An -v -tu1 "lmodern/lmroman10-${face}.otf" | tr -s ' ' | tr ' ' ',' | tr -d '\n' | sed 's/^,//'
        printf '};\n'
        i=$((i + 1))
    done
    echo 'const unsigned char *lm_faces[4] = {lm_f0, lm_f1, lm_f2, lm_f3};'
    printf 'const unsigned int lm_faces_len[4] = {sizeof(lm_f0),sizeof(lm_f1),sizeof(lm_f2),sizeof(lm_f3)};\n'
} > fonts_data.c

EMCC_FLAGS="-Oz -sSTANDALONE_WASM=1 -sINITIAL_MEMORY=16MB -sMAXIMUM_MEMORY=32MB \
    -sALLOW_MEMORY_GROWTH=1 -sTOTAL_STACK=4MB \
    -DHB_NO_MT -DHB_NO_ERRNO"
FT_FLAGS="-Oz -DFT2_BUILD_LIBRARY \
    -I${FT}/include-override -I${FTSRC}/include"

# FreeType subset: base + OTF/CFF (Latin Modern is CFF-flavoured OpenType) +
# glyph/bbox for the control box. sfnt built with the cmap-skip hack, like the
# freetype module.
FT_SRCS="
    ${FTSRC}/src/base/ftbase.c ${FTSRC}/src/base/ftbbox.c
    ${FTSRC}/src/base/ftbitmap.c ${FTSRC}/src/base/ftglyph.c
    ${FTSRC}/src/base/ftinit.c ${FTSRC}/src/base/ftsystem.c
    ${FTSRC}/src/base/ftdebug.c ${FTSRC}/src/psnames/psnames.c
    ${FTSRC}/src/truetype/truetype.c ${FTSRC}/src/cff/cff.c
    ${FTSRC}/src/psaux/psaux.c ${FTSRC}/src/pshinter/pshinter.c
    ${FTSRC}/src/smooth/smooth.c ${FTSRC}/src/raster/raster.c ${FTSRC}/src/autofit/autofit.c
"

echo "=== emcc sfnt.o ==="
"${EMCC}" ${FT_FLAGS} -DFT_HACK_CMAP_SKIP_VALIDATE -c -o sfnt.o "${FTSRC}/src/sfnt/sfnt.c"

echo "=== emcc harfbuzz amalgam ==="
"${EMCC}" ${EMCC_FLAGS} -I src/current/src -c -o harfbuzz.o src/current/src/harfbuzz.cc

echo "=== emcc freetype + shim + harfbuzz -> module ==="
"${EMCC}" ${EMCC_FLAGS} ${FT_FLAGS} -I src/current/src \
    -sEXPORTED_FUNCTIONS='[
        "_hb_text_in","_hb_text_capacity","_hb_out","_hb_measure",
        "_jdk_load_font","_jdk_shape","_jdk_out"
    ]' \
    --no-entry \
    -o harfbuzz-emcc.wasm \
    shim.c fonts_data.c harfbuzz.o sfnt.o ${FT_SRCS}

rm -f sfnt.o harfbuzz.o
ls -la harfbuzz-emcc.wasm
echo "--- exports ---"
"${EMSDK}/upstream/bin/wasm-dis" harfbuzz-emcc.wasm 2>/dev/null \
    | grep -E "^\s*\(export.*\(func" | head
