# patches/plantuml/ - the patches applied to the PlantUML jar

Deviations applied to the pristine PlantUML jar (Maven Central
`plantuml:1.2026.6`, sha256 pinned in `build-tools/Build.java`),
reachability-driven: a patch is only added if the TeaVM build fails to
link (or diverges from the CLI) without it. Detailed index of every
deviation: [../MANIFEST.md](../MANIFEST.md).

## What this folder contains

The **ASM passes `Patch*.java`** (surgical bytecode rewriting: `isTeaVM()`
guards, factory list, format switch, clock/seed pins…). They are compiled
(gitignored `.class` cache) and run by
`build-tools/StripPlantumlDriver.java` on a copy of the pristine jar
(`.cache/build/plantuml-patched.jar`) - the m2 jar is never modified.
`tests/GenRefs.java` reuses `PatchClockCalls`/`PatchRandomCalls` in
`--overlay` mode to apply the same pins to the reference CLI (the
byte-identity contract on both sides).

## The two other forms of PlantUML patch (elsewhere, by nature)

1. JS-only class strips (`zip -d` on the jar copy) - the list lives in
   `build-tools/StripPlantumlDriver.java` (it is a driver step, not one
   file per deviation); each strip is indexed in [../MANIFEST.md](../MANIFEST.md).
2. Source overlays - modified copies of PlantUML classes that win at
   link time by identical FQN. Not committed as derived sources: they are
   materialized at build time from
   `../upstream/plantuml-v1.2026.6/` (pinned origin + one diff, sha-checked
   pre/post by ProvenanceGate; see [ARCHITECTURE.md](../../ARCHITECTURE.md)).

## Principles

- An ASM pass is preferred over a source overlay: it does not alter
  sources and the pattern match fails loudly if upstream changes shape.
- Each patch = a *what / why / removal condition* header + a MANIFEST
  entry. Feature-gated on its axis when not structural.
