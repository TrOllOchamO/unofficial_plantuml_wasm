# Graphviz - source provenance

> The tree under `src/` is not committed: it is materialized on demand by
> the sha256-pinned fetch script and verified on every build against the
> committed `PROVENANCE.sha256` manifest (`ProvenanceGate`, wired into
> `Build.java --native` via mvn).

C sources of Graphviz's dot-layout pipeline, compiled to
`graphviz-emcc.wasm` (the `dot` placement engine for svek →
state/class/component/deployment). See `build-emcc.sh`. Depends on expat
(see [expat/PROVENANCE.md](expat/PROVENANCE.md)).

## Exact upstream

|         |                                                                                                               |
| ------- | ------------------------------------------------------------------------------------------------------------- |
| Project | Graphviz                                                                                                      |
| Version | 14.1.5                                                                                                        |
| Tarball | `graphviz-14.1.5.tar.xz`                                                                                      |
| URL     | `https://gitlab.com/api/v4/projects/4207231/packages/generic/graphviz-releases/14.1.5/graphviz-14.1.5.tar.xz` |
| sha256  | `b017378835f7ca12f1a3f1db5c338d7e7af16b284b7007ad73ccec960c1b45b3`                                            |

`src/current` = symlink → `graphviz-14.1.5/`. `fetch-graphviz.sh` extracts
the pinned tarball; the materialized tree is verified against
`PROVENANCE.sha256` on every build.

## Build (subset compiled)

autotools via emconfigure/emmake: `configure` (disables all bindings +
non-dot plugins) then `make` of the libs `util cdt cgraph pathplan common
gvc label xdot pack ortho dotgen` + `plugin/{core,dot_layout}`, linked with
expat.

- Pre-generated parsers (`lib/cgraph/{grammar.c,grammar.h,scan.c}`,
  `lib/common/{htmlparse.c,htmlparse.h}`): when yacc/bison would be needed,
  `build-emcc.sh` restores the pre-generated versions shipped in the pinned
  tarball itself (and `touch`es them newer than their .y sources), so the
  build never depends on a parser generator.
- Build artifacts (config.h, generated Makefiles, `.o/.la/.a`,
  `.libs/.deps`, libtool) are regenerated → gitignored (see `.gitignore`).

The libs are built in topological order (`util cdt xdot label pack ortho
pathplan dotgen cgraph common gvc`) because each `libX.la` needs its deps
already built; any `make` failure is fatal (`run_make()`).

## (Re)generation / bump

`fetch-graphviz.sh` re-downloads + extracts the tarball. Bumping is
discouraged (dot byte identity would need re-validation: state-diagram
corpus + `make test`). `build-emcc.sh` (pinned emsdk, deterministic emcc)
reproduces `graphviz-emcc.wasm` byte-identically; `build-native.sh` builds
the native dot 14.1.5 from the same tree for the refs harness.
