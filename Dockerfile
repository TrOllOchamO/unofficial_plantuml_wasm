# syntax=docker/dockerfile:1
#
# Official BUILD + TEST toolchain image of the project (byte-identical
# PlantUML → WASM). Driven by the Makefile: `make build
# CONFIG=configs/<name>.properties` produces dist/<name>/plantuml.wasm,
# `make test` measures the `full` build against the CLI refs.
#
# Reproducibility: everything is pinned (JDK 25.0.5, TeaVM 0.13.1+patch, emsdk
# 5.0.6, typst 0.15.1, PlantUML 1.2026.6 jar sha256, DejaVu 2.37-8).
# NO binary is committed: the C modules (third-party/*-emcc.wasm) are REBUILT
# from the vendored source by Build.java --native, with the pinned emsdk
# (deterministic emcc: byte-identical rebuilds). emsdk also provides
# `wasm-merge`.

########################################################################
# Stage 1 - patched TeaVM (tag 0.13.1 + WASI patch) → local Maven repo.
# Isolated because (a) heavy, cacheable build; (b) TeaVM's gradle wants
# a JDK ≤ 21.
########################################################################
FROM docker.io/library/eclipse-temurin:21.0.13_9-jdk@sha256:0a3f329821dcadf54b2a3033a15e2e9f007069a9db43d7f51897e6b80e726b07 AS teavm
RUN apt-get update && apt-get install -y --no-install-recommends git ca-certificates \
    && rm -rf /var/lib/apt/lists/*
# Every file copied from the repository is listed in IMAGE_INPUTS (Makefile),
# which tags the image.
COPY patches/teavm/teavm-0.13.1-wasi.patch /tmp/teavm.patch
RUN git clone --depth 1 --branch 0.13.1 https://github.com/konsoletyper/teavm.git /tmp/teavm \
    && cd /tmp/teavm \
    && git apply /tmp/teavm.patch \
    && ./gradlew --no-daemon -x test publishToMavenLocal \
    && sha256sum /tmp/teavm.patch | cut -d' ' -f1 > /teavm-seed-id \
    && rm -rf /tmp/teavm /root/.gradle

########################################################################
# Stage 2 - project build + test. JDK 25: `Double.toString` parity
# (Schubfach) between the reference CLI and the RyuDouble port compiled
# into the wasm. Exactly 25.0.5, the release the OpenJDK ports
# (patches/upstream/openjdk-jdk25u-jdk-25.0.5-ga) and the C modules
# (FreeType 2.14.3, zlib 1.3.2, libjpeg) are taken from: the reference CLI
# runs on it, and an update changes outputs (Build.java refuses another).
########################################################################
FROM docker.io/library/eclipse-temurin:25.0.5_8-jdk@sha256:b8705e936964c228dfce359e63dbf08f6c69cb380ed1d576b1f6b1064f15567d

ENV DEBIAN_FRONTEND=noninteractive
# zstd: data.tar.zst of the Ubuntu .deb files (font extraction for the
# ApiByteCases fonts case).
# autoconf/automake/libtool/bison/pkg-config/m4: tooling to rebuild the C
# modules (third-party/*/build-emcc.sh) from the vendored source - freetype
# (autoconf+libtool), graphviz (bison+make). NO binary is committed: the
# *-emcc.wasm modules are built INSIDE the container, from pinned source +
# pinned emsdk.
RUN apt-get update && apt-get install -y --no-install-recommends \
      maven git curl ca-certificates zip unzip xz-utils zstd \
      build-essential python3 fontconfig \
      autoconf automake libtool pkg-config bison m4 \
    && rm -rf /var/lib/apt/lists/*

# Typst, the host the test harness renders our side with (prebuilt binary,
# sha-pinned).
ARG TYPST_VERSION=0.15.1
RUN set -e; cd /tmp; \
    curl -fsSL -o typst.tar.xz "https://github.com/typst/typst/releases/download/v${TYPST_VERSION}/typst-x86_64-unknown-linux-musl.tar.xz"; \
    echo "a6d077d0a95eed5a2eba715b2dae06be954f624ccbf85758a03f389ded33118c  typst.tar.xz" | sha256sum -c -; \
    tar -xJf typst.tar.xz; \
    install -m755 typst-x86_64-unknown-linux-musl/typst /usr/local/bin/typst; \
    rm -rf typst.tar.xz typst-x86_64-unknown-linux-musl

# Patched TeaVM (from stage 1).
COPY --from=teavm /root/.m2/repository/org/teavm /root/.m2/repository/org/teavm
COPY --from=teavm /teavm-seed-id /opt/teavm-seed-id

# emsdk 5.0.6: emcc (compiles the third-party/* C modules) + wasm-merge
# (Binaryen, the postprocess multi-memory merge). Pinned version: byte
# identity (through the RENDER) depends on it.
RUN git clone https://github.com/emscripten-core/emsdk.git /opt/emsdk \
    && cd /opt/emsdk && ./emsdk install 5.0.6 && ./emsdk activate 5.0.6
ENV EMSDK=/opt/emsdk \
    WASM_MERGE=/opt/emsdk/upstream/bin/wasm-merge \
    PLANTUML_WASM_CONTAINER=1
# PLANTUML_WASM_CONTAINER=1: the build guard marker (build-tools/Build.java).
# This project only builds inside this image (pinned toolchain); Build.java
# refuses outside the container. Do NOT reproduce this marker elsewhere
# (that would reopen the drift).

# Pre-fetch ASM 9.8 (→ ~/.m2). The StripPlantumlDriver bootstrap (at build
# time) compiles/runs the ASM patchers BEFORE mvn; it needs ASM already
# present. `cd /tmp`: outside the pom (otherwise Maven resolves the `system`
# patched-jar dependency, which does not exist yet).
RUN cd /tmp \
    && mvn -q dependency:get -Dartifact=org.ow2.asm:asm:9.8 \
    && mvn -q dependency:get -Dartifact=org.ow2.asm:asm-tree:9.8 \
    && mvn -q dependency:get -Dartifact=org.ow2.asm:asm-analysis:9.8

# flex + libexpat1-dev: build of the NATIVE dot 14.1.5 (third-party/graphviz/
# build-native.sh, the make refs target) from the same vendored source as the
# emcc module. DELIBERATELY a late layer: changing the initial apt would
# invalidate the heavy layers (emsdk).
RUN apt-get update && apt-get install -y --no-install-recommends flex libexpat1-dev \
    && rm -rf /var/lib/apt/lists/*

# xelatex + Latin Modern: reference measurement of the -tlatex (TikZ)
# outputs. The refs target (GenRefs FORMAT=latex) invokes the CLI whose
# StringBounderTikz spawns xelatex; the latex refs depend on it. The WASM
# itself never spawns xelatex (measurement reproduced by the harfbuzz module
# and the embedded XeTeX). Late layer, like flex, to avoid invalidating the
# emsdk layers.
RUN apt-get update && apt-get install -y --no-install-recommends \
        texlive-xetex texlive-latex-extra lmodern \
    && rm -rf /var/lib/apt/lists/*

# pdftoppm (poppler): rasterizes the -tpdf outputs for the multi-format
# gallery (preview + per-page pixel diff). DEV-only tool (make gallery), the
# build does not depend on it. Late layer, like flex/texlive.
RUN apt-get update && apt-get install -y --no-install-recommends poppler-utils \
    && rm -rf /var/lib/apt/lists/*

# WebAssembly runtimes for `make runtimes` (tests/RuntimeCases.java): each
# one renders the same requests, byte-compared with the CLI refs. Test-only:
# none of them reaches a wasm. Prebuilt and source archives, sha-pinned.
# Late layer, like texlive.
ARG WASMTIME_VERSION=43.0.1
ARG WASMER_VERSION=7.5.0
ARG WASM3_VERSION=0.9.1-beta.1
ARG NODE_VERSION=26.13.1
RUN set -e; R=/opt/wasm-runtimes; mkdir -p $R/wasmtime $R/wasmer $R/wasm3 $R/node; cd /tmp; \
    curl -fsSL -o wasmtime.tar.xz "https://github.com/bytecodealliance/wasmtime/releases/download/v${WASMTIME_VERSION}/wasmtime-v${WASMTIME_VERSION}-x86_64-linux-c-api.tar.xz"; \
    curl -fsSL -o wasmer.tar.gz "https://github.com/wasmerio/wasmer/releases/download/v${WASMER_VERSION}/wasmer-linux-amd64.tar.gz"; \
    curl -fsSL -o wasm3.tar.gz "https://github.com/wasm3/wasm3/archive/refs/tags/v${WASM3_VERSION}.tar.gz"; \
    curl -fsSL -o node.tar.xz "https://nodejs.org/dist/v${NODE_VERSION}/node-v${NODE_VERSION}-linux-x64.tar.xz"; \
    printf '%s\n' \
      "794a65220cf8de8903c367c938d156b0f894be60aaff35c02329e09792ecf927  wasmtime.tar.xz" \
      "23f99818deaad93859f8bb8292af81f0c39f25aea19eaccfb72fc7c9e8a3fae9  wasmer.tar.gz" \
      "378f0c815f9cbacb372661804366ae4c90e819e2c2b23f6aa609d3d05ae5d8af  wasm3.tar.gz" \
      "5c063e46bab0fbc1c17cc445d7ff129cbdcd0471be6ed83b6ab864f8143bc864  node.tar.xz" | sha256sum -c -; \
    tar -xJf wasmtime.tar.xz -C $R/wasmtime --strip-components=1; \
    tar -xzf wasmer.tar.gz -C $R/wasmer include lib/libwasmer.a; \
    tar -xzf wasm3.tar.gz -C $R/wasm3 --strip-components=1; \
    tar -xJf node.tar.xz -C $R/node --strip-components=1; \
    rm -f wasmtime.tar.xz wasmer.tar.gz wasm3.tar.gz node.tar.xz

# World-readable Maven seed: runs execute with the HOST uid (Makefile, no
# root-owned artifacts) and a persistent mounted HOME; /root/.m2 is
# unreadable to them. The first run copies this seed (patched TeaVM + ASM)
# into its ~/.m2 - see the Makefile SEED.
RUN cp -r /root/.m2/repository /opt/m2-seed && cp /opt/teavm-seed-id /opt/m2-seed/.teavm-seed-id && chmod -R a+rX /opt/m2-seed

# --- This image = TOOLCHAIN ONLY (no source, no baked build) -----------------
# The build happens at `docker run` with the SOURCE MOUNTED (-v $(pwd):/work),
# through Build.java --native: fonts + C modules (vendored source, cached) +
# TeaVM + postprocess. That way target/ + *.emcc.wasm + the wasm persist on
# the host between runs (incremental build), and NO binary is committed.
# Single all-Java entry point (the old build.sh was ported into Build.java).
# See README.md.
WORKDIR /work

# The image runs with the HOST uid (podman --userns=keep-id, docker --user)
# and a persistent HOME on the bind mount: baked here so the Makefile need not
# repeat them.
# The JVM derives user.home from /etc/passwd, not $HOME - hence the tool option.
ENV HOME=/work/.cache/container-home \
    JAVA_TOOL_OPTIONS=-Duser.home=/work/.cache/container-home

# Entrypoint: seed ~/.m2 from the baked repository (TeaVM patched + ASM) on
# first run, then exec the task. Keeps every Makefile task down to its
# actual command.
RUN printf '%s\n' '#!/bin/sh' \
    'REPO="$HOME/.m2/repository"; mkdir -p "$REPO"' \
    '# TeaVM jars carry a fixed version string, so a changed patch is invisible' \
    '# to Maven and to cp -rn no-clobber: drop the patched artifacts whenever the' \
    '# seed id (sha of the teavm patch) differs from what seeded this cache.' \
    'if [ -f /opt/m2-seed/.teavm-seed-id ] && ! cmp -s /opt/m2-seed/.teavm-seed-id "$REPO/.teavm-seed-id"; then' \
    '  echo "[with-m2-seed] teavm patch changed -> refreshing cached jars"; rm -rf "$REPO/org/teavm";' \
    'fi' \
    'cp -rn /opt/m2-seed/. "$REPO/" 2>/dev/null || true' \
    'cp -f /opt/m2-seed/.teavm-seed-id "$REPO/.teavm-seed-id" 2>/dev/null || true' \
    'exec "$@"' > /usr/local/bin/with-m2-seed && chmod +x /usr/local/bin/with-m2-seed
ENTRYPOINT ["/usr/local/bin/with-m2-seed"]
CMD ["java", "build-tools/Build.java"]
