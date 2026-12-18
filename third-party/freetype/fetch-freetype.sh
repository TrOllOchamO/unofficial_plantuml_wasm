#!/bin/sh
# PROVENANCE: our own fetch script (pinned upstream download). Category: GLUE (build).
# Fetch FreeType sources locally. Same convention as fetch-graphviz.sh : no
# global install, no package manager - the tarball lands under third-party/freetype/dl/
# and the unpacked tree under third-party/freetype/src/current/.
#
# Version 2.14.3 (2026-03-22): the FreeType the reference JDK (Temurin
# 25.0.5) bundles and links (lib/libfreetype.so, its
# legal/java.desktop/freetype.md), so glyphs rasterize as the CLI's do.

set -e
cd "$(dirname "$0")"

FREETYPE_VERSION=2.14.3
TARBALL="freetype-${FREETYPE_VERSION}.tar.xz"
# The savannah master mirror first: download.savannah.gnu.org redirects to a
# random mirror (some are stale or broken). The sha256 pin makes them equivalent.
URLS="https://download-mirror.savannah.gnu.org/releases/freetype/${TARBALL} https://download.savannah.gnu.org/releases/freetype/${TARBALL}"

mkdir -p dl src

if [ ! -d "src/freetype-${FREETYPE_VERSION}" ]; then
    if [ ! -f "dl/${TARBALL}" ]; then
        for URL in $URLS; do
            echo "[fetch] ${URL}"
            curl -fL "${URL}" -o "dl/${TARBALL}.part" && mv "dl/${TARBALL}.part" "dl/${TARBALL}" && break
        done
        rm -f "dl/${TARBALL}.part"
        [ -f "dl/${TARBALL}" ] || { echo "error: ${TARBALL}: no mirror answered" >&2; exit 1; }
    fi
    # Integrity: pinned sha256; corrupted local tarball or a moved upstream = failure.
    echo "36bc4f1cc413335368ee656c42afca65c5a3987e8768cc28cf11ba775e785a5f  dl/${TARBALL}" | sha256sum -c - >/dev/null 2>&1 || {
        echo "error: sha256 of dl/${TARBALL} != pinned 36bc4f1cc413335368ee656c42afca65c5a3987e8768cc28cf11ba775e785a5f (did upstream move?)" >&2
        exit 1
    }
    echo "[extract] dl/${TARBALL} -> src/"
    tar -xJf "dl/${TARBALL}" -C src
else
    echo "[skip] src/freetype-${FREETYPE_VERSION} already present"
fi

ln -sfn "freetype-${FREETYPE_VERSION}" src/current
echo "freetype source tree ready at src/current/ -> freetype-${FREETYPE_VERSION}"
