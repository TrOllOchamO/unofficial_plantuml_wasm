#!/bin/sh
# PROVENANCE: our own fetch script (pinned upstream download). Category: GLUE (build).
# Fetch Graphviz sources locally. No global install, no package manager.
# Version 14.1.5 (2026-04-12) - latest stable, aligned on viz-js v3.

set -e
cd "$(dirname "$0")"

GRAPHVIZ_VERSION=14.1.5
TARBALL="graphviz-${GRAPHVIZ_VERSION}.tar.xz"
URL="https://gitlab.com/api/v4/projects/4207231/packages/generic/graphviz-releases/${GRAPHVIZ_VERSION}/${TARBALL}"

mkdir -p dl src

if [ ! -d "src/graphviz-${GRAPHVIZ_VERSION}" ]; then
    if [ ! -f "dl/${TARBALL}" ]; then
        echo "[fetch] ${URL}"
        curl -fL "${URL}" -o "dl/${TARBALL}"
    fi
    # Integrity: pinned sha256; corrupted local tarball or a moved upstream = failure.
    echo "b017378835f7ca12f1a3f1db5c338d7e7af16b284b7007ad73ccec960c1b45b3  dl/${TARBALL}" | sha256sum -c - >/dev/null 2>&1 || {
        echo "error: sha256 of dl/${TARBALL} != pinned b017378835f7ca12f1a3f1db5c338d7e7af16b284b7007ad73ccec960c1b45b3 (did upstream move?)" >&2
        exit 1
    }
    echo "[extract] dl/${TARBALL} -> src/"
    tar -xJf "dl/${TARBALL}" -C src
else
    echo "[skip] src/graphviz-${GRAPHVIZ_VERSION} already present"
fi

ln -sfn "graphviz-${GRAPHVIZ_VERSION}" src/current
echo "graphviz source tree ready at src/current/ -> graphviz-${GRAPHVIZ_VERSION}"
