// PROVENANCE: our own harness. Category: GLUE (tests). Source-launch:
//   java tests/StackStressCases.java            # map trap thresholds (report)
//   java tests/StackStressCases.java --pin      # byte-parity at the pinned safe depths
//   java tests/StackStressCases.java creole-nesting=100,200  # map given depths
//
// wasmi stack campaign (task: the 128 KB wasmi value stack is the structural
// wall of the module under wasmi; several upstream recursions were already shadowed
// against it: TextBlockVertical flatten, RegexLeaf fast path,
// DiagramSourceCompressor linear scan). This runner maps, per recursion-prone
// SOURCE SHAPE, the depth at which a render stops being clean, and pins
// byte-parity cases at documented SAFE depths so a regression in any
// anti-recursion shadow becomes visible.
//
// A "trap" here is anything that is not a clean render: a wasmi stack
// overflow aborts the typst compilation (typst eval exits non-zero), an
// in-wasm StackOverflowError surfaces as a crash panel. Both count as the
// threshold; the CLI reference behaves differently (JVM stacks are deep and
// resizable), which is exactly why the safe depths are part of the contract.

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class StackStressCases {

    /** One recursion-prone shape: a name, a source generator, the probe
     *  depths for the mapping run, and the pinned SAFE depth. */
    interface Gen { String source(int depth); }
    record Shape(String name, int[] probes, int safe, Gen gen) {}

    static final Shape[] SHAPES = {
        // Sequence message count: mergeTB chains, flattened by the
        // TextBlockVertical shadow (pre-shadow this trapped ~ a few hundred).
        new Shape("seq-messages", new int[]{1500, 6000, 12000}, 1500, d -> {
            StringBuilder sb = new StringBuilder("@startuml\n");
            for (int i = 0; i < d; i++) sb.append("A -> B : m").append(i).append('\n');
            return sb.append("@enduml\n").toString();
        }),
        // Nested creole emphasis on one line (parser recursion per level).
        new Shape("creole-nesting", new int[]{60, 85, 90}, 60, d -> {
            StringBuilder sb = new StringBuilder("@startuml\nnote left of A\n");
            for (int i = 0; i < d; i++) sb.append(i % 2 == 0 ? "**" : "//");
            sb.append('x');
            for (int i = d - 1; i >= 0; i--) sb.append(i % 2 == 0 ? "**" : "//");
            return sb.append("\nend note\nA -> B\n@enduml\n").toString();
        }),
        // Nested alt/else groups (frame nesting).
        new Shape("seq-groups", new int[]{100, 400, 500}, 100, d -> {
            StringBuilder sb = new StringBuilder("@startuml\n");
            for (int i = 0; i < d; i++) sb.append("alt c").append(i).append('\n');
            sb.append("A -> B : deep\n");
            for (int i = 0; i < d; i++) sb.append("end\n");
            return sb.append("@enduml\n").toString();
        }),
        // Nested JSON objects (@startjson parser + layout recursion).
        new Shape("json-nesting", new int[]{200, 400, 500}, 200, d -> {
            StringBuilder sb = new StringBuilder("@startjson\n");
            for (int i = 0; i < d; i++) sb.append("{\"k\":");
            sb.append("\"v\"");
            for (int i = 0; i < d; i++) sb.append('}');
            return sb.append("\n@endjson\n").toString();
        }),
        // Activity if/endif nesting (Vertex trees).
        new Shape("activity-if", new int[]{75, 130, 140}, 75, d -> {
            StringBuilder sb = new StringBuilder("@startuml\nstart\n");
            for (int i = 0; i < d; i++) sb.append("if (c").append(i).append("?) then (y)\n");
            sb.append(":deep;\n");
            for (int i = 0; i < d; i++) sb.append("endif\n");
            return sb.append("stop\n@enduml\n").toString();
        }),
        // Preprocessor !if nesting (TContext condition stack).
        new Shape("preproc-if", new int[]{300, 2400, 5000}, 300, d -> {
            StringBuilder sb = new StringBuilder("@startuml\n");
            for (int i = 0; i < d; i++) sb.append("!if 1 == 1\n");
            sb.append("A -> B : deep\n");
            for (int i = 0; i < d; i++) sb.append("!endif\n");
            return sb.append("@enduml\n").toString();
        }),
    };

    public static void main(String[] args) throws Exception {
        ApiByteCases.prep();
        final boolean pin = List.of(args).contains("--pin");
        java.util.Map<String, int[]> asked = new java.util.LinkedHashMap<>();
        for (String a : args) {
            if (!a.contains("=")) continue;
            String[] kv = a.split("=", 2);
            asked.put(kv[0], java.util.Arrays.stream(kv[1].split(",")).mapToInt(Integer::parseInt).toArray());
        }
        int failures = 0;

        for (Shape s : SHAPES) {
            if (!asked.isEmpty() && !asked.containsKey(s.name)) continue;
            if (pin) {
                failures += pinParity(s) ? 0 : 1;
                continue;
            }
            StringBuilder row = new StringBuilder("[stack-stress] " + s.name + " :");
            for (int d : asked.getOrDefault(s.name, s.probes)) {
                String st = renderStatus(s, d);
                row.append(' ').append(d).append('=').append(st);
            }
            System.out.println(row);
        }
        if (pin) {
            System.out.println("[stack-stress] TOTAL : " + (SHAPES.length - failures) + "/" + SHAPES.length);
            if (failures > 0) System.exit(1);
        }
    }

    /** ok / crash-panel / trap (typst aborted). */
    static String renderStatus(Shape s, int depth) throws Exception {
        Path dir = ApiByteCases.caseDir("stack-" + s.name + "-" + depth);
        Files.writeString(dir.resolve("case.puml"), s.gen.source(depth));
        try {
            byte[] out = ApiByteCases.wasmRender(dir, "");
            String o = new String(out, java.nio.charset.StandardCharsets.UTF_8);
            if (o.contains("has crashed")) return "crash";
            if (o.contains("Syntax Error")) return "syntax";
            return "ok(" + out.length + ")";
        } catch (Exception e) {
            return "TRAP";
        }
    }

    /** Byte parity vs the reference CLI at the pinned safe depth. */
    static boolean pinParity(Shape s) throws Exception {
        Path dir = ApiByteCases.caseDir("stack-" + s.name);
        Files.writeString(dir.resolve("case.puml"), s.gen.source(s.safe));
        byte[] ref = ApiByteCases.cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = ApiByteCases.wasmRender(dir, "");
        boolean same = java.util.Arrays.equals(ref, ours);
        System.out.println("[stack-stress] " + s.name + "@" + s.safe + " : "
                + (same ? "BYTE-IDENTICAL (" + ref.length + " bytes)" : "DIFFERS (ref "
                        + ref.length + " B, ours " + ours.length + " B)"));
        return same;
    }
}
