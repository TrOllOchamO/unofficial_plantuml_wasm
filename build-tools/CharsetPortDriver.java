// PROVENANCE: our own build tool. Category: GLUE (build).
//
// Thin driver over the VERBATIM OpenJDK charsetmapping tool (vendored in
// third-party/jdk-charsets/src/tool, package build.tools.charsetmapping):
// generates the charset table classes needed by the ported stateful
// decoders, exactly as the JDK build generates them. Compiled TOGETHER with
// the tool sources by CharsetPortGenerator (this file cannot be part of the
// GeneratorsDriver source-launch: the tool only exists after the vendored
// fetch). Same package as the tool to construct its package-visible Charset
// records.
//
// Usage: CharsetPortDriver <dataDir> <extTemplateDir> <dstDir>
package build.tools.charsetmapping;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Scanner;
import java.util.Set;

public final class CharsetPortDriver {

    /** Classes whose tables the ported decoders instantiate. */
    static final Set<String> WANTED = Set.of(
        "EUC_JP", "EUC_TW",                                     // template
        "JIS_X_0201",                                           // sbcs
        "JIS_X_0208", "JIS_X_0212",                             // dbcsonly
        "JIS_X_0208_MS5022X", "JIS_X_0212_MS5022X",
        "JIS_X_0208_MS932",
        "SJIS", "EUC_KR", "EUC_CN",                             // dbcs
        "IBM930", "IBM933", "IBM935", "IBM937", "IBM939", "IBM1364"); // ebcdic

    public static void main(String[] args) throws Throwable {
        String dataDir = args[0], extDir = args[1], dstDir = args[2];
        new File(dstDir).mkdirs();
        Map<String, Charset> all = parse(new File(dataDir, "charsets"));

        List<Charset> wanted = new ArrayList<>();
        for (Charset cs : all.values())
            if (WANTED.contains(cs.clzName)) wanted.add(cs);
        if (wanted.size() != WANTED.size())
            throw new IllegalStateException("charsets index entries missing: got "
                    + wanted.size() + " of " + WANTED.size());

        for (Charset cs : wanted) {
            switch (cs.type) {
                case "template":
                    SRC.genClass(cs, extDir, dstDir);
                    break;
                case "sbcs":
                    SBCS.genClass(cs, dataDir, dstDir, "SingleByte-X.java.template");
                    break;
                default:   // dbcs / dbcsonly / ebcdic
                    DBCS.genClass("dbcs".equals(cs.type)
                                    ? "" : "_" + cs.type.toUpperCase(Locale.ENGLISH),
                                  cs, dataDir, dstDir, "DoubleByte-X.java.template");
            }
            System.out.println("[charset-port] generated " + cs.clzName + " (" + cs.type + ")");
        }
        // EUC_TWMapping: the tool reads the copyright header from a file named
        // EUC_TW.java; the SRC pass above just produced it in dstDir.
        String[] toolArgs = new String[8];
        toolArgs[0] = dataDir;
        toolArgs[1] = dstDir;
        toolArgs[7] = dstDir;
        EUC_TW.genClass("sun.nio.cs.ext", toolArgs);
        System.out.println("[charset-port] generated EUC_TWMapping");
    }

    /** Minimal replica of Main.getCharsets (private there): same key/value
     *  grammar, only the fields the generators consume. */
    static Map<String, Charset> parse(File cslist) throws Exception {
        Map<String, Charset> charsets = new LinkedHashMap<>();
        try (Scanner s = new Scanner(cslist)) {
            Charset cs = null;
            while (s.hasNextLine()) {
                String line = s.nextLine();
                if (line.startsWith("#") || line.isBlank()) continue;
                String[] tokens = line.trim().split("\\s+");
                if (line.startsWith("charset")) {
                    if (cs != null) charsets.put(cs.csName, cs);
                    cs = new Charset();
                    cs.csName = tokens[1];
                    cs.clzName = tokens[2];
                    cs.aliases = new String[0];
                } else if (cs != null) {
                    switch (tokens[0]) {
                        case "alias": {
                            String[] a = new String[cs.aliases.length + 1];
                            System.arraycopy(cs.aliases, 0, a, 0, cs.aliases.length);
                            a[a.length - 1] = tokens[1];
                            cs.aliases = a;
                            break;
                        }
                        case "package": cs.pkgName = tokens[1]; break;
                        case "type": cs.type = tokens[1]; break;
                        case "os": cs.os = tokens[1]; break;
                        case "histname": cs.histName = tokens[1]; break;
                        case "ascii": cs.isASCII = Boolean.parseBoolean(tokens[1]); break;
                        case "minmax":
                            cs.b1Min = Integer.decode(tokens[1]);
                            cs.b1Max = Integer.decode(tokens[2]);
                            cs.b2Min = Integer.decode(tokens[3]);
                            cs.b2Max = Integer.decode(tokens[4]);
                            break;
                        case "internal": cs.isInternal = Boolean.parseBoolean(tokens[1]); break;
                        default: break;
                    }
                }
            }
            if (cs != null) charsets.put(cs.csName, cs);
        }
        return charsets;
    }
}
