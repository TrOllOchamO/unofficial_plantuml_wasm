// PROVENANCE: our own build tool.
// Category: GLUE (build) + GENERATED sources. Source-launch via
// GeneratorsDriver: `--gen CharsetPortGenerator <OUT_PORTED_JAVA> <embed>`.
//
// Orchestrates the STATEFUL-CHARSET PORT (parity by construction, closing
// the last -charset divergence):
//  1. materializes third-party/jdk-charsets (fetch script, sha-pinned) when
//     absent: the VERBATIM OpenJDK charsetmapping tool + .map data;
//  2. compiles the tool together with CharsetPortDriver and runs it: the
//     charset TABLE classes (JIS X 0201/0208/0212 + MS variants, SJIS,
//     EUC-CN/KR/JP/TW, IBM EBCDIC 930/933/935/937/939/1364) are generated
//     into the wasm source tree exactly as the JDK build generates them;
//  3. applies the same jdk.internal fast-path substitution the origin
//     patch applies to the handwritten sources (AsciiBulk, see
//     patches/upstream/openjdk-jdk25u-jdk-25.0.5-ga);
//  4. emits the two alias providers the ported constructors call
//     (sun.nio.cs.ext.ExtendedCharsets.aliasesFor, minimal
//     sun.nio.cs.StandardCharsets.aliases_*), from the pristine index;
//  5. emits org.plantumlwasm.embed.PortedCharsets: name/alias directory of
//     the 20 ported charsets + REPLACE decode (the String(byte[], Charset)
//     semantics). feature.embed.charsets=false => STUB (the ported classes
//     still compile but become unreachable and tree-shake away).

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class CharsetPortGenerator {

    static final Path VENDOR = Path.of("third-party/jdk-charsets");
    static final Path SRC = VENDOR.resolve("src");

    /** JPMS: sun.nio.cs belongs to java.base (split-package refusal), so
     *  the whole port lives under this namespace (same move as the AWT
     *  shims of origin openjdk-jdk25u-jdk-25.0.5-ga). */
    static final String NS = "org.plantumlwasm.port.nio.cs";

    /** Ported stateful charsets: canonical name -> implementation class. */
    static final String[][] PORTED = {
        {"ISO-2022-JP",         "org.plantumlwasm.port.nio.cs.ext.ISO2022_JP"},
        {"ISO-2022-JP-2",       "org.plantumlwasm.port.nio.cs.ext.ISO2022_JP_2"},
        {"ISO-2022-KR",         "org.plantumlwasm.port.nio.cs.ext.ISO2022_KR"},
        {"ISO-2022-CN",         "org.plantumlwasm.port.nio.cs.ext.ISO2022_CN"},
        {"x-ISO-2022-CN-CNS",   "org.plantumlwasm.port.nio.cs.ext.ISO2022_CN_CNS"},
        {"x-ISO-2022-CN-GB",    "org.plantumlwasm.port.nio.cs.ext.ISO2022_CN_GB"},
        {"x-windows-50220",     "org.plantumlwasm.port.nio.cs.ext.MS50220"},
        {"x-windows-50221",     "org.plantumlwasm.port.nio.cs.ext.MS50221"},
        {"x-windows-iso2022jp", "org.plantumlwasm.port.nio.cs.ext.MSISO2022JP"},
        {"x-JISAutoDetect",     "org.plantumlwasm.port.nio.cs.ext.JISAutoDetect"},
        {"x-IBM930",            "org.plantumlwasm.port.nio.cs.ext.IBM930"},
        {"x-IBM933",            "org.plantumlwasm.port.nio.cs.ext.IBM933"},
        {"x-IBM935",            "org.plantumlwasm.port.nio.cs.ext.IBM935"},
        {"x-IBM937",            "org.plantumlwasm.port.nio.cs.ext.IBM937"},
        {"x-IBM939",            "org.plantumlwasm.port.nio.cs.ext.IBM939"},
        {"x-IBM1364",           "org.plantumlwasm.port.nio.cs.ext.IBM1364"},
        {"UTF-32",              "org.plantumlwasm.port.nio.cs.UTF_32"},
        {"X-UTF-32BE-BOM",      "org.plantumlwasm.port.nio.cs.UTF_32BE_BOM"},
        {"X-UTF-32LE-BOM",      "org.plantumlwasm.port.nio.cs.UTF_32LE_BOM"},
        {"x-UTF-16LE-BOM",      "org.plantumlwasm.port.nio.cs.UTF_16LE_BOM"},
    };

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: CharsetPortGenerator <OUT_PORTED_JAVA> <embed>");
            System.exit(2);
        }
        Path outPorted = Path.of(args[0]);
        boolean embed = args[1].strip().equalsIgnoreCase("true");
        Path wasmGen = outPorted.getParent().getParent().getParent().getParent();  // .../wasm
        Path extDst = wasmGen.resolve("org/plantumlwasm/port/nio/cs/ext");
        Path baseDst = wasmGen.resolve("org/plantumlwasm/port/nio/cs");
        Files.createDirectories(outPorted.getParent());

        // Tables + alias providers are generated UNCONDITIONALLY: the
        // materialized handwritten sources must always compile; the axis
        // only gates reachability through PortedCharsets.
        if (!Files.exists(SRC.resolve("data/charsets"))) {
            exec(List.of("sh", VENDOR.resolve("fetch-jdk-charsets.sh").toString()));
        }

        Path toolClasses = Path.of("target/jdk-charsets-gen/classes");
        Files.createDirectories(toolClasses);
        List<String> javac = new ArrayList<>(List.of(
                System.getProperty("java.home") + "/bin/javac",
                "-d", toolClasses.toString()));
        try (var s = Files.list(SRC.resolve("tool"))) {
            s.filter(p -> p.toString().endsWith(".java")).sorted()
             .forEach(p -> javac.add(p.toString()));
        }
        javac.add("build-tools/CharsetPortDriver.java");
        exec(javac);
        Path raw = Path.of("target/jdk-charsets-gen/raw");
        deleteTree(raw);
        Files.createDirectories(raw);
        exec(List.of(System.getProperty("java.home") + "/bin/java",
                "-cp", toolClasses.toString(),
                "build.tools.charsetmapping.CharsetPortDriver",
                SRC.resolve("data").toString(),
                SRC.resolve("ext").toString(),
                raw.toString()));

        // Same jdk.internal substitution as the origin patch (EUC_JP is the
        // only generated source carrying the JavaLangAccess fast path).
        deJla(raw.resolve("EUC_JP.java"));

        // JPMS remap while moving into the wasm source tree.
        Files.createDirectories(extDst);
        try (var s = Files.list(raw)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".java")).sorted().toList()) {
                String src = Files.readString(p)
                        .replace("sun.nio.cs", NS);
                Files.writeString(extDst.resolve(p.getFileName()), src);
            }
        }

        Map<String, String[]> aliases = parseAliases(SRC.resolve("data/charsets"));
        emitExtendedCharsets(extDst, aliases);
        emitStandardCharsets(baseDst, aliases);
        emitPorted(outPorted, aliases, embed);
        System.out.println("wrote " + outPorted + " (" + PORTED.length
                + " ported stateful charsets, embed=" + embed + ")");
    }

    static void deJla(Path p) throws Exception {
        String s = Files.readString(p);
        String imports = "import jdk.internal.access.JavaLangAccess;\n"
                + "import jdk.internal.access.SharedSecrets;\n";
        String field = "    private static final JavaLangAccess JLA = SharedSecrets.getJavaLangAccess();\n";
        if (!s.contains(imports) || !s.contains(field))
            throw new IllegalStateException(p + ": expected JavaLangAccess pattern absent");
        s = s.replace(imports, "").replace(field, "");
        s = s.replace("JLA.uncheckedDecodeASCII(", "org.plantumlwasm.runtime.AsciiBulk.decodeAscii(");
        s = s.replace("JLA.uncheckedEncodeASCII(", "org.plantumlwasm.runtime.AsciiBulk.encodeAscii(");
        if (s.contains("JLA")) throw new IllegalStateException(p + ": JLA residue");
        Files.writeString(p, s);
    }

    /** csName -> aliases, straight from the pristine index. */
    static Map<String, String[]> parseAliases(Path cslist) throws Exception {
        Map<String, String[]> out = new LinkedHashMap<>();
        String cur = null;
        List<String> acc = new ArrayList<>();
        for (String line : Files.readAllLines(cslist)) {
            if (line.startsWith("#") || line.isBlank()) continue;
            String[] t = line.trim().split("\\s+");
            if (line.startsWith("charset ")) {
                if (cur != null) out.put(cur, acc.toArray(new String[0]));
                cur = t[1];
                acc = new ArrayList<>();
            } else if ("alias".equals(t[0]) && cur != null) {
                acc.add(t[1]);
            }
        }
        if (cur != null) out.put(cur, acc.toArray(new String[0]));
        return out;
    }

    static String quoted(String[] a) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.length; i++)
            sb.append(i > 0 ? ", " : "").append('"').append(a[i]).append('"');
        return sb.toString();
    }

    static void emitExtendedCharsets(Path extDst, Map<String, String[]> aliases) throws Exception {
        List<String> L = new ArrayList<>(List.of(
            "// PROVENANCE: GENERATED by build-tools/CharsetPortGenerator.java",
            "// from the pristine charsets index (third-party/jdk-charsets). The",
            "// ported charset constructors call aliasesFor; this replaces the",
            "// JDK's generated SPI provider (name resolution itself lives in",
            "// org.plantumlwasm.embed.PortedCharsets).",
            "package " + NS + ".ext;",
            "",
            "public final class ExtendedCharsets {",
            "    private ExtendedCharsets() {}",
            "",
            "    public static String[] aliasesFor(String csName) {",
            "        switch (csName) {"));
        for (var e : aliases.entrySet()) {
            if (e.getValue().length == 0) continue;
            L.add("            case \"" + e.getKey() + "\": return new String[] {"
                    + quoted(e.getValue()) + "};");
        }
        L.add("            default: return new String[0];");
        L.add("        }");
        L.add("    }");
        L.add("}");
        L.add("");
        Files.createDirectories(extDst);
        Files.writeString(extDst.resolve("ExtendedCharsets.java"), String.join("\n", L));
    }

    static void emitStandardCharsets(Path baseDst, Map<String, String[]> aliases) throws Exception {
        // Only the aliases_* methods the ported sun.nio.cs classes call.
        String[][] needed = {
            {"US-ASCII", "US_ASCII"},
            {"UTF-32", "UTF_32"},
            {"X-UTF-32BE-BOM", "UTF_32BE_BOM"},
            {"X-UTF-32LE-BOM", "UTF_32LE_BOM"},
            {"x-UTF-16LE-BOM", "UTF_16LE_BOM"},
        };
        List<String> L = new ArrayList<>(List.of(
            "// PROVENANCE: GENERATED by build-tools/CharsetPortGenerator.java",
            "// from the pristine charsets index (third-party/jdk-charsets).",
            "// Minimal replacement for the JDK's generated",
            "// sun.nio.cs.StandardCharsets: only the aliases_* accessors the",
            "// ported classes reference.",
            "package " + NS + ";",
            "",
            "public final class StandardCharsets {",
            "    private StandardCharsets() {}",
            ""));
        for (String[] n : needed) {
            String[] a = aliases.getOrDefault(n[0], new String[0]);
            L.add("    public static String[] aliases_" + n[1] + "() { return new String[] {"
                    + quoted(a) + "}; }");
        }
        L.add("}");
        L.add("");
        Files.createDirectories(baseDst);
        Files.writeString(baseDst.resolve("StandardCharsets.java"), String.join("\n", L));
    }

    static void emitPorted(Path out, Map<String, String[]> aliases, boolean embed) throws Exception {
        List<String> L = new ArrayList<>(List.of(
            "// PROVENANCE: GENERATED by build-tools/CharsetPortGenerator.java.",
            "// DO NOT EDIT (regenerated at every build under target/). Category:",
            "// GENERATED glue (feature.embed.charsets).",
            "//",
            "// Directory + REPLACE decode over the VERBATIM-PORTED OpenJDK",
            "// stateful charsets (sun.nio.cs[.ext], origin",
            "// patches/upstream/openjdk-jdk25u-jdk-25.0.5-ga + tables generated",
            "// by the vendored charsetmapping tool). decode mirrors",
            "// new String(byte[], Charset): CharsetDecoder with REPLACE on",
            "// malformed and unmappable input.",
            "package org.plantumlwasm.embed;",
            "",
            "public final class PortedCharsets {",
            "    private PortedCharsets() {}",
            ""));
        if (!embed) {
            L.add("    // feature.embed.charsets=false: ported decoders unreachable.");
            L.add("    public static String decode(byte[] raw, String name) { return null; }");
            L.add("}");
            L.add("");
            Files.writeString(out, String.join("\n", L));
            return;
        }
        L.add("    private static java.nio.charset.Charset forName(String lower) {");
        L.add("        switch (lower) {");
        TreeMap<String, String> names = new TreeMap<>();
        for (String[] p : PORTED) {
            names.put(p[0].toLowerCase(), p[1]);
            for (String a : aliases.getOrDefault(p[0], new String[0]))
                names.put(a.toLowerCase(), p[1]);
        }
        Map<String, List<String>> byClass = new LinkedHashMap<>();
        for (var e : names.entrySet())
            byClass.computeIfAbsent(e.getValue(), k -> new ArrayList<>()).add(e.getKey());
        for (var e : byClass.entrySet()) {
            StringBuilder sb = new StringBuilder("            ");
            for (String n : e.getValue()) sb.append("case \"").append(n).append("\": ");
            sb.append("return new ").append(e.getKey()).append("();");
            L.add(sb.toString());
        }
        L.add("            default: return null;");
        L.add("        }");
        L.add("    }");
        L.add("");
        L.add("    /** Decodes RAW as the ported charset NAME, or null when NAME is");
        L.add("     *  not a ported charset. String(byte[], Charset) semantics. */");
        L.add("    public static String decode(byte[] raw, String name) {");
        L.add("        final java.nio.charset.Charset cs = forName(name.toLowerCase());");
        L.add("        if (cs == null) return null;");
        L.add("        final java.nio.charset.CharsetDecoder d = cs.newDecoder()");
        L.add("            .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)");
        L.add("            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE);");
        L.add("        final java.nio.ByteBuffer in = java.nio.ByteBuffer.wrap(raw);");
        L.add("        java.nio.CharBuffer out = java.nio.CharBuffer.allocate(raw.length + 16);");
        L.add("        while (true) {");
        L.add("            java.nio.charset.CoderResult r = d.decode(in, out, true);");
        L.add("            if (r.isUnderflow()) r = d.flush(out);");
        L.add("            if (r.isUnderflow()) break;");
        L.add("            if (r.isOverflow()) {");
        L.add("                final java.nio.CharBuffer bigger =");
        L.add("                        java.nio.CharBuffer.allocate(out.capacity() * 2 + 16);");
        L.add("                out.flip();");
        L.add("                bigger.put(out);");
        L.add("                out = bigger;");
        L.add("            } else {");
        L.add("                throw new IllegalStateException(\"REPLACE decoder reported \" + r);");
        L.add("            }");
        L.add("        }");
        L.add("        out.flip();");
        L.add("        return out.toString();");
        L.add("    }");
        L.add("}");
        L.add("");
        Files.writeString(out, String.join("\n", L));
    }

    static void deleteTree(Path root) throws Exception {
        if (!Files.exists(root)) return;
        try (var s = Files.walk(root)) {
            for (Path p : s.sorted(java.util.Comparator.reverseOrder()).toList())
                Files.delete(p);
        }
    }

    static void exec(List<String> cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).inheritIO().start();
        if (p.waitFor() != 0)
            throw new IllegalStateException("command failed: " + String.join(" ", cmd));
    }
}
