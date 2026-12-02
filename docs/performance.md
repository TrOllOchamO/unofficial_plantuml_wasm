# Performance

The target is at most 1 s per diagram, or failing that at most 3 times the
CLI jar, without changing a single output byte and with as few changes as
possible (memoization and hoisting that only change how the code runs).

## Times

Under Typst 0.15.1 (wasmi 1.0.9, an interpreter without JIT),
`optimizationLevel=FULL`, for a whole `typst compile` of a document with one
diagram, against the CLI jar on the same source:

| workload                                            | wasm under Typst | CLI jar | ratio |
| --------------------------------------------------- | ---------------- | ------- | ----- |
| a small sequence diagram                            | about 0.9 s      | 0.4 s   | 2.0   |
| a large class diagram (`class-diagram-064`)         | about 1.45 s     | 0.6 s   | 2.4   |
| a large archimate diagram (`archimate-diagram-003`) | about 1.5 s      | 0.55 s  | 2.7   |
| a large timing diagram (`timing-diagram-028`)       | about 1.55 s     | 0.55 s  | 2.8   |
| a large gantt (`gantt-diagram-016`)                 | about 1.1 s      | 0.47 s  | 2.4   |
| a second small diagram in the same document         | about 0.1 s more |         |       |

Every diagram type is within the target. What a document pays once is the
interpreter's cost, not any diagram type's.

## Where the first render goes

Most of the first render is wasmi translating, on first call, the functions
the render reaches. Not garbage collection, not instantiation, not the
binary's size, not assertions (removed by TeaVM), not fonts (loaded per
face, when used). Running the code is cheap, translating it is not: a
second diagram in the same document costs about a tenth of the first.

Hence `optimizationLevel=FULL`, the default: TeaVM inlines more than with
`ADVANCED` (about 15% fewer functions), so wasmi translates less and the
first render is faster, with the same output. The binary is 35 to 40%
larger, which costs download time, not render time. `SIMPLE` is slower
(less inlining, more functions). A build can choose:
`make build CONFIG=... OPT=ADVANCED` for a smaller binary.

## How it is measured

- The CLI: `java -Djava.awt.headless=true -jar plantuml-1.2026.6.jar -tsvg
  -pipe`, with the harness's date and locale.
- The wasm: `typst compile` through `render-puml`.
- Profiling, outside the wasm (its clock is pinned, so it cannot time
  itself): the JVM in `-Xint`, an interpreter like wasmi, shows the same
  hotspots; wasmtime with a minimal host separates the real work from the
  interpreter's overhead and gives a profile (perfmap).

## Gantt

PlantUML builds the gantt grammar with a cubic loop. Patched copies of the
classes involved memoize and hoist that work, without changing the commands
or their order, so the output stays the same (from 40 s to under 3 s). The
patches: `gantt-perf-*` in [patches/MANIFEST.md](../patches/MANIFEST.md).
