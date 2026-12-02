// PROVENANCE: home-grown tool. Category: GLUE (build). Source-launch: `java
// build-tools/Wat.java <in.wat> <out.wat>` (self-test mode: reparse+reprint
// every top-level form). NO dependency.
//
// S-EXPRESSION engine for WAT (Binaryen `wasm-dis` dialect). Replaces the
// regex-over-lines surgery (fragile) with STRUCTURED manipulation: each
// surgeon becomes a tree transformation. Designed for the HUGE WAT of the
// TeaVM wasm (~17 M lines): STREAMING of the top-level forms (direct children
// of `(module …)`), a tree is built ONLY for the form being edited, the rest
// is copied verbatim. The binary↔text round-trip is handled by Binaryen
// (`wasm-dis -all` / `wasm-as -all`), proven render-faithful.
//
// Node = ATOM (leaf token, e.g. "i32.const", "$f", "\"\\00\\01\"") or LIST
// (children). String literals are kept VERBATIM as a single atom (data bytes
// preserved). `;;`/`(; ;)` comments ignored at parse time.

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public final class Wat {

    /** S-expression node: atom (atom != null) OR list (list != null). */
    public static final class Node {
        public final String atom;
        public final List<Node> list;
        public Node(String atom) { this.atom = atom; this.list = null; }
        public Node(List<Node> list) { this.atom = null; this.list = list; }
        public boolean isAtom() { return atom != null; }
        public boolean isList() { return list != null; }
        /** First atom of a list (the keyword: "func", "type", "import"…), or null. */
        public String head() {
            return isList() && !list.isEmpty() && list.get(0).isAtom() ? list.get(0).atom : null;
        }
        public static Node atom(String a) { return new Node(a); }
        public static Node list(Node... kids) { var l = new ArrayList<Node>(); for (var k : kids) l.add(k); return new Node(l); }
    }

    // ---------------------------------------------------------------- parse ----

    /** Parses ONE form (text of a single s-expression, e.g. the span of a `(func …)`). */
    public static Node parse(String s) {
        int[] p = {0};
        skipWs(s, p);
        Node n = parseNode(s, p);
        return n;
    }

    static Node parseNode(String s, int[] p) {
        skipWs(s, p);
        if (p[0] >= s.length()) throw new IllegalStateException("unexpected EOF");
        if (s.charAt(p[0]) == '(') return parseList(s, p);
        return new Node(parseAtomToken(s, p));
    }

    static Node parseList(String s, int[] p) {
        p[0]++;  // consume '('
        var kids = new ArrayList<Node>();
        while (true) {
            skipWs(s, p);
            if (p[0] >= s.length()) throw new IllegalStateException("unclosed list");
            if (s.charAt(p[0]) == ')') { p[0]++; break; }
            kids.add(parseNode(s, p));
        }
        return new Node(kids);
    }

    /** Reads an atom: a string literal "…" (verbatim) OR a run of idchars. */
    static String parseAtomToken(String s, int[] p) {
        int n = s.length(), start = p[0];
        if (s.charAt(start) == '"') {
            int i = start + 1;
            while (i < n) {
                char c = s.charAt(i);
                if (c == '\\') { i += 2; continue; }   // escape: \" \\ \XX …
                if (c == '"') { i++; break; }
                i++;
            }
            p[0] = i;
            return s.substring(start, i);              // includes the quotes
        }
        int i = start;
        while (i < n) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '(' || c == ')' || c == '"' || c == ';') break;
            i++;
        }
        p[0] = i;
        return s.substring(start, i);
    }

    /** Skips whitespace + `;;` (line) and `(; … ;)` (block, nestable) comments. */
    static void skipWs(String s, int[] p) {
        int n = s.length();
        while (p[0] < n) {
            char c = s.charAt(p[0]);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') { p[0]++; continue; }
            if (c == ';' && p[0] + 1 < n && s.charAt(p[0] + 1) == ';') {
                p[0] += 2; while (p[0] < n && s.charAt(p[0]) != '\n') p[0]++; continue;
            }
            if (c == '(' && p[0] + 1 < n && s.charAt(p[0] + 1) == ';') {
                int depth = 1; p[0] += 2;
                while (p[0] < n && depth > 0) {
                    if (s.charAt(p[0]) == '(' && p[0] + 1 < n && s.charAt(p[0] + 1) == ';') { depth++; p[0] += 2; }
                    else if (s.charAt(p[0]) == ';' && p[0] + 1 < n && s.charAt(p[0] + 1) == ')') { depth--; p[0] += 2; }
                    else p[0]++;
                }
                continue;
            }
            break;
        }
    }

    // ---------------------------------------------------------------- print ----

    /** Reprints a node as valid WAT (normalized spacing; wasm-as accepts it). */
    public static String print(Node n) {
        var sb = new StringBuilder();
        print(n, sb);
        return sb.toString();
    }

    static void print(Node n, StringBuilder sb) {
        if (n.isAtom()) { sb.append(n.atom); return; }
        sb.append('(');
        for (int i = 0; i < n.list.size(); i++) {
            if (i > 0) sb.append(' ');
            print(n.list.get(i), sb);
        }
        sb.append(')');
    }

    // ------------------------------------------------ streaming top-level ----

    /** [start,end) spans of the DIRECT CHILD forms of `(module …)` (the depth-1
     *  `(…)`). Character-level scan, respecting strings/comments: builds NO
     *  tree. Lets the unedited forms be copied verbatim. */
    public static List<int[]> topFormSpans(String t) {
        var spans = new ArrayList<int[]>();
        int n = t.length(), depth = 0, formStart = -1;
        for (int i = 0; i < n; i++) {
            char c = t.charAt(i);
            if (c == ';' && i + 1 < n && t.charAt(i + 1) == ';') {         // line comment
                i += 2; while (i < n && t.charAt(i) != '\n') i++; continue;
            }
            if (c == '(' && i + 1 < n && t.charAt(i + 1) == ';') {          // block comment
                int d = 1; i += 2;
                while (i < n && d > 0) {
                    if (t.charAt(i) == '(' && i + 1 < n && t.charAt(i + 1) == ';') { d++; i += 2; }
                    else if (t.charAt(i) == ';' && i + 1 < n && t.charAt(i + 1) == ')') { d--; i += 2; }
                    else i++;
                }
                i--; continue;
            }
            if (c == '"') {                                                // string literal
                i++; while (i < n) { char d = t.charAt(i); if (d == '\\') { i += 2; continue; } if (d == '"') break; i++; }
                continue;
            }
            if (c == '(') {
                if (depth == 1 && formStart < 0) formStart = i;            // start of a module child
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 1 && formStart >= 0) { spans.add(new int[]{formStart, i + 1}); formStart = -1; }
            }
        }
        return spans;
    }

    /** Transforms a module's WAT in streaming: `xform` receives each top-level
     *  form (parsed tree) and returns the replacement node (or the same one for
     *  pass-through). Writes the result without ever keeping the whole tree in
     *  memory. The `(module …` prologue and the `)` epilogue are copied verbatim. */
    public static void transformModule(String text, Path out, Function<Node, Node> xform) throws IOException {
        List<int[]> spans = topFormSpans(text);
        try (BufferedWriter w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            int prevEnd;
            if (spans.isEmpty()) { w.write(text); return; }
            w.write(text, 0, spans.get(0)[0]);                            // prologue "(module …"
            prevEnd = spans.get(0)[0];
            for (int[] sp : spans) {
                w.write(text, prevEnd, sp[0] - prevEnd);                  // inter-form whitespace
                Node form = parse(text.substring(sp[0], sp[1]));
                Node repl = xform.apply(form);
                w.write(repl == form ? text.substring(sp[0], sp[1]) : print(repl));
                prevEnd = sp[1];
            }
            w.write(text, prevEnd, text.length() - prevEnd);             // epilogue " )"
        }
    }

    // ------------------------------------------------------------- self-test ----

    // `java Wat.java in.wat out.wat`: reparse+reprint EVERY form (structural
    // pass-through). Proves the engine parses+prints the WHOLE module faithfully
    // (round-trip through the tree) → wasm-as must reassemble + identical render.
    public static void main(String[] args) throws IOException {
        if (args.length != 2) { System.err.println("usage: Wat <in.wat> <out.wat>"); System.exit(2); }
        String text = Files.readString(Path.of(args[0]));
        long t0 = System.currentTimeMillis();
        List<int[]> spans = topFormSpans(text);
        // identity xform that FORCES the reparse+reprint (returns a new node).
        transformModule(text, Path.of(args[1]), form -> new Node(form.list));
        System.err.printf("Wat self-test: %d top-level forms, %d ms%n",
                spans.size(), System.currentTimeMillis() - t0);
    }
}
