#!/bin/sh
# PROVENANCE: our own fetch script (pinned upstream download). Category: GLUE (build).
# Fetch FreeType sources locally. Same convention as fetch-graphviz.sh : no
# global install, no package manager - the tarball lands under third-party/freetype/dl/
# and the unpacked tree under third-party/freetype/src/current/.
#
# Version 2.13.3 (2024-08-12) - latest stable from savannah, ships with
# TT_USE_BYTECODE_INTERPRETER enabled by default and the v40 interpreter
# that JDK 8+ on Debian/Ubuntu links against (system libfreetype.so.6).

set -e
cd "$(dirname "$0")"

FREETYPE_VERSION=2.13.3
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
    echo "0550350666d427c74daeb85d5ac7bb353acba5f76956395995311a9c6f063289  dl/${TARBALL}" | sha256sum -c - >/dev/null 2>&1 || {
        echo "error: sha256 of dl/${TARBALL} != pinned 0550350666d427c74daeb85d5ac7bb353acba5f76956395995311a9c6f063289 (did upstream move?)" >&2
        exit 1
    }
    echo "[extract] dl/${TARBALL} -> src/"
    tar -xJf "dl/${TARBALL}" -C src
else
    echo "[skip] src/freetype-${FREETYPE_VERSION} already present"
fi

ln -sfn "freetype-${FREETYPE_VERSION}" src/current
echo "freetype source tree ready at src/current/ -> freetype-${FREETYPE_VERSION}"
