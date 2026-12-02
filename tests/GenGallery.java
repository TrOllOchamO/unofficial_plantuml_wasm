// PROVENANCE: in-house tool (equivalent of the reference project's historical
// gallery*.typ, WITHOUT the Python report.md: statuses come from
// Compare.compare() in-process). Category: HARNESS (dev visual preview).
//
// Source-launch: `java tests/GenGallery.java [family ...]`
//   no argument (= make gallery): one PDF per family of MeasureAll.TYPES
//     + all.pdf (whole corpus) + imperfect.pdf (NON byte-identical entries);
//   with families: only those single-family PDFs;
//   --all / --imperfect alone: only those aggregates.
// Our renders (tests/ours) missing or older than the wasm or their source
// are rendered first (GenOurs), so the gallery is never stale.
//
// Outputs (nothing committed): aggregates target/gallery/{all,imperfect}.pdf,
// single-family PDFs under target/gallery/families/, generated .typ sources
// under target/gallery/.work/ (explicit name/status/paths list, typst cannot
// list a directory), compiled by:
//   typst compile --font-path tests/fonts --root . <.work/name.typ> <name.pdf>
// ALL ref formats are covered: svg/png/braille as images, pdf via pdftoppm
// (pages rasterized under .work/pdfpng/), the rest as raw text blocks +
// colorized unified diff (.work/diffs/) when the entry diverges.

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class GenGallery {

    /** Renders our side of a family and format again when an output is
     *  missing or older than the wasm or than its source, so the gallery
     *  never shows a stale render. */
    static void freshOurs(String family, String format) throws Exception {
        boolean svg = format.equals("svg");
        Path refs = svg ? Path.of("tests/refs", family) : Path.of("tests/refs", family, format);
        Path ours = svg ? Path.of("tests/ours", family) : Path.of("tests/ours", family, format);
        if (!Files.isDirectory(refs)) return;
        // Inputs of every render: the wasm and the harness pins.
        long wasm = Files.getLastModifiedTime(Path.of(GenOurs.WASM)).toMillis();
        for (String pin : new String[]{"tests/.test_date", "tests/.test_locale"})
            wasm = Math.max(wasm, Files.getLastModifiedTime(Path.of(pin)).toMillis());
        boolean stale = false;
        try (var s = Files.newDirectoryStream(refs, "*." + format)) {
            for (Path ref : s) {
                String name = ref.getFileName().toString();
                Path out = ours.resolve(name);
                Path src = Path.of("tests/corpus", family, name.substring(0, name.length() - format.length()) + "puml");
                if (!Files.exists(src)) continue;
                long t = Files.exists(out) ? Files.getLastModifiedTime(out).toMillis() : -1;
                if (t < wasm || t < Files.getLastModifiedTime(src).toMillis()) { stale = true; break; }
            }
        }
        if (!stale) return;
        System.out.println("[gallery] rendering " + family + " (" + format + ") with " + GenOurs.WASM);
        GenOurs.render(family, format, true, family.equals("gantt-diagram") ? 300 : 60);
    }

    public static void main(String[] args) throws Exception {
        List<String> families = new ArrayList<>();
        boolean all = false, imperfect = false;
        for (String a : args) {
            if (a.equals("--all")) all = true;
            else if (a.equals("--imperfect")) imperfect = true;
            else families.add(a);
        }
        boolean everything = args.length == 0;

        Files.createDirectories(Path.of("target/gallery/families"));
        Files.createDirectories(Path.of("target/gallery/.work"));
        List<String> famList = new ArrayList<>(families.isEmpty() ? List.of(MeasureAll.TYPES) : families);
        if (families.isEmpty()) {
            // Families marked .no-byte (env): not in MeasureAll.TYPES, but
            // ALWAYS visible in the gallery (ENV status, wasm render only).
            try (var s = Files.newDirectoryStream(Path.of("tests/corpus"))) {
                for (Path fam : s)
                    if (Files.isRegularFile(fam.resolve(".no-byte")))
                        famList.add(fam.getFileName().toString());
            }
            // Formats-only families of the matrix (e.g. ditaa = png+atxt, no
            // SVG refs: the svg section is skipped, the format sections come
            // from the tests/refs tree like for the other families).
            for (String line : Files.readAllLines(Path.of("tests/refs.matrix"))) {
                if (line.startsWith("#") || !line.contains("=")) continue;
                String fam = line.substring(0, line.indexOf('='));
                if (!famList.contains(fam)) famList.add(fam);
            }
        }
        Map<String, Compare.Stats> stats = new LinkedHashMap<>();
        // Section title -> {family, format}. SVG sections carry the family
        // name; FORMAT sections are titled "family (fmt)":
        //   png/braille = direct typst images;
        //   pdf         = pages rasterized by pdftoppm (poppler, image toolchain);
        //   the rest (atxt/utxt/latex/eps/vdx/xmi/scxml/graphml/html5) = text,
        //   shown as raw blocks + unified diff when the entry diverges.
        // all.pdf stays limited to svg+png+braille (compilation critical path);
        // single-family PDFs and imperfect.pdf cover ALL formats.
        Map<String, String[]> sections = new LinkedHashMap<>();
        for (String f : famList) {
            // .no-byte WITH `exclude:` = partial scope -> Compare (mixed
            // byte+ENV rows); without = fully-ENV family (envStats).
            boolean fullEnv = Files.isRegularFile(Path.of("tests/corpus", f, ".no-byte"))
                    && Compare.envExcludes(f).isEmpty();
            freshOurs(f, "svg");
            Compare.Stats st = fullEnv ? envStats(f) : Compare.compare(f, "svg");
            if (st.total == 0) System.out.println("[gallery] " + f + " : no SVG ref, skipped");
            else { stats.put(f, st); sections.put(f, new String[]{f, "svg"}); }
            List<String> fmts = new ArrayList<>();
            try (var s = Files.newDirectoryStream(Path.of("tests/refs", f))) {
                for (Path sub : s)
                    if (Files.isDirectory(sub)) fmts.add(sub.getFileName().toString());
            } catch (IOException ignored) { }
            fmts.sort(String::compareTo);
            for (String fmt : fmts) {
                freshOurs(f, fmt);
                Compare.Stats fst = Compare.compare(f, fmt);
                if (fst.total == 0) continue;
                String title = f + " (" + fmt + ")";
                stats.put(title, fst);
                sections.put(title, new String[]{f, fmt});
            }
        }

        // Independent typst compilations -> pool (cores-2); all.pdf remains
        // the critical path (one big document, not internally parallelizable).
        var pool = java.util.concurrent.Executors.newFixedThreadPool(
                Math.max(1, Runtime.getRuntime().availableProcessors() - 2));
        var jobs = new ArrayList<java.util.concurrent.Future<?>>();
        if (everything || !families.isEmpty())
            for (var e : stats.entrySet()) {
                String[] sec = sections.get(e.getKey());
                jobs.add(pool.submit(() -> {
                    compile("families/" + e.getKey().replace(" (", "-").replace(")", ""),
                            "#import \"/tests/gallery_common.typ\": gallery\n#gallery(\""
                            + e.getKey() + "\", " + entriesTyp(sec[0], sec[1], e.getValue(), false) + ")\n");
                    System.out.printf("[gallery] %-24s %3d entries (%d IDENTICAL)%n",
                            e.getKey(), e.getValue().total, e.getValue().ident);
                    return null;
                }));
            }

        if (everything || all)
            jobs.add(pool.submit(() -> {
                // all.pdf: svg + raster only (the document is already the
                // critical path; text/pdf formats are covered by the
                // single-family PDFs and imperfect.pdf).
                Map<String, Compare.Stats> lite = new LinkedHashMap<>();
                for (var en : stats.entrySet()) {
                    String fmt = sections.get(en.getKey())[1];
                    if (fmt.equals("svg") || fmt.equals("png") || fmt.equals("braille"))
                        lite.put(en.getKey(), en.getValue());
                }
                compile("all", multiTyp("full corpus overview", lite, sections, false));
                return null;
            }));
        if (everything || imperfect)
            jobs.add(pool.submit(() -> {
                compile("imperfect", multiTyp("non byte-identical entries", stats, sections, true));
                return null;
            }));
        pool.shutdown();
        for (var j : jobs) {
            try { j.get(); }
            catch (java.util.concurrent.ExecutionException e) { throw new IOException(e.getCause()); }
        }
        System.out.println("[gallery] PDFs under target/gallery/");
    }

    /** Multi-family document; onlyImperfect filters entries != IDENTICAL. */
    static String multiTyp(String title, Map<String, Compare.Stats> stats,
            Map<String, String[]> sections, boolean onlyImperfect)
            throws IOException, InterruptedException {
        StringBuilder b = new StringBuilder();
        b.append("#import \"/tests/gallery_common.typ\": gallery-multi\n#gallery-multi(\"")
                .append(title).append("\", (\n");
        for (var e : stats.entrySet()) {
            String[] sec = sections.get(e.getKey());
            String ent = entriesTyp(sec[0], sec[1], e.getValue(), onlyImperfect);
            if (ent.equals("()")) continue;
            b.append("  (family: \"").append(e.getKey()).append("\", entries: ").append(ent).append("),\n");
        }
        b.append("))\n");
        return b.toString();
    }

    /** Formats displayed as direct typst IMAGE. */
    static boolean isImgFmt(String fmt) {
        return fmt.equals("svg") || fmt.equals("png") || fmt.equals("braille");
    }

    /** Typst literal `((name: .., status: .., why: .., kind: .., src: ..,
     *  ours: .., ref: .., oursfmt: .., reffmt: .., diff: ..), ...)`.
     *  kind "img"  : ours/ref = images (oursfmt/reffmt force the decoding,
     *                the `.braille` extension not being recognized by image());
     *  kind "pdf"  : ours/ref = pages rasterized by pdftoppm (PNG .work);
     *  kind "text" : ours/ref = text files read by typst (raw blocks);
     *                diff = unified diff (diff -u) when the entry diverges. */
    static String entriesTyp(String family, String fmt, Compare.Stats st, boolean onlyImperfect)
            throws IOException, InterruptedException {
        boolean svg = "svg".equals(fmt);
        String sub = svg ? "" : fmt + "/";
        String kind = isImgFmt(fmt) ? "img" : fmt.equals("pdf") ? "pdf" : "text";
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (String[] row : st.rows) {
            String name = row[0], status = row[1], why = row[2];
            // ENV = out of scope BY DESIGN (.no-byte family): does not clutter
            // imperfect.pdf, which lists what deserves eyes on the byte side.
            if (onlyImperfect && (status.equals("IDENTICAL") || status.equals("ENV"))) continue;
            String ours = "tests/ours/" + family + "/" + sub + name + "." + fmt;
            String ref = "tests/refs/" + family + "/" + sub + name + "." + fmt;
            String diff = "none";
            if (kind.equals("pdf")) {
                // Page 1 rasterized (PlantUML outputs = 1 page); idempotent,
                // shared between documents (written only once).
                ours = rasterizePdf(ours);
                ref = rasterizePdf(ref);
            } else if (kind.equals("text") && !status.equals("IDENTICAL")
                    && !status.equals("NO_OURS") && !status.equals("NO_REF")) {
                diff = unifiedDiff(family, fmt, name, ref, ours);
            }
            if (kind.equals("img")) {
                ours = xmlSafe(ours);
                ref = xmlSafe(ref);
            }
            b.append("(name: \"").append(svg ? name : name + "-" + fmt)
                    .append("\", status: \"").append(status)
                    .append("\", why: \"").append(why.replace("\"", "\\\""))
                    .append("\", kind: \"").append(kind)
                    .append("\", src: ").append(pathOrNone("tests/corpus/" + family + "/" + name + ".puml"))
                    .append(", ours: ").append(pathOrNone(ours))
                    .append(", ref: ").append(pathOrNone(ref))
                    .append(", oursfmt: ").append(svg || !kind.equals("img") ? "none" : sniffFmt(ours))
                    .append(", reffmt: ").append(svg || !kind.equals("img") ? "none" : sniffFmt(ref))
                    .append(", diff: ").append(diff)
                    .append("),");
            n++;
        }
        return n == 0 ? "()" : "(" + b + ")";
    }

    static volatile boolean warnedNoPoppler = false;

    /** pdftoppm (poppler, image toolchain) -> page-1 PNG under .work/pdfpng/,
     *  returns the PNG path (or the input as-is if the PDF is missing). */
    static String rasterizePdf(String pdfRel) throws IOException, InterruptedException {
        Path pdf = Path.of(pdfRel);
        if (!Files.exists(pdf) || Files.size(pdf) == 0) return pdfRel;
        Path dir = Path.of("target/gallery/.work/pdfpng");
        Files.createDirectories(dir);
        String stem = pdfRel.replace("tests/", "").replace('/', '-')
                .replaceAll("\\.pdf$", "");
        Path out = dir.resolve(stem + ".png");
        Path tmp = dir.resolve(stem);   // pdftoppm appends .png itself
        synchronized (GenGallery.class) {
            if (!Files.exists(out)) {
                try {
                    Process p = new ProcessBuilder("pdftoppm", "-png", "-r", "72",
                            "-f", "1", "-l", "1", "-singlefile",
                            pdf.toString(), tmp.toString()).redirectErrorStream(true).start();
                    String log = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                    if (p.waitFor() != 0 || !Files.exists(out)) {
                        System.err.println("[gallery] pdftoppm FAILED " + pdfRel + " : " + log.trim());
                        return null;  // "missing" panel (image(.pdf) would crash typst)
                    }
                } catch (IOException e) {
                    // pdftoppm absent (image toolchain predating poppler):
                    // "missing" panels, the rest of the gallery still works.
                    if (!warnedNoPoppler) {
                        warnedNoPoppler = true;
                        System.err.println("[gallery] pdftoppm unavailable (" + e.getMessage()
                                + ") : pdf sections as empty panels; rebuild the image (poppler-utils)");
                    }
                    return null;
                }
            }
        }
        return out.toString();
    }

    /** An SVG holding characters XML 1.0 forbids (PlantUML copies a
     *  diagram's control characters verbatim, e.g. json-012's U+0008) is
     *  rejected by typst's parser and aborts the whole document: the panel
     *  shows a .work/xmlsafe/ copy without them. The status is still computed
     *  on the real bytes; only the preview is affected. */
    static String xmlSafe(String rel) throws IOException {
        Path p = Path.of(rel);
        if (!Files.exists(p) || Files.size(p) == 0) return rel;
        byte[] b = Files.readAllBytes(p);
        if (b.length == 0 || b[0] != '<') return rel;
        java.io.ByteArrayOutputStream clean = new java.io.ByteArrayOutputStream(b.length);
        boolean changed = false;
        for (byte x : b) {
            if (x >= 0 && x < 0x20 && x != '\t' && x != '\n' && x != '\r') { changed = true; continue; }
            clean.write(x);
        }
        if (!changed) return rel;
        Path dir = Path.of("target/gallery/.work/xmlsafe");
        Files.createDirectories(dir);
        Path out = dir.resolve(rel.replace("tests/", "").replace('/', '-'));
        synchronized (GenGallery.class) {
            if (!Files.exists(out)) Files.write(out, clean.toByteArray());
        }
        return out.toString();
    }

    /** `diff -u ref ours` -> .work/diffs/ file, typst literal of the path. */
    static String unifiedDiff(String family, String fmt, String name, String ref, String ours)
            throws IOException, InterruptedException {
        if (!Files.exists(Path.of(ref)) || !Files.exists(Path.of(ours))) return "none";
        Path dir = Path.of("target/gallery/.work/diffs");
        Files.createDirectories(dir);
        Path out = dir.resolve(family + "-" + name + "." + fmt + ".diff");
        synchronized (GenGallery.class) {
            if (!Files.exists(out)) {
                Process p = new ProcessBuilder("diff", "-u", ref, ours).start();
                byte[] d = p.getInputStream().readAllBytes();
                p.waitFor();      // 1 = differences, expected
                Files.write(out, d);
            }
        }
        return "\"/" + out + "\"";
    }

    /** Typst image format from the file SIGNATURE (the extension sometimes
     *  lies: a failed render writes an SVG error panel under .png, and typst
     *  then refuses the forced decoding). none = typst inference. */
    static String sniffFmt(String rel) {
        try {
            Path p = Path.of(rel);
            if (!Files.exists(p) || Files.size(p) == 0) return "none";
            byte[] head = new byte[8];
            try (var in = Files.newInputStream(p)) {
                if (in.read(head) < 4) return "none";
            }
            if ((head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G')
                return "\"png\"";
            if (head[0] == '<') return "\"svg\"";
        } catch (IOException ignored) { }
        return "none";
    }

    static void compile(String stem, String typContent) throws IOException, InterruptedException {
        // Called from the pool: .typ/pdf writes are per-stem (disjoint).
        Path typ = Path.of("target/gallery/.work", stem.replace("families/", "") + ".typ");
        Path pdf = Path.of("target/gallery", stem + ".pdf");
        Files.writeString(typ, typContent);
        Process p = new ProcessBuilder("typst", "compile", "--font-path", "tests/fonts",
                "--root", ".", "--input", GenOurs.WASM_INPUT, typ.toString(), pdf.toString())
                .redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) {
            System.err.println("[gallery] typst FAILED " + stem + " :\n" + out);
            System.exit(1);
        }
        System.out.println("[gallery] -> " + pdf);
    }

    /** Family marked .no-byte: corpus entries with ENV status (no refs, wasm
     *  render only, outside the byte totals: see tests/corpus/<f>/.no-byte). */
    static Compare.Stats envStats(String family) throws IOException {
        Compare.Stats st = new Compare.Stats();
        try (var s = Files.newDirectoryStream(Path.of("tests/corpus", family), "*.puml")) {
            var names = new java.util.TreeSet<String>();
            for (Path p : s) {
                String n = p.getFileName().toString();
                names.add(n.substring(0, n.length() - ".puml".length()));
            }
            for (String n : names) st.rows.add(new String[]{n, "ENV", ""});
            st.total = names.size();
        }
        return st;
    }

    /** Root-absolute typst path if the file exists and is non-empty, else none. */
    static String pathOrNone(String rel) {
        if (rel == null) return "none";
        try {
            Path p = Path.of(rel);
            if (Files.exists(p) && Files.size(p) > 0) return "\"/" + rel + "\"";
        } catch (IOException ignored) { }
        return "none";
    }
}
