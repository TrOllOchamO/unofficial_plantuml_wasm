// PROVENANCE: home-grown tool.
// Category: GLUE (build). Launched by the pom in source-launch: `java
// build-tools/BuildConfigGenerator.java <out.java> <flags...>` (Java 11+, no
// separate compilation). NO external dependency.
//
// Generates src/.../config/BuildConfig.java from build-tools/BuildConfig.java.template
// + the feature.* flags passed by the pom (argument POSITIONS are the
// contract with the pom exec block - keep them stable). The produced file is
// gitignored; the template is the source of truth.
//
// feature.fonts.default (arg 7) = comma-separated list of families (or
// "none") → derives FONT_SANS / FONT_MONO / FONT_SERIF (token *mono* ⇒ MONO;
// *serif* ⇒ SERIF; dejavu-sans|sans|proportional ⇒ SANS).

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public final class BuildConfigGenerator {

    public static void main(String[] rawArgs) throws IOException {
        // arg(i, def): replicates the shell's `${i:-def}` (args 32+ have a default).
        // Args 1..10 (historical positions) are required: no default for them.
        java.util.function.BiFunction<Integer, String, String> arg =
            (i, def) -> (i < rawArgs.length) ? rawArgs[i] : def;

        if (rawArgs.length < 10) {
            System.err.println("usage: BuildConfigGenerator <out.java> <factory.sequence> "
                + "<factory.activity> <factory.state> <format.svg> <format.png> <fonts.default> "
                + "<embed.images> <embed.emoji> <embed.stdlib> [openiconic] [breadth…] [format…]");
            System.exit(2);
        }

        Path out = Path.of(rawArgs[0]);
        String fonts = rawArgs[6];

        // --- Derive FONT_SANS / FONT_MONO / FONT_SERIF / FONT_NOTO_EMOJI -------
        boolean fontSans = false, fontMono = false, fontSerif = false, fontNotoEmoji = false;
        String lc = fonts.toLowerCase();
        if (!lc.equals("none") && !lc.isEmpty()) {
            for (String famRaw : lc.split(",")) {
                String fam = famRaw.replaceAll("\\s", "");
                if (fam.isEmpty() || UserFontDataGenerator.isPath(fam)) continue;   // a font file: UserFontData
                if (fam.equals("noto-emoji")) fontNotoEmoji = true;
                else if (fam.contains("mono")) fontMono = true;
                else if (fam.contains("serif")) fontSerif = true;
                else if (fam.equals("dejavu-sans") || fam.equals("sans") || fam.equals("proportional")) fontSans = true;
                else {
                    System.err.println("BuildConfigGenerator: unknown font family '" + fam
                        + "' (expected: dejavu-sans, dejavu-sans-mono, dejavu-serif, noto-emoji, none, or a .ttf/.otf path)");
                    System.exit(1);
                }
            }
        }

        // --- Placeholder -> value table ------------------------------------------
        Map<String, String> subst = new LinkedHashMap<>();
        subst.put("@FACTORY_SEQUENCE@", rawArgs[1]);
        subst.put("@FACTORY_ACTIVITY@", rawArgs[2]);
        subst.put("@FACTORY_STATE@", rawArgs[3]);
        subst.put("@FACTORY_MINDMAP@", arg.apply(11, "false"));
        subst.put("@FACTORY_WBS@", arg.apply(12, "false"));
        subst.put("@FACTORY_TIMING@", arg.apply(13, "false"));
        subst.put("@FACTORY_NWDIAG@", arg.apply(14, "false"));
        subst.put("@FACTORY_SALT@", arg.apply(15, "false"));
        subst.put("@FACTORY_EBNF@", arg.apply(16, "false"));
        subst.put("@FACTORY_REGEX@", arg.apply(17, "false"));
        subst.put("@FACTORY_CLASS@", arg.apply(18, "false"));
        subst.put("@FACTORY_OBJECT@", arg.apply(19, "false"));
        subst.put("@FACTORY_COMPONENT@", arg.apply(20, "false"));
        subst.put("@FACTORY_DEPLOYMENT@", arg.apply(21, "false"));
        subst.put("@FACTORY_USECASE@", arg.apply(22, "false"));
        subst.put("@FACTORY_ER@", arg.apply(23, "false"));
        subst.put("@FACTORY_JSON@", arg.apply(24, "false"));
        subst.put("@FACTORY_YAML@", arg.apply(25, "false"));
        subst.put("@FACTORY_CHART@", arg.apply(26, "false"));
        subst.put("@FACTORY_ACTIVITYLEGACY@", arg.apply(27, "false"));
        subst.put("@FACTORY_ARCHIMATE@", arg.apply(28, "false"));
        subst.put("@FACTORY_GANTT@", arg.apply(29, "false"));
        subst.put("@FORMAT_SVG@", rawArgs[4]);
        subst.put("@FORMAT_PNG@", rawArgs[5]);
        subst.put("@FORMAT_ATXT@", arg.apply(31, "false"));
        subst.put("@FORMAT_UTXT@", arg.apply(32, "false"));
        subst.put("@FORMAT_EPS@", arg.apply(33, "false"));
        subst.put("@FORMAT_LATEX@", arg.apply(34, "false"));
        subst.put("@FORMAT_VDX@", arg.apply(35, "false"));
        subst.put("@FORMAT_HTML5@", arg.apply(36, "false"));
        subst.put("@FORMAT_BRAILLE@", arg.apply(37, "false"));
        subst.put("@FORMAT_PDF@", arg.apply(38, "false"));
        subst.put("@FORMAT_XMI@", arg.apply(39, "false"));
        subst.put("@FORMAT_SCXML@", arg.apply(40, "false"));
        subst.put("@FORMAT_GRAPHML@", arg.apply(41, "false"));
        subst.put("@FONT_SANS@", Boolean.toString(fontSans));
        subst.put("@FONT_MONO@", Boolean.toString(fontMono));
        subst.put("@FONT_SERIF@", Boolean.toString(fontSerif));
        subst.put("@FONT_NOTO_EMOJI@", Boolean.toString(fontNotoEmoji));
        subst.put("@EMBED_IMAGES@", rawArgs[7]);
        subst.put("@EMBED_EMOJI@", rawArgs[8]);
        // args 42/43: feature.emoji.{set,parser} axis. "auto" = sax iff the
        // normalized set (build-tools/emoji-sets/<set>/) contains gradients
        // (the nano-parser would render them white); the jar's twemoji (no
        // folder) = nano, byte-identical.
        String emojiSet = arg.apply(42, "twemoji");
        String emojiParser = arg.apply(43, "auto");
        if (emojiSet.isEmpty() || emojiSet.startsWith("$")) emojiSet = "twemoji";
        if (emojiParser.isEmpty() || emojiParser.startsWith("$")) emojiParser = "auto";
        boolean sax;
        if ("sax".equals(emojiParser)) sax = true;
        else if ("nano".equals(emojiParser)) sax = false;
        else sax = emojiSetHasGradients(emojiSet);
        subst.put("@EMOJI_PARSER_SAX@", Boolean.toString(sax));
        if (sax) System.out.println("[buildconfig] emoji parser = SAX (set '" + emojiSet
                + "', mode " + emojiParser + ")");
        String stdlib = rawArgs[9].strip();         // none, all or library names
        subst.put("@EMBED_STDLIB@", Boolean.toString(!stdlib.isEmpty() && !stdlib.equalsIgnoreCase("none")));
        subst.put("@EMBED_OPENICONIC@", arg.apply(10, "false"));
        subst.put("@EMBED_I18N@", arg.apply(30, "false"));
        String themes = arg.apply(44, "none").strip();
        subst.put("@EMBED_THEMES@", Boolean.toString(!themes.isEmpty() && !themes.equalsIgnoreCase("none")));
        subst.put("@CRASH_QRCODE@", arg.apply(45, "false"));

        // --- Apply the substitution to the template --------------------------
        Path template = resolveTemplate();
        String content = Files.readString(template);
        for (Map.Entry<String, String> e : subst.entrySet()) {
            // literal replacement (no regex), equivalent of sed s/@X@/v/g
            content = content.replace(e.getKey(), e.getValue());
        }
        if (out.getParent() != null) Files.createDirectories(out.getParent());
        Files.writeString(out, content);

        System.out.printf("BuildConfigGenerator: wrote %s (fonts='%s' → SANS=%b MONO=%b SERIF=%b; "
            + "svg=%s png=%s; factories seq=%s act=%s state=%s)%n",
            out, fonts, fontSans, fontMono, fontSerif, rawArgs[4], rawArgs[5], rawArgs[1], rawArgs[2], rawArgs[3]);
    }

    /** Does the normalized emoji set contain gradients? (jar twemoji:
     *  no folder → false; FetchEmojiSet fragments: direct scan). */
    static boolean emojiSetHasGradients(String set) throws IOException {
        Path dir = Path.of("build-tools/emoji-sets", set);
        if (!Files.isDirectory(dir)) return false;
        try (var s = Files.newDirectoryStream(dir, "*.svg")) {
            for (Path svg : s) {
                String body = Files.readString(svg);
                if (body.contains("Gradient") || body.contains("url(#")) return true;
            }
        }
        return false;
    }

    /** The template sits next to this source file (build-tools/BuildConfig.java.template). */
    private static Path resolveTemplate() {
        // In source-launch, user.dir = project root (the pom launches from basedir).
        Path p = Path.of("build-tools", "BuildConfig.java.template");
        if (Files.exists(p)) return p;
        // Fallback: next to the launched .java (when launched from build-tools/).
        return Path.of("BuildConfig.java.template");
    }
}
