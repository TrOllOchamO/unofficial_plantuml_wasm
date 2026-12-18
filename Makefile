# PROVENANCE: our own build launcher. Category: GLUE (build).
#
# The single place that says how the pinned toolchain image is run: one line
# per task. HOME, the Maven seed and the workdir are baked into the image
# (Dockerfile), so a task is just its command. `make V=1 <target>` prints the
# container commands.
#
# Engine: podman when installed, docker otherwise (override: ENGINE=docker).
# Produced files belong to you: podman maps your uid into the container
# (--userns=keep-id), docker runs as your uid (--user).

SHELL  := /bin/bash
ENGINE ?= $(shell command -v podman >/dev/null 2>&1 && echo podman || { command -v docker >/dev/null 2>&1 && echo docker; })
# The image is tagged with the hash of what it is built from (the Dockerfile
# and the files it copies): a change there (an edit, another checkout) gets
# its own image instead of reusing a stale one.
IMAGE_INPUTS := Dockerfile patches/teavm/teavm-0.13.1-wasi.patch
IMAGE  := plantuml-wasm-toolchain:$(shell cat $(IMAGE_INPUTS) | { sha256sum 2>/dev/null || shasum -a 256; } | cut -c1-12)
ifeq ($(ENGINE),podman)
USERNS := --userns=keep-id
else
USERNS := --user $(shell id -u):$(shell id -g)
endif
# The wasm the tests measure (test, api, cli-args, formats, gallery).
WASM   ?= dist/full/plantuml.wasm
# `make build configs/x.properties` = `make build CONFIG=configs/x.properties`.
CONFIG ?= $(filter %.properties,$(MAKECMDGOALS))
Q      := $(if $(V),,@)
# CPUS=2-7: the tasks run on those cores only, the others stay free for you
# (taskset inside the container: rootless podman cannot limit the cores).
PIN    := $(if $(CPUS),taskset -c $(CPUS) )
RUN     = $(ENGINE) run --rm $(USERNS) -v "$(CURDIR)":/work -w /work -e PLANTUML_WASM=$(WASM)
# The image sets JAVA_TOOL_OPTIONS (user.home on the bind mount) and every
# JVM announces it on stderr: filtered out, output order and exit status kept.
# Every family/format of tests/refs.matrix through the CLI, in one process
# (GenRefs skips the refs fresher than their inputs unless FORCE=1).
REFS_LOOP = java tests/GenRefs.java --matrix
IN     := $(Q)set -o pipefail; {
OUT    := 2>&1 1>&3 | { grep --line-buffered -v '^Picked up JAVA_TOOL_OPTIONS:' || true; } >&2; } 3>&1

.DEFAULT_GOAL := help
.PHONY: help toolchain image image-name build dev config list license-review need-config need-wasm need-refs test api locales cli-args formats gallery refs refs-all runtimes check-assets shell \
        $(filter %.properties,$(MAKECMDGOALS)) $(if $(filter list,$(MAKECMDGOALS)),$(filter-out list,$(MAKECMDGOALS)))

help:
	@echo "make image                      rebuild the toolchain image (built automatically when the Dockerfile changes)"
	@echo "make build CONFIG=<file>        build a wasm -> dist/<name>/   (or: make build <file>)"
	@echo "make dev   CONFIG=<file>        same, faster build, debug names kept"
	@echo "make config CONFIG=<file>       every setting of a configuration, as the build reads it"
	@echo "make list [themes|fonts|stdlib|locales]  the names a configuration can use, with license and authors"
	@echo "make test | formats | gallery   compare WASM (default $(WASM)) with the PlantUML CLI"
	@echo "make runtimes [ALL=1]           the same WASM on every pinned wasm engine, against the CLI"
	@echo "make shell                      a shell in the toolchain image"
	@echo "CPUS=2-7 (any target)           run the tasks on those cores only"
	@echo "configurations: $(wildcard configs/*.properties)"

# Every container task needs the engine and the image of this Dockerfile:
# built when missing (first use, or a changed Dockerfile).
toolchain:
	@[ -n "$(ENGINE)" ] || { echo "error: neither podman nor docker is installed" >&2; exit 2; }
	@$(ENGINE) image inspect $(IMAGE) >/dev/null 2>&1 || { \
	  echo "Building the toolchain image $(IMAGE) ($(ENGINE)): slow the first time..."; \
	  $(ENGINE) build -t $(IMAGE) . ; }

# The image name, for projects that run their own tasks in it.
image-name:
	@echo $(IMAGE)

# Rebuild the toolchain image, layers cached (e.g. to refresh a download).
image:
	@[ -n "$(ENGINE)" ] || { echo "error: neither podman nor docker is installed" >&2; exit 2; }
	$(Q)$(ENGINE) build -t $(IMAGE) .

need-config: toolchain
	@[ -n "$(CONFIG)" ] || { echo "usage: make $(firstword $(MAKECMDGOALS)) CONFIG=configs/<name>.properties"; \
	  echo "configurations:"; for f in configs/*.properties; do \
	  printf '  %-40s %s\n' "$$f" "$$(head -1 "$$f" | sed 's/^# *[^:]*: *//')"; done; exit 2; } >&2
	@[ -f "$(CONFIG)" ] || { echo "error: $(CONFIG): no such file" >&2; exit 2; }

# The commit the build comes from, for the license report: "<sha> clean|dirty
# <origin url>", read on the host. In the container, git cannot read a
# submodule, whose .git file points outside the mount.
HOST_GIT = $(shell sha=$$(git rev-parse HEAD 2>/dev/null) && url=$$(git config --get remote.origin.url) \
  && state=$$([ -z "$$(git status --porcelain 2>/dev/null)" ] && echo clean || echo dirty) && echo "$$sha $$state $$url")

# Build the configuration CONFIG (a .properties path) -> dist/<file name>/.
build: need-config
	$(IN) $(RUN) $(if $(OPT),-e OPT=$(OPT)) -e HOST_GIT="$(HOST_GIT)" $(IMAGE) $(PIN)java build-tools/Build.java --native --online -q $(CONFIG) $(OUT)

# Same, faster: TeaVM SIMPLE optimization, wasm name section kept (debugging).
dev: need-config
	$(IN) $(RUN) -e OPT=SIMPLE -e RELEASE=0 $(IMAGE) $(PIN)java build-tools/Build.java --native --online -q $(CONFIG) $(OUT)

# Every axis of CONFIG as the build resolves it (nothing is built).
config: need-config
	$(IN) $(RUN) $(IMAGE) $(PIN)java build-tools/Build.java --show $(CONFIG) $(OUT)

# The names the list-valued keys accept, with license and authors:
# make list [themes|fonts|stdlib|locales]
list: toolchain
	$(IN) $(RUN) $(IMAGE) $(PIN)java build-tools/Build.java --list $(filter-out list,$(MAKECMDGOALS)) $(OUT)

# What the measuring targets need, produced when missing: the wasm, built
# (incrementally) from configs/<name>.properties when WASM is
# dist/<name>/plantuml.wasm, and the CLI refs, generated where missing or
# older than their source.
need-wasm: toolchain
	@c=configs/$(patsubst dist/%/plantuml.wasm,%,$(WASM)).properties; \
	if [ -f "$$c" ]; then $(MAKE) --no-print-directory build CONFIG=$$c; \
	elif [ ! -f "$(WASM)" ]; then echo "error: $(WASM) is missing and there is no $$c to build it from" >&2; exit 2; fi

need-refs: toolchain
	$(IN) $(RUN) $(IMAGE) $(PIN)sh -c 'sh third-party/graphviz/build-native.sh && $(REFS_LOOP)' $(OUT)

# Byte identity of WASM against the CLI refs (corpus + API cases).
test: need-wasm need-refs
	$(IN) $(RUN) -e IMAGES=1 $(IMAGE) $(PIN)sh -c 'sh third-party/graphviz/build-native.sh && java tests/MeasureAll.java' $(OUT)

api: need-wasm
	$(IN) $(RUN) $(IMAGE) $(PIN)sh -c 'sh third-party/graphviz/build-native.sh && java tests/ApiByteCases.java' $(OUT)

# The locale-sensitive JDK behavior (dates, numbers, case) against the JVM.
locales: need-wasm
	$(IN) $(RUN) $(IMAGE) $(PIN)java tests/LocaleCases.java $(OUT)

cli-args: need-wasm
	$(IN) $(RUN) $(IMAGE) $(PIN)java tests/CliArgsCases.java $(OUT)

# Every family x format pair that has refs.
formats: need-wasm need-refs
	$(IN) $(RUN) -e IMAGES=1 $(IMAGE) $(PIN)java tests/MeasureFormats.java $(OUT)

# Side-by-side PDFs (source / wasm / CLI) -> target/gallery/.
gallery: need-wasm need-refs
	$(IN) $(RUN) $(IMAGE) $(PIN)java tests/GenGallery.java $(OUT)

# The same wasm on wasmtime, wasmer, wasm3, Node and Typst (versions pinned
# in the Dockerfile), each byte-compared with the CLI refs. ALL=1: every
# corpus case with a ref instead of one per subsystem.
runtimes: need-wasm need-refs
	$(IN) $(RUN) $(if $(ALL),-e ALL=$(ALL)) $(IMAGE) $(PIN)java tests/RuntimeCases.java $(OUT)

# Regenerate the refs of one family: make refs FAM=state-diagram [FORMAT=png]
refs: toolchain
	$(IN) $(RUN) -e FORCE=1 -e FORMAT=$(or $(FORMAT),svg) $(IMAGE) $(PIN)sh -c 'sh third-party/graphviz/build-native.sh && java tests/GenRefs.java $(or $(FAM),sequence-diagram)' $(OUT)

# Generate every ref listed in tests/refs.matrix (once after a clone).
refs-all: toolchain
	$(IN) $(RUN) -e FORCE=1 $(IMAGE) $(PIN)sh -c 'sh third-party/graphviz/build-native.sh && $(REFS_LOOP)' $(OUT)

# After checking a component against its changed upstream: make license-review ID=<id>
license-review: toolchain
	@[ -n "$(ID)" ] || { echo "usage: make license-review ID=<component id of THIRD-PARTY.md>" >&2; exit 2; }
	$(IN) $(RUN) $(IMAGE) $(PIN)java build-tools/ThirdParty.java --review $(ID) $(OUT)

check-assets: toolchain
	$(IN) $(RUN) $(IMAGE) $(PIN)java tests/CheckAssets.java $(OUT)

shell: toolchain
	$(Q)$(RUN) -it $(IMAGE) bash

# Swallows the positional arguments: make build configs/x.properties,
# make list themes.
$(filter %.properties,$(MAKECMDGOALS)) $(if $(filter list,$(MAKECMDGOALS)),$(filter-out list,$(MAKECMDGOALS))):
	@:
