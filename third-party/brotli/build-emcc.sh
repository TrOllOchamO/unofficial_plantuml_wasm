#!/bin/sh
# PROVENANCE: our own build script. Category: GLUE (build).
# Build the brotli DECODER (google/brotli v1.1.0) + our shim as STANDALONE_WASM.
# Output: ./brotli-emcc.wasm - consumed by build-tools/PostprocessDriver.java which
# merges it with the TeaVM-compiled plantuml (+ freetype/graphviz/libjpeg/zlib).
#
# WHY: decodes at runtime the stdlib's brotli .spm embedded COMPRESSED
# (pure-Java org.brotli fails under TeaVM). See shim-emcc.c.
set -e
cd "$(dirname "$0")"
PROJECT_ROOT="$(cd ../.. && pwd)"

# PINNED emsdk (5.0.6): /opt/emsdk, provided by the toolchain image
# (Dockerfile), overridable via EMSDK. The modules' byte identity depends on
# THIS version.
EMSDK="${EMSDK:-/opt/emsdk}"
EMCC="${EMSDK}/upstream/emscripten/emcc"
if [ ! -x "${EMCC}" ]; then
    echo "emsdk missing - run inside the toolchain image (make shell) or set EMSDK (tried ${EMSDK})" >&2; exit 1
fi
if [ ! -f src/current/dec/decode.c ]; then
    ./fetch-brotli.sh
fi

SRC=src/current

# -Oz: size. Decoding is invoked a handful of times per render (one per
#   !include <lib/...>). The input/output buffers are allocated ON DEMAND
#   (see shim-emcc.c), not static BSS: a small INITIAL_MEMORY grown as needed
#   up to MAXIMUM_MEMORY. A module that only decompresses fonts (a few MB)
#   stays tiny; a stdlib decompression grows the output buffer (largest .spm
#   ibm ~81M) + brotli's ring buffer toward the 256M cap. Growth on.
EMCC_FLAGS="-Oz -sSTANDALONE_WASM=1 -sINITIAL_MEMORY=16MB -sMAXIMUM_MEMORY=256MB \
    -sALLOW_MEMORY_GROWTH=1 -sTOTAL_STACK=4MB"

BROTLI_SRCS="
    ${SRC}/common/constants.c
    ${SRC}/common/context.c
    ${SRC}/common/dictionary.c
    ${SRC}/common/platform.c
    ${SRC}/common/shared_dictionary.c
    ${SRC}/common/transform.c
    ${SRC}/dec/bit_reader.c
    ${SRC}/dec/decode.c
    ${SRC}/dec/huffman.c
    ${SRC}/dec/state.c
"

echo "=== emcc brotli ${BROTLI_REF:-v1.1.0} decoder + shim ==="
"${EMCC}" ${EMCC_FLAGS} \
    -I"${SRC}/include" -I"${SRC}" \
    -sEXPORTED_FUNCTIONS='[
        "_brotli_input_reserve","_brotli_output_ptr","_brotli_output_len",
        "_brotli_decode","_brotli_last_result","_brotli_last_error"
    ]' \
    --no-entry \
    -o brotli-emcc.wasm \
    shim-emcc.c \
    ${BROTLI_SRCS}

ls -la brotli-emcc.wasm
echo "--- exports ---"
"${EMSDK}/upstream/bin/wasm-dis" brotli-emcc.wasm 2>/dev/null | grep -E "^\s*\(export.*\(func" | head || true
