#!/bin/sh
# PROVENANCE: our own fetch script (pinned upstream download). Category: GLUE (build).
# Fetch the four Latin Modern OpenType faces (sha256-pinned) baked into the
# LaTeX measurement module. These are the DEFAULT text fonts of a fontspec
# document (\documentclass[tikz]{standalone}), and the exact files the test
# image's xelatex uses (byte-identical to the Debian `lmodern` package), so
# the embedded shaping matches the reference measurement.
#
# License: GUST Font License (GFL), an LPPL-like free license permitting
# embedding and redistribution.
set -e
cd "$(dirname "$0")"
mkdir -p lmodern
# Fixed CTAN mirrors first: the mirrors.ctan.org redirector picks a random
# mirror, and some serve an incomplete certificate chain (curl rc=60). The
# sha256 pin makes every mirror equivalent.
MIRRORS="https://ftp.gwdg.de/pub/ctan https://ctan.math.illinois.edu https://mirrors.mit.edu/CTAN https://mirrors.ctan.org"
LM="fonts/lm/fonts/opentype/public/lm"

fetch() {  # name sha256
    if [ ! -f "lmodern/$1.otf" ]; then
        echo "[fetch] $1.otf"
        for m in $MIRRORS; do
            curl -sfL "$m/$LM/$1.otf" -o "lmodern/$1.otf.part" && mv "lmodern/$1.otf.part" "lmodern/$1.otf" && break
            echo "[fetch]   $m failed, next mirror" >&2
        done
        rm -f "lmodern/$1.otf.part"
        [ -f "lmodern/$1.otf" ] || { echo "error: $1.otf: no CTAN mirror answered" >&2; exit 1; }
    fi
    echo "$2  lmodern/$1.otf" | sha256sum -c - >/dev/null 2>&1 || {
        echo "error: sha256 of lmodern/$1.otf != pinned $2 (upstream moved?)" >&2
        exit 1
    }
}

fetch lmroman10-regular    1aa18cfefa58132c52ce5de70db1fd1154201c19cd2b2cdaffba4906a33e6852
fetch lmroman10-bold       102fe06c430a8b681b2bf6876b7cd967ae4d47b4b6b41d915eb7913b726d9fb1
fetch lmroman10-italic     c1fce25075567bb8dbf2151658c3b442690041db17a2d49fc9e55905ea5b7169
fetch lmroman10-bolditalic c37a28eed7a6e03f792b98b5e5f637b2fcda378bb4855f99284f1a88fe35f124
echo "latin modern faces fetched"
