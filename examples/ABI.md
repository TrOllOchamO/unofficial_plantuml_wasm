# Embedding `plantuml.wasm`

`dist/<name>/plantuml.wasm` renders a PlantUML source and needs nothing from
its host but two small functions: no WASI, no filesystem, no clock, no
network. Everything a render depends on (date, locale, included files,
fonts, random seeds) arrives as an argument. The interface follows the
[wasm-minimal-protocol](https://github.com/astrale-sharp/wasm-minimal-protocol)
convention, the one Typst defined for its plugins, so a host fits in about
thirty lines. This document is the complete contract; the hosts under
`examples/{js,rust,c,typst}` implement it, and `examples/typst/lib.typ` is
the reference encoder of the arguments.

## What a host needs

- Engine: WebAssembly 2.0 with multi-memory. The module carries
  several memories: the main heap, one per C module and one per embedded
  resource pack. It needs no WasmGC, no exception handling and no threads.
  wasmtime, wasmer, wasm3, Node and Typst give the same bytes on the whole
  corpus (tested versions: [docs/coverage.md](../docs/coverage.md#webassembly-engines)).
  For other engines, see the "Multiple memories" row of
  https://webassembly.org/features/.
- Memory: about 90 to 140 MiB is declared at instantiation, depending on the
  build. Memories grow on demand (about 500 MiB more on the first `<latex>` render) and
  never shrink within an instance.
- Instance: keep one. The first render pays one-time costs (the engine
  compiles the functions it reaches, embedded data is decompressed on first
  use: [docs/performance.md](../docs/performance.md)); later renders are fast. Renders on one
  instance are isolated from each other (proven by the API test cases), a
  failed one included.

The module size goes from about 23 to 80 MB depending on the build
([README, What it costs](../README.md#what-it-costs)).

## One render, step by step

```
host                                        module
 |  render(len1, ..., len9)  ------------->  |
 |                                           |  allocates len1 + ... + len9 bytes
 |  <-------  write_args_to_buffer(ptr)      |
 |  copies the 9 blobs, concatenated,        |
 |  to memory[ptr]                           |
 |                                           |  renders
 |  <-------  send_result_to_host(ptr, len)  |
 |  copies memory[ptr .. ptr + len]          |
 |  <-------------------------  returns 0|1  |
```

The host calls the export `render` with the byte length of each of the
nine arguments. The module then calls back the two imported functions,
once each and in this order: first to receive the arguments, last to hand
back the result. Both calls address the module's exported memory named
`memory`.

## The functions

The module exports, in C notation (every value is a wasm `i32`):

```c
int32_t render(int32_t source_len, int32_t date_len, int32_t resources_len,
               int32_t fonts_len, int32_t seeds_len, int32_t locale_len,
               int32_t format_len, int32_t cli_len, int32_t env_len);
```

and imports, from the module `typst_env`:

```c
// Copy the nine argument blobs, concatenated in the order of render's
// parameters, to memory[ptr].
void wasm_minimal_protocol_write_args_to_buffer(int32_t ptr);

// The result: len bytes at memory[ptr]. Copy them out before returning.
void wasm_minimal_protocol_send_result_to_host(int32_t ptr, int32_t len);
```

The other exports (`teavm_*`, `resmem_*`) are internal.

## The result

`render` returns:

| code | the result bytes are                                                                                                                                                                                                                                                                      |
| ---- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `0`  | the output, in the requested format. A source with a PlantUML error gives PlantUML's error diagram, in that format, as the CLI writes it                                                                                                                                                  |
| `1`  | a UTF-8 message: the module itself failed (a format not compiled into the build, a malformed argument, a CLI action flag such as `-version`, an internal error). The wasm-minimal-protocol convention: Typst stops with the message, the JS host throws it, the Rust and C hosts print it |

A render never traps on bad input: every failure is a return code.

## The arguments

Each argument is a byte blob; an empty one (length 0) means the default.

| #   | argument  | content                                                                                                                                                                                                                                                  | when empty                                                                                                |
| --- | --------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------- |
| 1   | source    | the PlantUML source, UTF-8. With `-charset` in `cli`, the raw file bytes: the module decodes them as the CLI decodes a file                                                                                                                              | -                                                                                                         |
| 2   | date      | `YYYY-MM-DD` or `YYYY-MM-DDThh:mm:ssZ`, UTF-8: the clock seen by `%date`, `%now` and the gantt `today`                                                                                                                                                   | 1970-01-01                                                                                                |
| 3   | resources | a keymap (below): each file or URL the source references, keyed exactly as written (`!include`, `%load_json`, `<img:...>`, `!import` archives). A theme is keyed by its name (`!theme corp` reads `corp`) or by its file name (`puml-theme-corp.puml`)   | no files                                                                                                  |
| 4   | fonts     | a list (below) of TTF/OTF files, registered like the CLI's `--font`: family and style come from the font itself                                                                                                                                          | only the fonts embedded in the build (passed ones come in addition and win for the same family and style) |
| 5   | seeds     | a seed list (below): pins `%random` and every other random source                                                                                                                                                                                        | the default rotation, the same as the reference CLI's                                                     |
| 6   | locale    | a tag such as `en-US`, `fr-FR`, `ja-JP`, UTF-8: the language of date fields (`%date("EEEE")`). The build carries the date names of en, de, fr, ja, ko and zh                                                                                             | `en-US`                                                                                                   |
| 7   | format    | UTF-8: `svg`, `png`, `pdf`, `latex`, `latex-no-preamble`, `eps`, `eps-text`, `atxt`, `utxt`, `vdx`, `html5`, `braille`, `base64`, `xmi`, `xmi-argo`, `xmi-star`, `xmi-script`, `xmi-custom`, `scxml`, `graphml`. A format the build leaves out returns 1 | `svg`                                                                                                     |
| 8   | cli       | a list (below) of command-line arguments, each a UTF-8 string: `-charset shift_jis` is two entries, `-darkmode` one, `-Dname=value` one. They go through PlantUML's own parser; a format flag there wins over argument 7                                 | none                                                                                                      |
| 9   | env       | a keymap: the environment variables PlantUML reads (`PLANTUML_LIMIT_SIZE`, `PLANTUML_SECURITY_PROFILE`, `%getenv`)                                                                                                                                       | none                                                                                                      |

The three encodings, all little-endian:

```
keymap:  u32 count, then count times:  u32 key_len, key (UTF-8), u32 value_len, value
list:    u32 count, then count times:  u32 len, bytes
seeds:   u32 count, then count times:  i64 seed (two's complement)
```

An empty keymap or list may also be written explicitly as `u32 0`.

## Reproducible output

The same arguments give the same bytes, on every engine. The output depends
only on the arguments: to get exactly the CLI's output, give both the same
date, locale, random seeds and fonts. What "the same bytes" means and where
it does not hold: [docs/divergences.md](../docs/divergences.md).
