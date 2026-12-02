// PROVENANCE: home-grown tool. Category: GLUE (build). Source-launch: `java
// build-tools/WatSurgery.java <in.wat> <out.wat> --mems name=idx,... --mem-min N`.
// Uses the build-tools/Wat.java engine (multi-file resolution, JEP 458).
//
// STRUCTURED SURGERY of the WAT (folded Binaryen `wasm-dis` dialect), in ONE
// streaming tree pass. REPLACES the old regex-over-lines surgeons (removed,
// git history): StripAllNonTypst + InjectBridges + InlineGlobalsInInit + the
// memory bump. (FixSmetanaReturn REMOVED: the TeaVM codegen bug is fixed at
// the source in the teavm patch, emulatedTry handler-id dispatch.)
//
// Surgeries:
//   - imports: `typst_env` kept; `bridge` → func with a `memory.copy` body (via
//     --mems); others (teavm…) → no-op func (default values). The stubs are
//     emitted AFTER the last import (WAT: imports precede defined funcs).
//   - const i32 globals: collected; in the `(data (global.get $g) …)`, the
//     `(global.get $g)` becomes `(i32.const X)` (wasmi requires constant inits).
//   - memory $0: min raised to --mem-min.
// Only the small forms (import/global/data/memory) are parsed; the `(func …)`
// (bulky) are copied VERBATIM (head detection at character level, no parse).

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class WatSurgery {

    public static void main(String[] args) throws IOException {
        if (args.length < 2) { System.err.println("usage: WatSurgery <in.wat> <out.wat> [--mems n=i,...] [--mem-min N]"); System.exit(2); }
        Path in = Path.of(args[0]), out = Path.of(args[1]);
        Map<String, Integer> mems = new LinkedHashMap<>();
        int memMin = 2048;
        for (int i = 2; i < args.length; i++) {
            if (args[i].equals("--mems") && i + 1 < args.length) {
                for (String pair : args[++i].split(",")) {
                    if (pair.isEmpty()) continue;
                    String[] kv = pair.split("=");
                    mems.put(kv[0], Integer.parseInt(kv[1]));
                }
            } else if (args[i].equals("--mem-min") && i + 1 < args.length) {
                memMin = Integer.parseInt(args[++i]);
            }
        }

        String text = Files.readString(in);
        List<int[]> spans = Wat.topFormSpans(text);
        Map<String, Long> constGlobals = new LinkedHashMap<>();
        List<String> stubs = new ArrayList<>();
        int nStub = 0, nBridge = 0, nInline = 0;
        boolean stubsFlushed = false, sawImport = false;

        try (BufferedWriter w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            if (spans.isEmpty()) { w.write(text); return; }
            w.write(text, 0, spans.get(0)[0]);                    // prologue "(module …"
            int prevEnd = spans.get(0)[0];
            for (int[] sp : spans) {
                w.write(text, prevEnd, sp[0] - prevEnd);          // inter-form ws
                prevEnd = sp[1];
                String form = text.substring(sp[0], sp[1]);
                String head = head(form);

                if (head.equals("import")) {
                    sawImport = true;
                    Wat.Node imp = Wat.parse(form);
                    String mod = unquote(imp.list.get(1).atom);
                    if (mod.equals("typst_env")) { w.write(form); continue; }
                    String name = unquote(imp.list.get(2).atom);
                    Wat.Node stub = makeStub(imp, name, mems);
                    if (mems.containsKey(name) || isBridgeName(name)) nBridge++; else nStub++;
                    stubs.add(Wat.print(stub));
                    continue;                                     // import removed
                }

                if (sawImport && !stubsFlushed) {                 // first form AFTER the imports: emit the stubs
                    for (String s : stubs) { w.write(s); w.write("\n"); }
                    stubsFlushed = true;
                }

                switch (head) {
                    case "global" -> { recordConstGlobal(Wat.parse(form), constGlobals); w.write(form); }
                    case "data" -> {
                        Wat.Node d = Wat.parse(form);
                        int[] cnt = {0};
                        Wat.Node d2 = inlineData(d, constGlobals, cnt);
                        nInline += cnt[0];
                        w.write(cnt[0] > 0 ? Wat.print(d2) : form);
                    }
                    case "memory" -> {
                        Wat.Node m = Wat.parse(form);
                        Wat.Node m2 = bumpMemory0(m, memMin);
                        w.write(m2 != m ? Wat.print(m2) : form);
                    }
                    default -> w.write(form);                     // others (incl. func): verbatim
                }
            }
            if (!stubsFlushed) for (String s : stubs) { w.write(s); w.write("\n"); }
            w.write(text, prevEnd, text.length() - prevEnd);      // epilogue " )"
        }
        System.err.printf("WatSurgery: %d no-op stub(s), %d memory.copy bridge(s), %d inline global→const, %d const globals%n",
                nStub, nBridge, nInline, constGlobals.size());
    }

    /** Head detection (keyword after '(') at character level, without parsing the form. */
    static String head(String form) {
        int n = form.length(), i = 1;
        while (i < n && isWs(form.charAt(i))) i++;
        int s = i;
        while (i < n) { char c = form.charAt(i); if (isWs(c) || c == '(' || c == ')') break; i++; }
        return form.substring(s, i);
    }

    static boolean isWs(char c) { return c == ' ' || c == '\t' || c == '\n' || c == '\r'; }
    static String unquote(String a) { return a.length() >= 2 && a.charAt(0) == '"' ? a.substring(1, a.length() - 1) : a; }

    static boolean isBridgeName(String n) {
        return n.startsWith("res_") || switch (n) {
            case "in", "out", "ft_in", "ft_out", "jpeg_in", "jpeg_out",
                 "zlib_in", "zlib_out", "brotli_in", "brotli_out",
                 "hb_in", "hb_out", "tex_in", "tex_out" -> true;
            default -> false;
        };
    }

    /** import (func $n (type $T) (param…)(result…)) → no-op func OR memory.copy bridge. */
    static Wat.Node makeStub(Wat.Node imp, String name, Map<String, Integer> mems) {
        Wat.Node fn = imp.list.get(3);                            // the (func …) node
        List<Wat.Node> body = new ArrayList<>(fn.list);           // copy of [func $n (type)(param)(result)]
        if (isBridgeName(name)) {
            int[] sd = bridgeMems(name, mems);                    // {src, dst}
            body.add(memcpy(sd[1], sd[0]));                       // memory.copy dst src
        } else {
            for (String rt : resultTypes(fn)) body.add(constZero(rt));  // default values
        }
        return new Wat.Node(body);
    }

    /** (memory.copy $dst $src (local.get 0)(local.get 1)(local.get 2)). */
    static Wat.Node memcpy(int dst, int src) {
        return Wat.Node.list(Wat.Node.atom("memory.copy"), Wat.Node.atom("$" + dst), Wat.Node.atom("$" + src),
                localGet(0), localGet(1), localGet(2));
    }
    static Wat.Node localGet(int i) { return Wat.Node.list(Wat.Node.atom("local.get"), Wat.Node.atom(String.valueOf(i))); }
    static Wat.Node constZero(String type) { return Wat.Node.list(Wat.Node.atom(type + ".const"), Wat.Node.atom("0")); }

    /** (src, dst) per bridge name, mirror of InjectBridges. memory.copy emits (dst, src). */
    static int[] bridgeMems(String name, Map<String, Integer> mems) {
        int gv = mems.getOrDefault("in", mems.getOrDefault("out", 2));
        int jp = mems.getOrDefault("jpeg_in", mems.getOrDefault("jpeg_out", 3));
        int zl = mems.getOrDefault("zlib_in", mems.getOrDefault("zlib_out", 4));
        int br = mems.getOrDefault("brotli_in", mems.getOrDefault("brotli_out", 5));
        int hb = mems.getOrDefault("hb_in", mems.getOrDefault("hb_out", 6));
        int tx = mems.getOrDefault("tex_in", mems.getOrDefault("tex_out", 7));
        return switch (name) {
            case "hb_in" -> new int[]{0, hb};
            case "hb_out" -> new int[]{hb, 0};
            case "tex_in" -> new int[]{0, tx};
            case "tex_out" -> new int[]{tx, 0};
            case "ft_in" -> new int[]{0, 1};
            case "ft_out" -> new int[]{1, 0};
            case "in" -> new int[]{0, gv};
            case "out" -> new int[]{gv, 0};
            case "jpeg_in" -> new int[]{0, jp};
            case "jpeg_out" -> new int[]{jp, 0};
            case "zlib_in" -> new int[]{0, zl};
            case "zlib_out" -> new int[]{zl, 0};
            case "brotli_in" -> new int[]{0, br};
            case "brotli_out" -> new int[]{br, 0};
            default -> {                                          // res_<stem>
                Integer m = mems.get(name);
                if (m == null) { System.err.println("WatSurgery: bridge " + name + " without --mems " + name + "=N"); System.exit(1); }
                yield new int[]{m, 0};
            }
        };
    }

    /** Result types of a (func … (result t…) …) node. */
    static List<String> resultTypes(Wat.Node fn) {
        List<String> r = new ArrayList<>();
        for (Wat.Node c : fn.list)
            if (c.isList() && "result".equals(c.head()))
                for (int i = 1; i < c.list.size(); i++) r.add(c.list.get(i).atom);
        return r;
    }

    /** (global $g (mut? i32) (i32.const X)): records $g→X if the init is const i32. */
    static void recordConstGlobal(Wat.Node g, Map<String, Long> out) {
        if (!g.isList() || g.list.size() < 3) return;
        Wat.Node nameNode = g.list.get(1);
        Wat.Node init = g.list.get(g.list.size() - 1);           // last child = init
        if (nameNode.isAtom() && init.isList() && "i32.const".equals(init.head()) && init.list.size() == 2) {
            try { out.put(nameNode.atom, Long.parseLong(init.list.get(1).atom)); } catch (NumberFormatException ignore) {}
        }
    }

    /** In a (data … (global.get $g) …): (global.get $g)→(i32.const X) if $g is const. */
    static Wat.Node inlineData(Wat.Node d, Map<String, Long> constGlobals, int[] count) {
        if (!d.isList()) return d;
        List<Wat.Node> kids = new ArrayList<>(d.list.size());
        boolean changed = false;
        for (Wat.Node c : d.list) {
            if (c.isList() && "global.get".equals(c.head()) && c.list.size() == 2
                    && c.list.get(1).isAtom() && constGlobals.containsKey(c.list.get(1).atom)) {
                kids.add(Wat.Node.list(Wat.Node.atom("i32.const"), Wat.Node.atom(String.valueOf(constGlobals.get(c.list.get(1).atom)))));
                changed = true; count[0]++;
            } else kids.add(c);
        }
        return changed ? new Wat.Node(kids) : d;
    }

    /** (memory $0 N M) → (memory $0 memMin M); other memories unchanged. */
    static Wat.Node bumpMemory0(Wat.Node m, int memMin) {
        if (!m.isList() || m.list.size() < 4) return m;
        Wat.Node id = m.list.get(1);
        if (!id.isAtom() || !id.atom.equals("$0")) return m;
        List<Wat.Node> k = new ArrayList<>(m.list);
        k.set(2, Wat.Node.atom(String.valueOf(memMin)));         // min
        return new Wat.Node(k);
    }
}
