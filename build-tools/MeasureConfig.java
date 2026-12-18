// PROVENANCE: home-grown tool.
// Category: GLUE (dev/measure). Source-launch from the root:
//   java build-tools/MeasureConfig.java [wasm-path]   (default target/webapp/plantuml)
//
// Tree-shaking probe of a config: size of the RAW TeaVM wasm (BEFORE
// postprocess/merge; enough to prove the tree-shaking, see docs/configurability.md)
// + module imports (graphviz/freetype/libjpeg = emcc modules merged downstream)
// + LOAD-BEARING symbol counts per feature family.
//
// The raw wasm keeps class/method names as string metadata
// (meth_/supertypeof_/… + ClassName): we extract them like `strings -n 6`
// (reimplemented here, one system dependency fewer) and count the strings
// matching each pattern. The imports come from `wasm-dis` (emsdk's Binaryen).

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MeasureConfig {

    public static void main(String[] args) throws Exception {
        Path w = Path.of(args.length > 0 ? args[0] : "target/webapp/plantuml");
        if (!Files.isRegularFile(w)) { System.err.println("measure_config: not found: " + w); System.exit(1); }

        long size = Files.size(w);
        System.out.println("## " + w);
        System.out.printf("raw size: %.1f MB (%,d bytes)%n", size / 1048576.0, size);
        System.out.println();

        // Module imports (via emsdk's wasm-dis), sorted uniq -c.
        System.out.println("module imports (emcc modules merged downstream = graphviz/freetype/libjpeg):");
        String wat = capture(List.of(wasmDis(), "-all", w.toString()));
        Map<String, Integer> imports = new TreeMap<>();
        Matcher im = Pattern.compile("\\(import \"[^\"]+\"").matcher(wat);
        while (im.find()) imports.merge(im.group(), 1, Integer::sum);
        if (imports.isEmpty()) System.out.println("  (none)");
        imports.forEach((k, v) -> System.out.printf("  %6d %s%n", v, k));
        System.out.println();

        // LOAD-BEARING symbols: reimplemented `strings -n 6`, count of the
        // strings matching each pattern (≈ grep -cE, which counts matched LINES).
        List<String> strings = extractStrings(Files.readAllBytes(w), 6);
        System.out.println("LOAD-BEARING symbol counts (strings ≥6 chars matching the REAL classes,");
        System.out.println("NOT the always-linked parsing commands CommandSprite*/CommandCreoleEmoji…):");
        String[][] sym = {
            {"svek/dot",   "(DotStringFactory|CucaDiagramFileMakerSvek|SvekNode|SvekEdge|GraphvizRuntime|DotPath)"},
            {"freetype",   "(RasterGraphics2D|FreetypeBridge)"},
        };
        for (String[] s : sym) System.out.printf("  %-14s %d%n", s[0], countMatching(strings, s[1]));
        // emcc imports (counted in the WAT, not the strings)
        printImportCount("ft-import",  wat, "\\(import \"freetype\"");
        printImportCount("gv-import",  wat, "\\(import \"graphviz\"");
        printImportCount("jpeg-import", wat, "\\(import \"libjpeg\"");
        String[][] sym2 = {
            {"smetana",    "(CucaDiagramFileMakerSmetana|smetana_|_Smetana[A-Z])"},
            {"sequence",   "(SequenceDiagram[A-Z]|sequencediagram_)"},
            {"activity3",  "(activitydiagram3_|ActivityDiagram3)"},
            {"mindmap",    "(MindMapDiagram|mindmap_)"},
            {"gantt",      "(GanttDiagram|project_lang|GanttArrow)"},
            {"json/yaml",  "(JsonDiagram|YamlDiagram|jsondiagram_)"},
            {"svg-driver", "(SvgGraphics[^a-z]|UGraphicSvg|DriverTextSvg)"},
            {"txt-driver", "(UGraphicTxt|UmlCharArea|TextSkin|asciiart_)"},
            {"eps-driver", "(UGraphicEps|EpsGraphics|DriverTextEps)"},
            {"vdx-driver", "(UGraphicVdx|VisioLine|DriverTextVdx)"},
            {"png/awt",    "(UGraphicG2d|BufferedImage|RasterGraphics2D|ImageIO)"},
            {"font-bytes", "(FontMetricsEmbed|DejaVuSans|DejaVuSerif)"},
            {"emoji",      "(EmojiData|SvgNanoParser)"},
            {"openiconic", "(OpenIconicData|class OpenIcon)"},
            {"stdlib/spr", "(ArchimateSpriteData|StdlibData|SpmChannel)"},
        };
        for (String[] s : sym2) System.out.printf("  %-14s %d%n", s[0], countMatching(strings, s[1]));
    }

    static void printImportCount(String label, String wat, String regex) {
        int n = 0;
        Matcher m = Pattern.compile(regex).matcher(wat);
        while (m.find()) n++;
        System.out.printf("  %-14s %d%n", label, n);
    }

    static int countMatching(List<String> strings, String regex) {
        Pattern p = Pattern.compile(regex);
        int n = 0;
        for (String s : strings) if (p.matcher(s).find()) n++;
        return n;
    }

    /** `strings -n min`: runs of printable ASCII characters (0x20..0x7e) of
     *  length ≥ min, terminated by any non-printable byte. */
    static List<String> extractStrings(byte[] data, int min) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (byte b : data) {
            int c = b & 0xff;
            if (c >= 0x20 && c <= 0x7e) {
                cur.append((char) c);
            } else {
                if (cur.length() >= min) out.add(cur.toString());
                cur.setLength(0);
            }
        }
        if (cur.length() >= min) out.add(cur.toString());
        return out;
    }

    /** emsdk's wasm-dis (next to wasm-merge via WASM_MERGE), else PATH. */
    static String wasmDis() {
        String m = System.getenv("WASM_MERGE");
        if (m != null) { Path d = Path.of(m).toAbsolutePath().getParent().resolve("wasm-dis"); if (Files.isExecutable(d)) return d.toString(); }
        return "wasm-dis";
    }

    static String capture(List<String> cmd) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        byte[] out = p.getInputStream().readAllBytes();
        if (p.waitFor() != 0) { System.err.println("failed: " + String.join(" ", cmd)); System.exit(1); }
        return new String(out, java.nio.charset.StandardCharsets.UTF_8);
    }
}
