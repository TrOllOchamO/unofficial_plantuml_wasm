# zlib - source provenance

> The tree under `src/` is not committed: it is materialized on demand by
> the sha256-pinned fetch script and verified on every build against the
> committed `PROVENANCE.sha256` manifest (`ProvenanceGate`, wired into
> `Build.java --native` via mvn).

C sources of the `zlib-emcc.wasm` module (deflates the PNG IDAT/iTXt,
byte-identical to the JDK's native zlib - see `build-emcc.sh`).

## Exact upstream

|              |                                                                                                         |
| ------------ | ------------------------------------------------------------------------------------------------------- |
| Project      | OpenJDK `jdk25u` (the zlib bundled by `java.base`)                                                      |
| Ref          | `jdk-25.0.2-ga`                                                                                         |
| Path         | `src/java.base/share/native/libzip/zlib`                                                                |
| URL          | `https://raw.githubusercontent.com/openjdk/jdk25u/jdk-25.0.2-ga/src/java.base/share/native/libzip/zlib` |
| zlib version | 1.3.1 (`ZLIB_VERSION` in `zlib.h`)                                                                      |

Why this version: the CLI's `-tpng` deflates the IDAT through
`java.util.zip.Deflater`, which under Temurin OpenJDK 25.0.2 is the bundled
native zlib 1.3.1. The deflate stream depends on version + parameters,
so we compile exactly this zlib (not the system's nor emscripten's).
`deflate.c`/`trees.c` bodies are byte-identical to `madler/zlib` v1.3.1
(only the Oracle license header differs); `adler32.c`/`crc32.c` are renamed
`zadler32.c`/`zcrc32.c` on the OpenJDK side.

## Materialized content

`fetch-zlib.sh` downloads the compiled subset (`build-emcc.sh`, `-DZ_SOLO`)
plus its `#include` closure and the upstream `README`/`ChangeLog`, each
file individually sha-pinned in the script. The `gz*`/`inflate*`/
`compress.c` layer is not fetched (unneeded under `Z_SOLO`; we call
`deflate()` directly). The 13 materialized files are pinned in
`PROVENANCE.sha256`.

## (Re)generation / bump

`fetch-zlib.sh` re-downloads the set from the URL above. A version bump
(discouraged: all PNG byte identity would need re-validation) = change
`REF` in `fetch-zlib.sh`. `build-emcc.sh` (pinned emsdk, run by
`Build.java --native`) reproduces `zlib-emcc.wasm` byte-identically
(deterministic emcc).
