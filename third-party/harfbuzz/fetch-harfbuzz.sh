#!/bin/sh
# PROVENANCE: our own fetch script (pinned upstream download). Category: GLUE (build).
# Fetch HarfBuzz sources locally (sha256-pinned tarball). No global install.
#
# WHY HarfBuzz: PlantUML's -tlatex/TikZ output measures every text string by
# shelling out to a live `xelatex` process (LatexManager.getWidthHeightDepth
# via ProcessBuilder), which WASI cannot spawn. But the measured box
# width/height/depth is a PURE function of the font shaping, and XeTeX shapes
# text through HarfBuzz internally. Probed byte-exact: hb-shape of Latin
# Modern reproduces xelatex's \the\wd0 (kerning GPOS + ligatures GSUB), and
# glyph extents reproduce \the\ht0/\the\dp0. So we compile HarfBuzz to wasm
# and replace the subprocess with an in-module measurement (parity by
# construction, HarfBuzz being XeTeX's own shaper). No ICU/FreeType needed:
# HarfBuzz's hb-ot backend reads the OpenType tables directly.

set -e
cd "$(dirname "$0")"

HB_VERSION=14.2.0
TARBALL="harfbuzz-${HB_VERSION}.tar.xz"
URL="https://github.com/harfbuzz/harfbuzz/releases/download/${HB_VERSION}/${TARBALL}"
SHA256=94017020f96d025bb66ae91574e4cf334bcad23e8175a8a40565b3721bc2eaff

mkdir -p dl src

if [ ! -d "src/harfbuzz-${HB_VERSION}" ]; then
    if [ ! -f "dl/${TARBALL}" ]; then
        echo "[fetch] ${URL}"
        curl -fL "${URL}" -o "dl/${TARBALL}"
    fi
    echo "${SHA256}  dl/${TARBALL}" | sha256sum -c - >/dev/null 2>&1 || {
        echo "error: sha256 of dl/${TARBALL} != pinned ${SHA256} (upstream moved?)" >&2
        exit 1
    }
    echo "[extract] dl/${TARBALL} -> src/"
    tar -xJf "dl/${TARBALL}" -C src
    ln -sfn "harfbuzz-${HB_VERSION}" src/current
else
    echo "[skip] src/harfbuzz-${HB_VERSION} already present"
fi
