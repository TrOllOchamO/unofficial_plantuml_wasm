// PROVENANCE: in-house tool. Category: HARNESS (math x latex work).
// Source-launch IN CONTAINER: `java tests/TexMathGolden.java [list]`.
//
// TRUTH bench of the math x latex work: measures each formula of
// tests/texmath-formulas.txt (one per line, without the $) with the
// reference xelatex, via EXACTLY the CLI's LatexManager protocol
// (\documentclass[tikz]{standalone} + amsmath; \sbox0{$f$};
// \typeout{\the\wd0,\the\ht0,\the\dp0}). Output:
// target/texmath-golden.tsv  (formula \t w,h,d in pt, raw xelatex text).
// The embedded TeX engine validates line by line against this file:
// print_scaled(our sp) must be BYTE-EQUAL to the w/h/d field.
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class TexMathGolden {

    public static void main(String[] args) throws Exception {
        Path list = Path.of(args.length > 0 ? args[0] : "tests/texmath-formulas.txt");
        List<String> formulas = new ArrayList<>();
        for (String l : Files.readAllLines(list, StandardCharsets.UTF_8)) {
            if (l.isBlank() || l.startsWith("#")) continue;
            formulas.add(l);
        }

        StringBuilder tex = new StringBuilder();
        tex.append("\\documentclass[tikz]{standalone}\n")
           .append("\\usepackage{amsmath}\n")
           .append("\\begin{document}\n")
           .append("\\typeout{latex_query_start}\n");
        for (int i = 0; i < formulas.size(); i++)
            tex.append("{\\sbox0{$").append(formulas.get(i))
               .append("$}\\typeout{G").append(i)
               .append(":\\the\\wd0,\\the\\ht0,\\the\\dp0}}\n");
        tex.append("\\end{document}\n");

        Path dir = Files.createDirectories(Path.of("target/texmath"));
        Files.writeString(dir.resolve("golden.tex"), tex.toString());

        final String engine = args.length > 1 ? args[1] : "xelatex";
        // PATH engine (our engine built from the pinned sources): explicit
        // TEXMATH_FMT format (default latex) + kpathsea pointed at the
        // container's texmf and the fmt local to the binary's directory.
        final ProcessBuilder pb = engine.contains("/")
                ? new ProcessBuilder(engine, "-fmt=" + System.getenv().getOrDefault("TEXMATH_FMT", "latex"),
                        "-halt-on-error", "golden.tex")
                : new ProcessBuilder(engine, "-halt-on-error", "golden.tex");
        if (engine.contains("/")) {
            final String edir = engine.substring(0, engine.lastIndexOf('/'));
            pb.environment().put("TEXFORMATS", edir);
            pb.environment().put("TEXMFCNF", "/usr/share/texlive/texmf-dist/web2c");
            pb.environment().put("TEXINPUTS", ":/usr/share/texlive/texmf-dist//");
            pb.environment().put("TEXFONTS", ":/usr/share/texlive/texmf-dist/fonts//:/usr/share/texmf/fonts//");
            // XeTeX from a build dir: SELFAUTO* cannot find the Debian trees.
            pb.environment().put("TEXMFROOT", "/usr/share/texlive");
            pb.environment().put("TEXMFDIST", "/usr/share/texlive/texmf-dist");
        }
        Process p = pb.directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int rc = p.waitFor();
        if (rc != 0) {
            System.err.println(out);
            throw new IOException("xelatex rc=" + rc + " (invalid formula in the list?)");
        }

        String[] whd = new String[formulas.size()];
        for (String line : out.split("\n")) {
            line = line.trim();
            if (!line.startsWith("G")) continue;
            int colon = line.indexOf(':');
            if (colon < 1) continue;
            int idx;
            try { idx = Integer.parseInt(line.substring(1, colon)); }
            catch (NumberFormatException e) { continue; }
            if (idx >= 0 && idx < whd.length) whd[idx] = line.substring(colon + 1);
        }

        StringBuilder tsv = new StringBuilder();
        int missing = 0;
        for (int i = 0; i < formulas.size(); i++) {
            if (whd[i] == null) { missing++; continue; }
            tsv.append(formulas.get(i)).append('\t').append(whd[i]).append('\n');
        }
        Path golden = Path.of(args.length > 2 ? args[2] : "target/texmath-golden.tsv");
        Files.writeString(golden, tsv.toString());
        System.out.println("[texmath-golden] " + (formulas.size() - missing) + "/"
                + formulas.size() + " formulas -> " + golden);
        if (missing > 0) throw new IOException(missing + " measure(s) missing from the xelatex output");
    }
}
