#!/bin/sh
# PROVENANCE: our own build script. Category: GLUE (build).
# Build a NATIVE `dot` binary from the same graphviz 14.1.5 source we
# embed via emcc, so GenRefs produces refs that line up exactly
# with what our wasm renders.
#
# Why : on a default Debian/Ubuntu (typical dev box) `apt install
# graphviz` ships dot 2.43.0 - about 5 years older than what we
# embed. dot's layout solver evolved a lot between 2.43 and 14.x,
# so refs and ours diverge on coordinate-level metrics even when
# topology matches (visible on state-diagram-003 + most class /
# component / state corpus entries - they pass the pixel-diff harness within
# tolerance but never reach PERFECT byte-equivalent).
#
# What we *don't* need to pin : libexpat. Graphviz only uses it in
# lib/common/htmllex.c for HTML `<TABLE>` label parsing (PlantUML's
# BGCOLOR markers). Expat 2.6.1 (Ubuntu's libexpat1-dev) and 2.6.4
# (our vendored release) only differ in CDATA edge cases / OOM
# bounds / security fixes - well-formed HTML produces byte-identical
# parse output across them. System expat is fine.
#
# Same story for bison / flex (they generate the dot grammar parser
# at build time - the compiled C in the binary is what runs, version
# of the generator is irrelevant) and libc / libstdc++ (graphviz
# layout uses IEEE-standard double precision math).
#
# Build deps (one-time setup) :
#   apt install bison flex libexpat1-dev
#   bash graphviz/build-native.sh   # ~5 min, runs once
#
# Output : third-party/graphviz/native-bin/dot. tests/GenRefs.java defaults
# GRAPHVIZ_DOT to this path when present (make refs builds it on demand,
# in-container : flex + libexpat1-dev live in the toolchain image).
#
# Idempotent. Re-run with `--rebuild` to force a fresh build.

set -e
cd "$(dirname "$0")"
PROJECT_ROOT="$(cd ../.. && pwd)"

VERSION=14.1.5
SRC_TARBALL="dl/graphviz-${VERSION}.tar.xz"
# The native tree and install prefix are BUILD CACHES (same pinned tarball as
# the emcc tree), so they live under .cache/build: ProvenanceGate's VendorCheck
# verifies everything under third-party/*/src against the manifest and refuses
# unpinned additions there.
NATIVE_SRC="${PROJECT_ROOT}/.cache/build/graphviz-native-${VERSION}"
INSTALL_PREFIX="${PROJECT_ROOT}/.cache/build/graphviz-native-install-${VERSION}"
DOT_BIN="${PWD}/native-bin/dot"

# ---- Ensure source is present (re-uses the emcc fetch) ----
if [ ! -f "${SRC_TARBALL}" ]; then
    ./fetch-graphviz.sh
fi

# ---- Force-rebuild flag ----
if [ "$1" = "--rebuild" ]; then
    rm -rf "${NATIVE_SRC}" "${INSTALL_PREFIX}" "${DOT_BIN}"
fi

# ---- Already built? Quick exit. ----
if [ -x "${DOT_BIN}" ]; then
    "${DOT_BIN}" -V 2>&1 | head -1
    exit 0
fi

# ---- Extract a separate native source tree (the emcc one carries
#      cached config.h / object files keyed to wasm32 - we need a
#      pristine copy for native autoconf). ----
if [ ! -d "${NATIVE_SRC}" ]; then
    mkdir -p "${PROJECT_ROOT}/.cache/build"
    tar -C "${PROJECT_ROOT}/.cache/build" -xf "${SRC_TARBALL}"
    mv "${PROJECT_ROOT}/.cache/build/graphviz-${VERSION}" "${NATIVE_SRC}"
fi

# ---- Configure : same minimal feature set as build-emcc.sh, native target,
#      against system libexpat (apt-installed libexpat1-dev). ----
if [ ! -f "${NATIVE_SRC}/config.h" ]; then
    (
        cd "${NATIVE_SRC}"
        ./configure \
            --prefix="${INSTALL_PREFIX}" \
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
            --without-x \
            2>&1 | tail -5
    )
fi

# ---- Build + install into our local prefix ----
# Full make output kept in a log: a truncated view hides the actual error
# (seen once with a stale configured tree pointing at a removed aux dir).
MAKE_LOG="${PWD}/native-bin/make.log"
mkdir -p native-bin
if ! make -C "${NATIVE_SRC}" -j"$(nproc)" > "${MAKE_LOG}" 2>&1 \
   || ! make -C "${NATIVE_SRC}" install >> "${MAKE_LOG}" 2>&1; then
    tail -25 "${MAKE_LOG}" >&2
    echo "native dot build failed (full log: ${MAKE_LOG});" \
         "a stale tree is the usual cause, retry with: sh $0 --rebuild" >&2
    exit 1
fi

mkdir -p native-bin
# `--enable-static --disable-shared` only installs `dot_static`,
# never the dynamic-linked `dot`. The static variant is fully
# self-contained (no plugin loading) and is what we want anyway -
# avoids surprises with shared-lib resolution at runtime.
SRC_DOT="${INSTALL_PREFIX}/bin/dot"
[ -x "${SRC_DOT}" ] || SRC_DOT="${INSTALL_PREFIX}/bin/dot_static"
cp "${SRC_DOT}" "${DOT_BIN}"
chmod +x "${DOT_BIN}"

echo "Native dot ${VERSION} built at: ${DOT_BIN}"
"${DOT_BIN}" -V 2>&1 | head -1
