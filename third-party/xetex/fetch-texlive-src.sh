#!/bin/sh
# PROVENANCE: our own fetch script (pinned upstream download). Category: GLUE (build).
# Fetch the TeX Live 2025 sources (branch2025 pinned by commit) for the
# embedded XeTeX measurement engine (math x latex byte-parity, task #22).
# XeTeX IS the engine behind the reference `xelatex` of the container: it is
# the only way to reproduce text-inside-formula metrics (\ , \text{}, \mbox{})
# that come from the TU-encoding OpenType text fonts (Latin Modern), where
# pdfTeX (TFM cm fonts) diverges by 0.0033pt per space.
#
# Usage: fetch-texlive-src.sh <dest-dir>   (extracts once, idempotent)
# Extracted subset: texk/web2c texk/kpathsea build-aux
#   libs/{zlib,libpng,freetype2,harfbuzz,graphite2,icu,teckit,pplib}
# + full madler zlib 1.3.1 (the vendored ../zlib is the JDK deflate-only
# subset; TeX needs inflate for gzipped .fmt).
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
DEST="${1:?dest dir}"
COMMIT=143f1723353b20202645f241db429b080a8adcdf
TL_SHA=b9f659486ca9c2964c8f74a4257c3e7697358b93034509e87d144b08b55cf12f
ZL_SHA=17e88863f3600672ab49182f217281b6fc4d3c762bde361935e436a95214d05c

mkdir -p "$HERE/dl"
fetch() {  # url out sha256
    if [ ! -f "$HERE/dl/$2" ]; then
        echo "[fetch] $2"
        curl -fL "$1" -o "$HERE/dl/$2"
    fi
    echo "$3  $HERE/dl/$2" | sha256sum -c - >/dev/null 2>&1 || {
        echo "error: sha256 of dl/$2 != pinned (upstream moved?)" >&2; exit 1; }
}
fetch "https://codeload.github.com/TeX-Live/texlive-source/tar.gz/${COMMIT}" \
      texlive-source-branch2025.tar.gz "$TL_SHA"
fetch "https://github.com/madler/zlib/archive/refs/tags/v1.3.1.tar.gz" \
      zlib-1.3.1.tar.gz "$ZL_SHA"

if [ ! -d "$DEST/texk/web2c" ]; then
    mkdir -p "$DEST"
    tar -xzf "$HERE/dl/texlive-source-branch2025.tar.gz" -C "$DEST" --strip-components=1 \
        --wildcards '*/texk/web2c' '*/texk/kpathsea' '*/build-aux' \
        '*/libs/zlib' '*/libs/libpng' '*/libs/freetype2' '*/libs/harfbuzz' \
        '*/libs/graphite2' '*/libs/icu' '*/libs/teckit' '*/libs/pplib'
    mkdir -p "$DEST/zlib-full"
    tar -xzf "$HERE/dl/zlib-1.3.1.tar.gz" -C "$DEST/zlib-full" --strip-components=1
fi
echo "[fetch-texlive-src] OK (commit ${COMMIT}) -> $DEST"
