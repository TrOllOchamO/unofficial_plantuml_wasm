#!/bin/sh
# PROVENANCE: our own fetch script (pinned prebuilt download). Category: GLUE (build).
# Fetch the PREBUILT wasmtime C-API (bytecodealliance/wasmtime) for the native
# debug tool `wasmdbg` (build-wasmdbg.sh). Prebuilt binary fetched sha-pinned,
# like emsdk: the host stays 100% C, no Rust toolchain required. Does NOT
# enter the shipped wasm (outside the gate's VendorCheck). LINUX x86_64
# (container target).
set -e
cd "$(dirname "$0")"
VER="${WASMTIME_VER:-43.0.1}"
URL="https://github.com/bytecodealliance/wasmtime/releases/download/v${VER}/wasmtime-v${VER}-x86_64-linux-c-api.tar.xz"
mkdir -p dl
if [ ! -f "dl/wasmtime-capi-${VER}.tar.xz" ]; then
    echo "[fetch] ${URL}"
    curl -fL "${URL}" -o "dl/wasmtime-capi-${VER}.tar.xz"
fi
echo "794a65220cf8de8903c367c938d156b0f894be60aaff35c02329e09792ecf927  dl/wasmtime-capi-${VER}.tar.xz" | sha256sum -c - >/dev/null 2>&1 || {
echo "error: sha256 of dl/wasmtime-capi-${VER}.tar.xz != pinned (upstream/platform?)" >&2
exit 1
}
rm -rf src/current && mkdir -p src/current
D="wasmtime-v${VER}-x86_64-linux-c-api"
tar -xJf "dl/wasmtime-capi-${VER}.tar.xz" -C /tmp "${D}/include" "${D}/lib"
cp -r "/tmp/${D}/include" "/tmp/${D}/lib" src/current/
rm -rf "/tmp/${D}"
echo "=== fetched wasmtime ${VER} C-API (include + lib) ==="
