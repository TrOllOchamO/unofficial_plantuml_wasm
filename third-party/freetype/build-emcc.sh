#!/bin/sh
# PROVENANCE: our own build script. Category: GLUE (build).
# Build a minimal FreeType + our shim as STANDALONE_WASM. Output:
# ./freetype-emcc.wasm - consumed by the top-level compile.sh which merges
# it with the TeaVM-compiled plantuml.
#
# We don't run autoconf : the upstream Makefile drags in autohinter, all the
# non-TTF font drivers, plus libtool wrangling that's painful through
# emconfigure. Instead we direct-compile the master .c files needed for
# "load TTF + run TT bytecode hinting + emit outline + rasterize glyph",
# linked together via emcc into a single wasm. The single-source build
# pattern is documented at docs/INSTALL.ANY in the FT tarball.
#
# Module list (see include-override/freetype/config/ftmodule.h) :
#   sfnt + truetype + psnames     - TTF load + bytecode hinting + cmap
#   smooth (ft_smooth_renderer)   - 8-bpp greyscale AA raster (PNG glyph gray,
#                                   the path JDK Graphics2D.drawString uses)
#   raster1 (ft_raster1_renderer) - 1-bpp mono raster (circled-char Chebyshev)
#   cff + psaux + pshinter        - OpenType-CFF faces (JDK cff pipeline)
#   autofit (auto-hinter)         - fonts with NO native TT instructions
#                                   (jlatexmath TeX TTFs) : FT_LOAD_DEFAULT
#                                   falls back to it, like the JDK's FreeType
# No svg/sdf/type1/etc.

set -e
cd "$(dirname "$0")"
PROJECT_ROOT="$(cd ../.. && pwd)"

# emsdk PINNÉ (5.0.6) : /opt/emsdk, fourni par l'image toolchain (Dockerfile),
# overridable via EMSDK. The module's byte identity depends on THIS version.
EMSDK="${EMSDK:-/opt/emsdk}"
EMCC="${EMSDK}/upstream/emscripten/emcc"

if [ ! -x "${EMCC}" ]; then
    echo "emsdk missing - run inside the toolchain image (make shell) or set EMSDK (tried ${EMSDK})" >&2
    exit 1
fi
if [ ! -d src/current ]; then
    ./fetch-freetype.sh
fi

SRC=src/current

# -DFT2_BUILD_LIBRARY : exposes private FT headers used by the master files.
# Module list override : third-party/freetype/include-override/freetype/config/ftmodule.h
# shadows the upstream one because we put include-override first on the
# search path. This trims registered modules to sfnt + truetype only - no
# auto-hinter / cff / Type1 / rasterizers / etc.
# Bytecode hinting : TT_USE_BYTECODE_INTERPRETER is on by default since
# FT 2.7 ; we keep the upstream ftoption.h so INTERPRETER_VERSION=v40
# matches what JDK 8+ on Linux uses through the system libfreetype.
EMCC_FLAGS="-Oz -sSTANDALONE_WASM=1 -sINITIAL_MEMORY=8MB -sMAXIMUM_MEMORY=32MB -sALLOW_MEMORY_GROWTH=1 \
    -DFT2_BUILD_LIBRARY"

# Sources : the FreeType "single-include" master files. Each one #includes
# the rest of its module's translation units internally (look inside
# src/base/ftbase.c - it pulls in ftadvanc.c, ftcalc.c, ... via #include).
#
# sfnt.c is compiled SEPARATELY (sfnt.o below) with -DFT_HACK_CMAP_SKIP_VALIDATE
# so its cmap-validation ft_setjmp returns NON-ZERO (skip validate - the JLM
# cmap fix). Every OTHER TU - crucially smooth/ftgrays.c - keeps the correct
# ft_setjmp==0 semantics so the greyscale rasterizer renders instead of always
# returning Raster_Overflow (cf. include-override/.../ftstdlib.h). smooth.c
# is compiled separately too (smooth.o, -DFT_GRAY_CELLS_ON_HEAP): a full
# cell pool takes its next cells from the heap instead of a longjmp.
FT_SRCS="
    ${SRC}/src/base/ftbase.c
    ${SRC}/src/base/ftbbox.c
    ${SRC}/src/base/ftbitmap.c
    ${SRC}/src/base/ftdebug.c
    ${SRC}/src/base/ftglyph.c
    ${SRC}/src/base/ftinit.c
    ${SRC}/src/base/ftsystem.c
    ${SRC}/src/psnames/psnames.c
    ${SRC}/src/truetype/truetype.c
    ${SRC}/src/cff/cff.c
    ${SRC}/src/psaux/psaux.c
    ${SRC}/src/pshinter/pshinter.c
    ${SRC}/src/raster/raster.c
    ${SRC}/src/autofit/autofit.c
"

echo "=== emcc sfnt.o (cmap-validation skip) ==="
"${EMCC}" ${EMCC_FLAGS} -DFT_HACK_CMAP_SKIP_VALIDATE \
    -I"${PROJECT_ROOT}/third-party/freetype/include-override" \
    -I"${SRC}/include" \
    -c -o sfnt.o "${SRC}/src/sfnt/sfnt.c"

echo "=== emcc smooth.o (cell pool on the heap) ==="
"${EMCC}" ${EMCC_FLAGS} -DFT_GRAY_CELLS_ON_HEAP \
    -I"${PROJECT_ROOT}/third-party/freetype/include-override" \
    -I"${SRC}/include" \
    -c -o smooth.o "${SRC}/src/smooth/smooth.c"

echo "=== emcc freetype + shim ==="
"${EMCC}" ${EMCC_FLAGS} \
    -I"${PROJECT_ROOT}/third-party/freetype/include-override" \
    -I"${SRC}/include" \
    -sEXPORTED_FUNCTIONS='[
        "_ft_init",
        "_ft_input_reserve","_ft_output_buf",
        "_ft_face_load","_ft_face_set_pixel_size",
        "_ft_get_glyph_index",
        "_ft_get_advance_16_16","_ft_get_codepoint_advance_16_16",
        "_ft_get_hinted_advance_26_6",
        "_ft_string_advance_16_16",
        "_ft_get_kerning_26_6",
        "_ft_face_units_per_em","_ft_face_ascender","_ft_face_descender",
        "_ft_face_diag",
        "_ft_load_glyph_outline",
        "_ft_render_glyph_bitmap",
        "_ft_render_glyph_gray",
        "_ft_render_glyph_gray_hinted",
        "_ft_render_glyph_gray_tx"
    ]' \
    --no-entry \
    -o freetype-emcc.wasm \
    shim-emcc.c \
    sfnt.o \
    smooth.o \
    ${FT_SRCS}

rm -f sfnt.o smooth.o
ls -la freetype-emcc.wasm
echo "--- imports ---"
"${EMSDK}/upstream/bin/wasm-dis" freetype-emcc.wasm | grep '^\s*(import' | head -15 || true
echo "--- exports ---"
"${EMSDK}/upstream/bin/wasm-dis" freetype-emcc.wasm | grep -E "^\s*\(export.*\(func" | head -20 || true
