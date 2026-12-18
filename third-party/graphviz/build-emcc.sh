#!/bin/sh
# PROVENANCE: our own build script. Category: GLUE (build).
# Build graphviz 14.1.5 with Emscripten as a STANDALONE_WASM target, then
# link our shim (exposes dot_render_buffered + input/output buffers in the
# graphviz memory). Output: ./graphviz-emcc.wasm - consumed by the
# postprocess (build-tools/PostprocessDriver.java) which merges it with the TeaVM-compiled plantuml.

set -e
cd "$(dirname "$0")"
PROJECT_ROOT="$(cd ../.. && pwd)"

# PINNED emsdk (5.0.6): /opt/emsdk, provided by the toolchain image
# (Dockerfile), overridable via EMSDK. The module's byte identity depends on
# THIS version.
EMSDK="${EMSDK:-/opt/emsdk}"
EMCC="${EMSDK}/upstream/emscripten/emcc"
EMCONFIGURE="${EMSDK}/upstream/emscripten/emconfigure"
EMMAKE="${EMSDK}/upstream/emscripten/emmake"

if [ ! -x "${EMCC}" ]; then
    echo "emsdk missing - run inside the toolchain image (make shell) or set EMSDK (tried ${EMSDK})" >&2
    exit 1
fi
if [ ! -d src/current ]; then
    ./fetch-graphviz.sh
fi

# Defuse maintainer-mode: the src/ tree is VENDORED (committed), so a fresh
# clone has mtimes in arbitrary git order and make would want to regenerate
# aclocal.m4/Makefile.in with a mismatched automake (observed). Touch in
# 3 waves (autotools sources, then aclocal.m4, then products), same remedy as
# fetch-expat.sh. NB find: parentheses are MANDATORY around the -o terms,
# otherwise -exec only applies to the last term.
(
    cd src/current
    find . \( -name '*.am' -o -name configure.ac -o \( -name '*.m4' -not -name aclocal.m4 \) \) -exec touch {} + 2>/dev/null
    sleep 1
    find . -name aclocal.m4 -exec touch {} + 2>/dev/null
    sleep 1
    find . \( -name configure -o -name Makefile.in -o -name '*.h.in' \) -exec touch {} + 2>/dev/null
)
if [ ! -f expat/src/current/lib/.libs/libexpat.a ]; then
    ./fetch-expat.sh
fi

SRC_DIR=src/current
EXPAT_DIR="${PROJECT_ROOT}/third-party/graphviz/expat/src/current"
EMCC_FLAGS="-Oz -sSTANDALONE_WASM=1 -sINITIAL_MEMORY=8MB -sMAXIMUM_MEMORY=16MB -sALLOW_MEMORY_GROWTH=1"

# ---- Step 1: configure with emcc (idempotent + drift-safe) ----
# We (re)configure IF any of these conditions holds:
#   - config.h absent (pristine tree);
#   - --reconfigure passed explicitly;
#   - the toolchain CHANGED since the last configure. The .configured-with
#     stamp records the emcc path used; if it differs from the current $EMCC,
#     the present config.h/libtool comes from another checkout (neighboring
#     emcc) -> DRIFT: we distclean and reconfigure with the container's emcc.
# Otherwise we SKIP configure: `emmake make` (Step 2) is then INCREMENTAL
# (only modified .o recompile), which makes the 2nd run fast. Without this
# stamp we distcleaned on every run (full rebuild, non-incremental).
STAMP="${SRC_DIR}/.configured-with"
if [ ! -f "${SRC_DIR}/config.h" ] || [ "$1" = "--reconfigure" ] \
   || [ ! -f "${STAMP}" ] || [ "$(cat "${STAMP}" 2>/dev/null)" != "${EMCC}" ]; then
    echo "=== emconfigure ==="
    cd "${SRC_DIR}"
    make distclean >/dev/null 2>&1 || true

    CFLAGS="-Oz -Wno-error=implicit-function-declaration \
-include ${PROJECT_ROOT}/third-party/graphviz/wasi-compat.h \
-I${EXPAT_DIR}/lib" \
    CXXFLAGS="-Oz -Wno-error=implicit-function-declaration \
-include ${PROJECT_ROOT}/third-party/graphviz/wasi-compat.h \
-I${EXPAT_DIR}/lib" \
    LDFLAGS="-L${EXPAT_DIR}/lib/.libs" \
    EXPAT_CFLAGS="-I${EXPAT_DIR}/lib" \
    EXPAT_LIBS="-L${EXPAT_DIR}/lib/.libs -lexpat" \
    "${EMCONFIGURE}" ./configure \
        --host=wasm32-unknown-emscripten \
        --disable-shared --enable-static \
        --disable-ltdl \
        --disable-swig --disable-sharp --disable-d --disable-go \
        --disable-guile --disable-java --disable-javascript \
        --disable-lua --disable-perl --disable-php \
        --disable-python --disable-python3 --disable-r \
        --disable-ruby --disable-tcl \
        --with-expat --without-libgd --without-pangocairo \
        --without-webp --without-poppler --without-rsvg \
        --without-ghostscript --without-lasi --without-freetype2 \
        --without-gdk --without-gdk-pixbuf --without-gtk \
        --without-gtkgl --without-gtkglext --without-gts --without-ann \
        --without-glade --without-qt --without-quartz \
        --without-gdiplus --without-glut --without-smyrna \
        --without-x --without-zlib \
        2>&1 | tail -10
    cd - >/dev/null
    printf '%s' "${EMCC}" > "${STAMP}"   # remember this configure's toolchain
fi

# ---- Step 2: build lib/* archives + plugin objects ----
echo "=== emmake lib/* ==="
cd "${SRC_DIR}"
# yacc/bison absent on most boxes - reuse the pre-generated parsers
# shipped in the tarball; touch so make treats them as up-to-date.
if [ ! -s lib/common/htmlparse.c ] || [ ! -s lib/cgraph/grammar.c ]; then
    TAR=$(ls ../../dl/graphviz-*.tar.xz | head -1)
    VER=$(basename "${TAR}" .tar.xz)
    tar -xJf "${TAR}" -C /tmp/ \
        "${VER}/lib/common/htmlparse.c" "${VER}/lib/common/htmlparse.h" \
        "${VER}/lib/cgraph/grammar.c"   "${VER}/lib/cgraph/grammar.h" \
        "${VER}/lib/cgraph/scan.c"
    cp "/tmp/${VER}/lib/common/htmlparse.c" "/tmp/${VER}/lib/common/htmlparse.h" lib/common/
    cp "/tmp/${VER}/lib/cgraph/grammar.c"   "/tmp/${VER}/lib/cgraph/grammar.h" \
       "/tmp/${VER}/lib/cgraph/scan.c" lib/cgraph/
fi
touch lib/common/htmlparse.c lib/common/htmlparse.h \
      lib/cgraph/grammar.c   lib/cgraph/grammar.h \
      lib/cgraph/scan.c
find lib -name '*.py' -exec chmod +x {} +

# Order matters: each lib must be built AFTER its dependencies.
# gvc LAST: lib_LTLIBRARIES libgvc.la (linked at build, -no-undefined) pulls
# libcommon_C.la/liblabel_C.la/libpack_C.la/libutil_C.la (LIBADD) which must
# already exist - otherwise the link fails from a PRISTINE tree (the plugins
# then depend on libgvc.la). NB: do not pipe `make` into `tail` (masks the
# exit code under sh without pipefail -> silent failure): we test make's exit
# directly.
run_make() {  # $1 = relative directory
    # intra-directory -j: the TUs of one lib/ are independent; the ORDER of
    # the directories (calling loop) carries the inter-lib dependencies and
    # stays sequential.
    if ! "${EMMAKE}" make -j"$(nproc)" -C "$1" > /tmp/gv-make.log 2>&1; then
        echo "FAILED at $1"; tail -25 /tmp/gv-make.log; exit 1
    fi
    tail -1 /tmp/gv-make.log
}
# TOPOLOGICAL order (deps before dependents), required for a build from a
# PRISTINE tree: cgraph<-cdt,util; common<-xdot; gvc<-(cdt,cgraph,common,
# label,ortho,pack,pathplan,util). A wrong order fails the link of the
# lib_LTLIBRARIES (libX.la) whose LIBADD/prerequisites are not built yet.
for d in util cdt xdot label pack ortho pathplan dotgen cgraph common gvc; do
    [ -f "lib/${d}/Makefile" ] || continue
    echo "--- lib/${d} ---"; run_make "lib/${d}"
done
for d in core dot_layout; do
    [ -f "plugin/${d}/Makefile" ] || continue
    echo "--- plugin/${d} ---"; run_make "plugin/${d}"
done
cd - >/dev/null

# ---- Step 3: link shim + archives ----
echo "=== emcc shim-emcc.c + link ==="
"${EMCC}" ${EMCC_FLAGS} \
    -I"${SRC_DIR}" \
    -I"${SRC_DIR}/lib" \
    -I"${SRC_DIR}/lib/common" \
    -I"${SRC_DIR}/lib/gvc" \
    -I"${SRC_DIR}/lib/cgraph" \
    -I"${SRC_DIR}/lib/cdt" \
    -I"${SRC_DIR}/lib/pathplan" \
    -sEXPORTED_FUNCTIONS='["_dot_render_buffered","_dot_input_buf","_dot_input_capacity","_dot_output_buf"]' \
    --no-entry \
    -o graphviz-emcc.wasm \
    shim-emcc.c \
    "${SRC_DIR}"/plugin/dot_layout/.libs/libgvplugin_dot_layout_C.a \
    "${SRC_DIR}"/plugin/core/.libs/libgvplugin_core_C.a \
    "${SRC_DIR}"/lib/gvc/.libs/libgvc_C.a \
    "${SRC_DIR}"/lib/common/.libs/libcommon_C.a \
    "${SRC_DIR}"/lib/dotgen/.libs/libdotgen_C.a \
    "${SRC_DIR}"/lib/ortho/.libs/libortho_C.a \
    "${SRC_DIR}"/lib/pack/.libs/libpack_C.a \
    "${SRC_DIR}"/lib/xdot/.libs/libxdot_C.a \
    "${SRC_DIR}"/lib/label/.libs/liblabel_C.a \
    "${SRC_DIR}"/lib/pathplan/.libs/libpathplan_C.a \
    "${SRC_DIR}"/lib/cgraph/.libs/libcgraph_C.a \
    "${SRC_DIR}"/lib/util/.libs/libutil_C.a \
    "${SRC_DIR}"/lib/cdt/.libs/libcdt_C.a \
    "${EXPAT_DIR}"/lib/.libs/libexpat.a

ls -la graphviz-emcc.wasm
echo "--- imports ---"
"${EMSDK}/upstream/bin/wasm-dis" graphviz-emcc.wasm | grep '^\s*(import' | head -15 || true
