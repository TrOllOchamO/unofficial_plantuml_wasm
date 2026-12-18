// PROVENANCE: in-house tool. Category: HARNESS (math x latex, fuzz).
// Source-launch IN CONTAINER: `java tests/TexMathFuzz.java [count] [seed]`.
//
// Differential fuzz of the embedded XeTeX engine against the container's
// xelatex, at the level OBSERVABLE by upstream: for each formula (valid or
// mutated into invalid), replays LatexManager's READER (expect("*","pt"),
// last line vs \*?N pt,N pt,N pt, else message = trimmed read) on:
//   - the output of the reference stdin protocol (xelatex -halt-on-error,
//     full preamble through the terminal, the process DIES on error);
//   - the output of xetex-bridge.wasm (wasirun --bridge, preloaded fmt,
//     post-halt survival, virtual EOF at "Transcript written on ").
// BOTH must give the same verdict: same w,h,d OR same message.
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Pattern;

public final class TexMathFuzz {

    static final Pattern MEASURE = Pattern.compile("\\*?[\\d.]+pt,[\\d.]+pt,[\\d.]+pt");
    static final String QUERY_PREFIX = "{\\sbox0{";
    static final String QUERY_SUFFIX = "}\\typeout{\\the\\wd0,\\the\\ht0,\\the\\dp0}}";

    public static void main(String[] args) throws Exception {
        final int count = args.length > 0 ? Integer.parseInt(args[0]) : 300;
        final long seed = args.length > 1 ? Long.parseLong(args[1]) : 42L;
        final Random rnd = new Random(seed);
        final Path dir = Files.createDirectories(Path.of("target/texmath-fuzz"));
        int ok = 0, okErr = 0, ko = 0, hangClass = 0;
        final List<String> failures = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String formula = genFormula(rnd, 0);
            boolean mutate = rnd.nextInt(10) < 3;
            if (mutate) formula = mutateInvalid(formula, rnd);
            final String query = QUERY_PREFIX + "$" + formula + "$" + QUERY_SUFFIX;
            gIdx = i;
            final String up = runUpstream(dir, query);
            final String ours = runBridge(dir, query);
            final String vUp = verdict(up);
            final String vOurs = verdict(ours);
            // Unclosed-brace query: the REAL LatexManager keeps the pipe
            // open, xelatex waits for the next line forever => 15 min hang on
            // the CLI side (PlantUML timeout). This harness CLOSES stdin,
            // hence the "Emergency stop" signature with an empty <*> context.
            // On our side: immediate deterministic error (deliberate,
            // documented improvement) - we only require an error.
            final boolean upstreamWouldHang = vUp.startsWith("ERR:")
                    && vUp.contains("! Emergency stop.\n<*> \n");
            if (upstreamWouldHang) {
                // A wasm TRAP is NEVER acceptable (it kills the module):
                // only a real clean error counts for the hang class.
                if (vOurs.startsWith("ERR:") && !vOurs.contains("<TRAP WASM>")) { hangClass++; continue; }
            }
            if (vUp.equals(vOurs)) {
                if (vUp.startsWith("ERR:")) okErr++; else ok++;
            } else {
                ko++;
                failures.add("#" + i + (mutate ? " (mutated)" : "") + " \"" + formula + "\"\n  upstream: "
                        + vUp.replace("\n", "\\n") + "\n  ours    : " + vOurs.replace("\n", "\\n"));
            }
        }
        System.out.println("[texmath-fuzz] seed=" + seed + " : " + ok + " identical measures, "
                + okErr + " identical errors, " + hangClass
                + " upstream-hang class (error on our side), " + ko + " DIVERGENCES / " + count);
        for (String f : failures) System.out.println(f);
        if (ko > 0) System.exit(1);
    }

    // ---- verdict = the LatexManager reader replayed ------------------------
    static String verdict(String terminal) {
        final String[] lines = terminal.split("\n", -1);
        int i = 0;
        while (i < lines.length && !lines[i].startsWith("*latex_query_start")) i++;
        if (i == lines.length) return "ERR:<no latex_query_start echo>";
        final StringBuilder sb = new StringBuilder();
        for (int j = i + 1; j < lines.length; j++) {
            sb.append(lines[j]).append('\n');
            if (lines[j].endsWith("pt")) break;
            if (lines[j].startsWith("Transcript written on ")) break;   // virtual EOF (bridge)
        }
        final String read = sb.toString().trim();
        final int nl = read.lastIndexOf('\n');
        final String last = nl > 0 ? read.substring(nl + 1) : read;
        if (MEASURE.matcher(last).matches()) return "MES:" + last.replace("*", "");
        return "ERR:" + read;
    }

    // ---- engines -----------------------------------------------------------
    static String runUpstream(Path dir, String query) throws IOException, InterruptedException {
        final String stdin = "\\documentclass[tikz]{standalone}\n\\usepackage{amsmath}\n"
                + "\\begin{document}\n\\typeout{latex_query_start}\n" + query + "\n";
        final ProcessBuilder pb = new ProcessBuilder("xelatex", "-halt-on-error");
        pb.directory(dir.toFile()).redirectErrorStream(true);
        final Process p = pb.start();
        p.getOutputStream().write(stdin.getBytes(StandardCharsets.UTF_8));
        p.getOutputStream().close();
        final byte[] out = p.getInputStream().readAllBytes();
        p.waitFor();
        return new String(out, StandardCharsets.UTF_8);
    }

    static int gIdx;

    static String runBridge(Path dir, String query) throws IOException, InterruptedException {
        final Path stream = dir.resolve("fuzz-" + (gIdx) + ".stream");
        Files.writeString(stream, "\\begin{document}\n\\typeout{latex_query_start}\n"
                + query + "\n\n\\end{document}\n");
        final Path out = dir.resolve("fuzz-" + gIdx + ".out");
        final ProcessBuilder pb = new ProcessBuilder("third-party/xetex/wasirun",
                "third-party/xetex/xetex-bridge.wasm", "--bridge", stream.toString(), "1",
                ".cache/build/xetex-emcc/run/xetex.pack");
        pb.redirectOutput(out.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
        final Process p = pb.start();
        final int rc = p.waitFor();
        if (rc == 3) return "ERR:<TRAP WASM>";
        return Files.readString(out);
    }

    // ---- seeded generator ---------------------------------------------------
    static final String[] ATOMS = {"x", "y", "z", "a", "b", "n", "k", "2", "3", "42",
        "\\alpha", "\\beta", "\\gamma", "\\pi", "\\infty", "\\emptyset"};
    static final String[] BINOPS = {"+", "-", "=", "\\times", "\\cdot", "\\le", "\\ne", "\\in"};
    static final String[] FUNCS = {"\\sin", "\\cos", "\\log", "\\exp", "\\max"};

    static String genFormula(Random r, int depth) {
        final int n = 1 + r.nextInt(3);
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(' ').append(BINOPS[r.nextInt(BINOPS.length)]).append(' ');
            sb.append(genTerm(r, depth));
        }
        return sb.toString();
    }

    static String genTerm(Random r, int depth) {
        final int c = depth >= 3 ? 0 : r.nextInt(12);
        switch (c) {
            case 1: return "\\frac{" + genFormula(r, depth + 1) + "}{" + genFormula(r, depth + 1) + "}";
            case 2: return "\\sqrt{" + genFormula(r, depth + 1) + "}";
            case 3: return genAtom(r) + "^{" + genFormula(r, depth + 1) + "}";
            case 4: return genAtom(r) + "_{" + genFormula(r, depth + 1) + "}";
            case 5: return "\\sum_{" + genAtom(r) + "=0}^{" + genAtom(r) + "}" + genTerm(r, depth + 1);
            case 6: return "\\left(" + genFormula(r, depth + 1) + "\\right)";
            case 7: return "\\text{" + (r.nextBoolean() ? "rate max" : "Größe fi") + "}";
            case 8: return FUNCS[r.nextInt(FUNCS.length)] + "(" + genFormula(r, depth + 1) + ")";
            case 9: return "\\binom{" + genAtom(r) + "}{" + genAtom(r) + "}";
            case 10: return "\\hat{" + genAtom(r) + "}" + (r.nextBoolean() ? "\\ " : "") + genAtom(r);
            case 11: return "\\int_{0}^{" + genAtom(r) + "}" + genTerm(r, depth + 1);
            default: return genAtom(r);
        }
    }

    static String genAtom(Random r) { return ATOMS[r.nextInt(ATOMS.length)]; }

    static String mutateInvalid(String f, Random r) {
        switch (r.nextInt(6)) {
            case 0: { int i = f.indexOf('}'); return i >= 0 ? f.substring(0, i) + f.substring(i + 1) : f + "}"; }
            case 1: { int i = f.indexOf('{'); return i >= 0 ? f.substring(0, i) + f.substring(i + 1) : "{" + f; }
            case 2: return f + "\\zorglub";
            case 3: return "\\frac{" + f;
            case 4: return f.length() > 2 ? f.substring(0, f.length() / 2) : f + "^";
            case 5: return f + "$";
            default: return f;
        }
    }
}
