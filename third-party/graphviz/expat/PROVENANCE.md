# expat - source provenance

> The tree under `src/` is not committed: it is materialized on demand by
> the sha256-pinned fetch script and verified on every build against the
> committed `PROVENANCE.sha256` manifest (`ProvenanceGate`, wired into
> `Build.java --native` via mvn).

C source of libexpat, compiled to `libexpat.a` (XML parser, Graphviz's
dependency for HTML-like label parsing). See `../fetch-expat.sh`
(configure + make via emconfigure/emmake); linked into
`graphviz-emcc.wasm`.

## Exact upstream

|         |                                                                                     |
| ------- | ----------------------------------------------------------------------------------- |
| Project | `libexpat/libexpat`                                                                 |
| Version | 2.6.4                                                                               |
| Tarball | `expat-2.6.4.tar.xz`                                                                |
| URL     | `https://github.com/libexpat/libexpat/releases/download/R_2_6_4/expat-2.6.4.tar.xz` |

`src/current` = symlink → `expat-2.6.4/`.

## Materialized content

The expat tree (autotools). Build artifacts (config, `.o/.a`,
`.libs/.deps`, libtool) are regenerated → gitignored. The materialized
files are pinned in `PROVENANCE.sha256`.

## (Re)generation / bump

`../fetch-expat.sh` re-downloads + extracts + builds. Bumping is
discouraged (graphviz byte identity would need re-validation). The build
reproduces `libexpat.a` byte-identically with the pinned emsdk.
