#!/bin/sh
# PROVENANCE: our own build script. Category: GLUE (build).
# Build the JDK's libjpeg (OpenJDK libjavajpeg tree, IJG jpeg-6b + Sun
# patches) + our shim as STANDALONE_WASM. Output: ./libjpeg-emcc.wasm,
# merged by the postprocess with the TeaVM module.
#
# WHY the JDK tree: the CLI decodes JPEG through
# javax.imageio whose native plugin is exactly this code; compiling the
# same sources with the same settings makes the decode BIT-IDENTICAL
# (same play as third-party/zlib for deflate). See shim-emcc.c.

set -e
cd "$(dirname "$0")"
PROJECT_ROOT="$(cd ../.. && pwd)"

EMSDK="${EMSDK:-/opt/emsdk}"
EMCC="${EMSDK}/upstream/emscripten/emcc"

if [ ! -x "${EMCC}" ]; then
    echo "emsdk missing - run inside the toolchain image (make shell) or set EMSDK (tried ${EMSDK})" >&2
    exit 1
fi
if [ ! -f src/jdk/jpeglib.h ]; then
    ./fetch-jdk-jpeg.sh
fi

EMCC_FLAGS="-Oz -sSTANDALONE_WASM=1 -sINITIAL_MEMORY=8MB -sMAXIMUM_MEMORY=64MB \
    -sALLOW_MEMORY_GROWTH=1 \
    -sTOTAL_STACK=2MB"

# Decode-only TU list (jc*.c compression untouched); jmemnobs is the
# no-backing-store memory manager (everything in heap, no tmp files).
JPEG_SRCS="
    src/jdk/jcomapi.c
    src/jdk/jdapimin.c
    src/jdk/jdapistd.c
    src/jdk/jdcoefct.c
    src/jdk/jdcolor.c
    src/jdk/jddctmgr.c
    src/jdk/jdhuff.c
    src/jdk/jdinput.c
    src/jdk/jdmainct.c
    src/jdk/jdmarker.c
    src/jdk/jdmaster.c
    src/jdk/jdmerge.c
    src/jdk/jdphuff.c
    src/jdk/jdpostct.c
    src/jdk/jdsample.c
    src/jdk/jerror.c
    src/jdk/jidctflt.c
    src/jdk/jidctfst.c
    src/jdk/jidctint.c
    src/jdk/jidctred.c
    src/jdk/jmemmgr.c
    src/jdk/jmemnobs.c
    src/jdk/jquant1.c
    src/jdk/jquant2.c
    src/jdk/jutils.c
"

echo "=== emcc jdk-libjpeg + shim ==="
"${EMCC}" ${EMCC_FLAGS} \
    -Isrc/jdk \
    -sEXPORTED_FUNCTIONS='[
        "_jpeg_input_reserve",
        "_jpeg_output_ptr",
        "_jpeg_decode"
    ]' \
    --no-entry \
    -o libjpeg-emcc.wasm \
    shim-emcc.c ${JPEG_SRCS}

ls -la libjpeg-emcc.wasm
echo "--- imports ---"
"${EMSDK}/upstream/bin/wasm-dis" libjpeg-emcc.wasm 2>/dev/null \
    | grep '^\s*(import' | head -10 || true
echo "--- exports ---"
"${EMSDK}/upstream/bin/wasm-dis" libjpeg-emcc.wasm 2>/dev/null \
    | grep -E "^\s*\(export.*\(func" | head -10 || true
