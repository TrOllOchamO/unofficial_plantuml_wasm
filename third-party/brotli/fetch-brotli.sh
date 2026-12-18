#!/bin/sh
# PROVENANCE: our own fetch script (pinned upstream download). Category: GLUE (build).
# Fetch the brotli C sources (google/brotli v1.1.0) into third-party/brotli/src/current/.
#
# TWO uses:
#  - wasm DECODER (build-emcc.sh): c/common + c/dec compiled to wasm to
#    decompress the embedded resources at runtime (brotli-compressed stdlib
#    .spm / fonts / emoji; the pure-Java org.brotli port fails under TeaVM).
#  - native CLI ENCODER (build-brotli-cli.sh): c/common + c/enc + c/dec +
#    c/tools/brotli.c compiled as a host binary to COMPRESS the resources at
#    build time (byte-identical to the Python brotli module with -q 11 -w 22).
#
# Pinned version v1.1.0 (stable tag). We extract all of c/ (common+dec+enc+
# include+tools) from the release tarball.
set -e
cd "$(dirname "$0")"
REF="${BROTLI_REF:-v1.1.0}"
VER="${REF#v}"
URL="https://github.com/google/brotli/archive/refs/tags/${REF}.tar.gz"
mkdir -p dl
if [ ! -f "dl/brotli-${VER}.tar.gz" ]; then
    echo "[fetch] ${URL}"
    curl -fL "${URL}" -o "dl/brotli-${VER}.tar.gz"
fi
# Integrity: pinned sha256; corrupted local tarball or a moved upstream = failure.
echo "e720a6ca29428b803f4ad165371771f5398faba397edf6778837a18599ea13ff  dl/brotli-${VER}.tar.gz" | sha256sum -c - >/dev/null 2>&1 || {
echo "error: sha256 of dl/brotli-${VER}.tar.gz != pinned e720a6ca29428b803f4ad165371771f5398faba397edf6778837a18599ea13ff (did upstream move?)" >&2
exit 1
}
rm -rf src/current && mkdir -p src/current
echo "[extract] c/{common,dec,enc,include,tools} -> src/current/"
tar -xzf "dl/brotli-${VER}.tar.gz" -C /tmp "brotli-${VER}/c"
cp -r "/tmp/brotli-${VER}/c/"* src/current/
rm -rf "/tmp/brotli-${VER}"
echo "=== fetched brotli ${REF} sources (common+dec+enc+include+tools) ==="
ls src/current
