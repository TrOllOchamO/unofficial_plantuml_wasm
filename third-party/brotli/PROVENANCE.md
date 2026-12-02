# brotli - source provenance

> The tree is not committed: it is materialized on demand by the
> sha256-pinned fetch script and verified on every build against the
> committed `PROVENANCE.sha256` manifest (`ProvenanceGate`, wired into
> `Build.java --native` via mvn).

Brotli C sources, with two targets:
- wasm decoder (`brotli-emcc.wasm`, `build-emcc.sh`): decodes the
  embedded brotli-compressed resources at runtime (stdlib/fonts/emoji;
  pure-Java `org.brotli` fails under TeaVM). Its output buffer is allocated
  on demand and the module memory is growable.
- native CLI encoder (`brotli-cli`, `build-brotli-cli.sh`): compresses
  the resources at build time (`-q 11 -w 22`).

## Exact upstream

|         |                                                                    |
| ------- | ------------------------------------------------------------------ |
| Project | `google/brotli`                                                    |
| Ref     | `v1.1.0` (stable tag)                                              |
| Path    | `c/` (common + dec + enc + include + tools)                        |
| URL     | `https://github.com/google/brotli/archive/refs/tags/v1.1.0.tar.gz` |

## Materialized content

All of `c/`: `common/`, `dec/` (decoder), `enc/` (encoder),
`include/brotli/`, `tools/brotli.c` (the CLI). The wasm decoder compiles
only common+dec; the native CLI compiles common+enc+dec+tools.

- 92 files. sha256 manifest (of the sorted sha256s): `87a8bc0b88927ca4…`

## (Re)generation / bump

`fetch-brotli.sh` re-downloads the v1.1.0 tarball and extracts all of `c/`
(`BROTLI_REF` overridable). Bumping is discouraged (the byte identity of
the de/compressed resources would need re-validation). Check:
- `EMSDK=<emsdk> bash build-emcc.sh` → byte-identical `brotli-emcc.wasm`.
- `bash build-brotli-cli.sh` → `brotli-cli` (used as `brotli-cli -q 11 -w 22`).
