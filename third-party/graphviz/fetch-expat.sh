#!/bin/sh
# PROVENANCE: our own fetch script (pinned upstream download). Category: GLUE (build).
# Fetch libexpat source and build as static archive for wasm32-emscripten.
# graphviz requires expat for HTML TABLE label support (used by PlantUML's
# DotStringFactory to embed BGCOLOR markers that identify cluster and
# edge labels in the returned SVG). Without expat those labels are
# silently dropped and PlantUML can't locate its markers downstream.
#
# No global install. The source tree lives under third-party/graphviz/expat/src and
# the static archive is placed next to it.

set -e
cd "$(dirname "$0")"

EXPAT_VERSION=2.6.4
TARBALL="expat-${EXPAT_VERSION}.tar.xz"
RELEASE="R_$(echo "${EXPAT_VERSION}" | tr . _)"
URL="https://github.com/libexpat/libexpat/releases/download/${RELEASE}/${TARBALL}"

PROJECT_ROOT="$(cd ../.. && pwd)"
# PINNED emsdk: /opt/emsdk (toolchain image), overridable via EMSDK - same
# convention as build-emcc.sh (the old tools/emsdk path predated the
# containerization and was never used again, libexpat.a cached).
EMSDK="${EMSDK:-/opt/emsdk}"
EMCC="${EMSDK}/upstream/emscripten/emcc"
EMCONFIGURE="${EMSDK}/upstream/emscripten/emconfigure"
EMMAKE="${EMSDK}/upstream/emscripten/emmake"

if [ ! -x "${EMCC}" ]; then
    echo "emsdk missing - run inside the toolchain image (make shell) or set EMSDK (tried ${EMSDK})" >&2
    exit 1
fi

mkdir -p expat/dl expat/src

if [ ! -d "expat/src/expat-${EXPAT_VERSION}" ]; then
    if [ ! -f "expat/dl/${TARBALL}" ]; then
        echo "[fetch] ${URL}"
        curl -fL "${URL}" -o "expat/dl/${TARBALL}"
    fi
    # Integrity: pinned sha256; corrupted local tarball or a moved upstream = failure.
    echo "a695629dae047055b37d50a0ff4776d1d45d0a4c842cf4ccee158441f55ff7ee  expat/dl/${TARBALL}" | sha256sum -c - >/dev/null 2>&1 || {
        echo "error: sha256 of expat/dl/${TARBALL} != pinned a695629dae047055b37d50a0ff4776d1d45d0a4c842cf4ccee158441f55ff7ee (did upstream move?)" >&2
        exit 1
    }
    echo "[extract] expat/dl/${TARBALL} -> expat/src/"
    tar -xJf "expat/dl/${TARBALL}" -C expat/src
fi
ln -sfn "expat-${EXPAT_VERSION}" expat/src/current

# Defuse the maintainer-mode rules: when the tree comes from a git checkout
# (vendored files) rather than the tarball, the mtimes are in arbitrary order
# and make wants to regenerate aclocal.m4/configure (failure: the image's
# automake does not match the expat maintainer's). We touch the autotools
# products in dependency order.
(
    cd "expat/src/expat-${EXPAT_VERSION}"
    # wave 1: the autotools SOURCES; wave 2: aclocal; wave 3: the products.
    # NB: parentheses are MANDATORY - without them, -exec only applies to the
    # last -name (find trap observed: only the .m4 were touched).
    find . \( -name '*.am' -o -name configure.ac -o \( -name '*.m4' -not -name aclocal.m4 \) \) -exec touch {} + 2>/dev/null
    sleep 1
    find . -name aclocal.m4 -exec touch {} + 2>/dev/null
    sleep 1
    find . \( -name configure -o -name Makefile.in -o -name expat_config.h.in \) -exec touch {} + 2>/dev/null
)

# Configure + build with emscripten. Minimal feature set: no DTD, no
# entropy (we don't parse attacker-controlled XML), no Unicode wchar_t.
cd expat/src/current
if [ ! -f config.h ] || [ "$1" = "--reconfigure" ]; then
    make distclean >/dev/null 2>&1 || true
    echo "=== emconfigure expat ==="
    "${EMCONFIGURE}" ./configure \
        --host=wasm32-unknown-emscripten \
        --disable-shared --enable-static \
        --without-docbook --without-examples --without-tests \
        --without-xmlwf \
        2>&1 | tail -5
fi

echo "=== emmake expat ==="
# No pipe on make (sh without pipefail would mask the failure).
if ! "${EMMAKE}" make -C lib > /tmp/expat-make.log 2>&1; then
    tail -20 /tmp/expat-make.log; exit 1
fi
tail -1 /tmp/expat-make.log

ARCHIVE="lib/.libs/libexpat.a"
if [ ! -f "${ARCHIVE}" ]; then
    echo "libexpat build failed: ${ARCHIVE} not found" >&2
    exit 1
fi

cd - >/dev/null
echo "libexpat ready at third-party/graphviz/expat/src/current/${ARCHIVE}"
