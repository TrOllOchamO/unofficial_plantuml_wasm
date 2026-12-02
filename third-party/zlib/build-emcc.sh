#!/bin/sh
# PROVENANCE: our own build script. Category: GLUE (build).
# Build zlib 1.3.1 (OpenJDK 25 sources) deflate + our shim as STANDALONE_WASM.
# Output: ./zlib-emcc.wasm - consumed by build-tools/PostprocessDriver.java which merges
# it with the TeaVM-compiled plantuml (+ freetype/graphviz/libjpeg).
#
# WHY (PNG jalon 8) : the CLI -tpng IDAT is deflated by java.util.zip.Deflater,
# which under Temurin OpenJDK 25.0.2 is the BUNDLED NATIVE zlib 1.3.1 (proven:
# `strings lib/libzip.so` → "deflate 1.3.1 Copyright 1995-2024"). TeaVM-WASI
# ports Deflater onto JZlib 1.1.3 (older zlib) whose stream DIVERGES on larger
# inputs (sequence-diagram-068). To get a byte-identical IDAT we run the SAME
# zlib version with the SAME parameters as the JDK.
#
# Sources : third-party/zlib/src/current/ - lifted verbatim from OpenJDK jdk-25.0.2-ga
# (src/java.base/share/native/libzip/zlib). The deflate.c / trees.c bodies are
# byte-identical to upstream madler/zlib v1.3.1 (only the Oracle license header
# differs). adler32.c / crc32.c are renamed zadler32.c / zcrc32.c upstream-side
# but define the standard adler32 / crc32 symbols.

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
if [ ! -f src/current/deflate.c ]; then
    ./fetch-zlib.sh
fi

SRC=src/current

# -Oz : size. Deflate is invoked a handful of times per render (IDAT + iTXt).
# -DZ_SOLO : compile zlib WITHOUT the gz*/file layer and without compress.c /
#   uncompress.c (we call deflate() directly). Z_SOLO does NOT change the
#   deflate STREAM - it only drops the file/gzip wrappers and the libc malloc
#   dependency. Avoids needing gzguts.h. (zlib.h / zconf.h docs on Z_SOLO.)
# -DNO_GZIP : belt-and-suspenders - never produce a gzip wrapper (PNG uses the
#   zlib wrapper, header 78 da at level 7). Does not affect the zlib stream.
EMCC_FLAGS="-Oz -sSTANDALONE_WASM=1 -sINITIAL_MEMORY=8MB -sMAXIMUM_MEMORY=48MB \
    -sALLOW_MEMORY_GROWTH=1 \
    -sTOTAL_STACK=2MB \
    -DZ_SOLO -DNO_GZIP"

# Z_SOLO drops zlib's default zcalloc/zcfree (they pull in <stdlib.h> malloc via
# zutil.c only when !Z_SOLO). With Z_SOLO, deflateInit2 with non-NULL zalloc is
# required - OR we provide my_alloc/my_free. We pass our own allocator in the
# shim, so no malloc is needed at all. zutil.c under Z_SOLO still provides
# z_errmsg + zError; we keep it.
ZLIB_SRCS="
    ${SRC}/deflate.c
    ${SRC}/trees.c
    ${SRC}/zadler32.c
    ${SRC}/zcrc32.c
    ${SRC}/zutil.c
"

echo "=== emcc zlib 1.3.1 (OpenJDK 25) deflate + shim ==="
"${EMCC}" ${EMCC_FLAGS} \
    -I"${SRC}" \
    -sEXPORTED_FUNCTIONS='[
        "_zlib_input_reserve","_zlib_output_ptr","_zlib_deflate"
    ]' \
    --no-entry \
    -o zlib-emcc.wasm \
    shim-emcc.c \
    ${ZLIB_SRCS}

ls -la zlib-emcc.wasm
echo "--- imports ---"
"${EMSDK}/upstream/bin/wasm-dis" zlib-emcc.wasm 2>/dev/null | grep '^\s*(import' | head -10 || true
echo "--- exports ---"
"${EMSDK}/upstream/bin/wasm-dis" zlib-emcc.wasm 2>/dev/null | grep -E "^\s*\(export.*\(func" | head -10 || true
