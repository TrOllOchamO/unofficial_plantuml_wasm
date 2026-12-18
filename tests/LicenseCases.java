// PROVENANCE: in-house harness. Category: GLUE (test).
// HARNESS: the license machinery of the named builds.
//   1. build-tools/LicenseReport.java on SYNTHETIC inventories (what a binary
//      contains -> clash / redistributable / cautions / obligations), so the
//      verdicts are pinned without building every combination;
//   2. the build configurations: ready-made ones resolve, an unset axis is
//      OFF, Build.java refuses a misspelled key (with a suggestion) or a
//      configuration that renders nothing; feature.embed.themes and
//      feature.embed.stdlib keep exactly the names listed and refuse an
//      unknown one or a true/false value;
//   3. the license report of the real dist/full build (the clash it must
//      state);
//   4. the effect of the license keys on the real dist/full-redistributable
//      binary, when it has been built: no crash-panel QR, no sudoku nor
//      dedication egg (their parity ON is pinned by ApiByteCases on full).
//   Themes: each embedded theme brings the license of its header (MIT,
//   Apache-2.0, GPL-3.0, none), every theme of the jar is in the registry.
//   Third-party records (build-tools/ThirdParty.java): the repository passes,
//   and each kind of drift made on a reduced copy (changed pin, new
//   directory / dependency / committed font, version, version in LICENSING.md, orphan license text, unpinned port) is refused.
//   ProvenanceGate's vendor check skips the Python caches of a downloaded tree,
//   refuses a file pinned on OpenJDK without its GPLv2 + Classpath Exception
//   header and a patch section adding Oracle code to an existing file.
//   The Thai word dictionary is listed with the Thai locale data only.
//   feature.locales: none when unset, a list accepted, its codes are the JDK's
//   languages, a wrong value is refused.
// Run (container): java tests/LicenseCases.java   → "[license-cases] TOTAL : n/m"

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LicenseCases {

    static final Path ROOT = Path.of("").toAbsolutePath();
    static final Path WORK = ROOT.resolve("target/license-cases");
    static int ok, total;

    public static void main(String[] args) throws Exception {
        Files.createDirectories(WORK);

        // A plantuml + teavm baseline every binary has.
        // TeaVM names: <kind>_<package initials>_<Class>_<member>.
        List<String> base = List.of("meth_nsp_BlockUmlBuilder__init_",
                "meth_otr_Allocator_allocate", "meth_jl_String__init_");
        List<String> fullFns = new ArrayList<>(base);
        fullFns.addAll(List.of("meth_nspf_FlashCodeUtilsZxing_exportFlashcode",
                "meth_zpcgzq_QRCodeWriter_encode",
                "meth_nsps_GraphicsSudoku__init_",
                "meth_nspw_VP8Decoder__init_",
                "meth_gld_position__c_dot_position",
                "supertypeof_osac_ConversionOptions"));
        String fullRep = report("full", "configs/full.properties", "module freetype\nmodule graphviz\nres StdlibData\n",
                fullFns, List.of("c4", "edgy", "adaml"));
        check("synthetic full: clash stated", fullRep.contains("RESULT: NOT REDISTRIBUTABLE"));
        check("synthetic full: QR, sudoku, javavp8decoder are the GPL side",
                row(fullRep, "plantuml-qr", "GPL-3.0") && row(fullRep, "plantuml-sudoku", "GPL-3.0") && row(fullRep, "javavp8decoder", "GPL-3.0"));
        check("synthetic full: Graphviz and Smetana are the EPL side",
                row(fullRep, "graphviz", "EPL-1.0", "cannot be part of such a file") && row(fullRep, "smetana", "EPL-1.0", "cannot be part of such a file"));
        check("synthetic full: remedy keys listed",
                fullRep.contains("feature.crash.qrcode=false") && fullRep.contains("feature.misc.sudoku=false"));
        check("synthetic full: ditaa listed as LGPL-3.0, no clash of its own",
                row(fullRep, "ditaa", "LGPL-3.0") && !row(fullRep, "ditaa", "LGPL-3.0", "cannot be part of such a file"));

        List<String> redFns = new ArrayList<>(base);
        redFns.add("meth_gld_position__c_dot_position");
        redFns.add("meth_nsps_SequenceDiagram__init_");   // same initials as sudoku, other class
        String redRep = report("full-redistributable", "configs/full-redistributable.properties",
                "module freetype\nmodule graphviz\nres StdlibData\n", redFns, List.of("c4", "edgy", "adaml"));
        check("synthetic redistributable: no clash", redRep.contains("RESULT: REDISTRIBUTABLE"));
        check("synthetic redistributable: same package initials, other class: not sudoku",
                !row(redRep, "plantuml-sudoku"));
        check("synthetic redistributable: GPL-3.0 stdlib data (adaml) does not clash",
                row(redRep, "stdlib-adaml", "GPL-3.0") && !redRep.contains("CLASH"));
        check("synthetic redistributable: unlicensed stdlib library flagged",
                redRep.contains("## Caution") && row(redRep, "stdlib-edgy"));
        check("synthetic redistributable: EPL source offer in the duties",
                redRep.matches("(?s).*Required by: [^\\n]*graphviz.*"));
        Path redPack = WORK.resolve("full-redistributable/licenses");
        check("synthetic redistributable: licenses/ holds LICENSE.md and the texts",
                Files.exists(redPack.resolve("LICENSE.md")) && Files.exists(redPack.resolve("EPL-1.0.txt"))
                && Files.exists(redPack.resolve("MIT.txt")));
        String why = Files.exists(redPack.resolve("README.md")) ? Files.readString(redPack.resolve("README.md")) : "";
        check("synthetic redistributable: licenses/README.md explains the folder with this build's counts",
                why.startsWith("# Why this folder?") && why.matches("(?s).*with \\d+ other components it needs.*")
                && why.matches("(?s).*under \\d+ different licenses.*") && why.contains("apply to `plantuml.wasm`"));
        boolean freetype = row(redRep, "freetype", "FTL");
        check("synthetic redistributable: licenses/README.md gives the FreeType credit itself, as the FTL asks",
                freetype && why.contains("## Credits\n\n") && why.contains("- This software is based in part on the work of the FreeType Team."));
        check("synthetic redistributable: FreeType-FTL.txt is the FTL itself, with its credit clause",
                freetype && Files.readString(redPack.resolve("FreeType-FTL.txt")).contains("based in part of the work of the"));
        check("synthetic redistributable: LICENSE.md has the source section, the parts and the links",
                redRep.contains("## Source code") && row(redRep, "graphviz", "EPL-1.0")
                && row(redRep, "EPL-1.0", "https://spdx.org/licenses/EPL-1.0.html"));
        check("synthetic redistributable: the report walks through the 3 steps and links the licenses",
                redRep.contains("**Yes** (RESULT: REDISTRIBUTABLE)") && redRep.contains("1. **Ship this `licenses/` folder**")
                && redRep.contains("\n2. **") && redRep.contains("\n3. **Credit")
                && row(redRep, "MIT", "https://spdx.org/licenses/MIT.html"));
        check("synthetic redistributable: tables aligned in plain text", aligned(redRep));

        String narrowRep = report("narrow", "configs/full-redistributable.properties",
                "module freetype\nres StdlibData\n", base, List.of("c4"));
        check("stdlib narrowed to c4: no caution, no Graphviz",
                !narrowRep.contains("## Caution") && !row(narrowRep, "graphviz"));
        Path narrowPack = WORK.resolve("narrow/licenses");
        Files.writeString(narrowPack.resolve("stale.txt"), "left over");
        report("narrow", "configs/full-redistributable.properties", "module freetype\nres StdlibData\n", base, List.of("c4"));
        check("licenses/ holds only what the binary needs, rebuilt without stale files",
                Files.exists(narrowPack.resolve("MIT.txt")) && !Files.exists(narrowPack.resolve("EPL-1.0.txt"))
                && !Files.exists(narrowPack.resolve("stale.txt")));

        String emoji = report("emoji", "configs/full-redistributable.properties",
                "module freetype\nres EmojiData\n", base, List.of());
        check("emoji: twemoji credited (default set)", row(emoji, "emoji-twemoji", "CC-BY-4.0")
                && emoji.contains("   - The emoji are Twemoji graphics by Twitter, Inc and other contributors, under CC BY 4.0") && !row(emoji, "emoji-fluent"));

        // Themes: each embedded theme brings the license of its header.
        String themed = reportThemes("themed", base, List.of("minty", "mars", "sunlust", "amiga"));
        check("themes: MIT, Apache-2.0 and GPL-3.0 themes each bring their license",
                row(themed, "themes-mit", "MIT") && row(themed, "themes-apache", "Apache-2.0")
                && row(themed, "theme-sunlust", "GPL-3.0") && !themed.contains("CLASH"));
        check("themes: an unlicensed theme is a caution, with how to leave it out",
                themed.contains("## Caution") && row(themed, "themes-unlicensed")
                && themed.contains("leave these themes out of feature.embed.themes"));
        check("themes: the GPL theme asks for its source", themed.matches("(?s).*Required by: [^\\n]*theme-sunlust.*"));
        String mintyOnly = reportThemes("minty-only", base, List.of("minty"));
        check("themes: only the listed themes count (minty: MIT, no caution)",
                row(mintyOnly, "themes-mit", "MIT") && !row(mintyOnly, "themes-apache")
                && !row(mintyOnly, "theme-sunlust") && !mintyOnly.contains("## Caution"));
        check("themes: a theme missing from the registry fails the report",
                reportExit("new-theme", "configs/full-redistributable.properties", "module freetype\nres ThemeData\n",
                        base, List.of(), List.of("minty", "brand-new")) == 1);
        Path themeOutAll = WORK.resolve("all-themes-gen/ThemeData.java");
        run(List.of("java", "build-tools/ThemeDataGenerator.java", System.getProperty("user.home")
                + "/.m2/repository/net/sourceforge/plantuml/plantuml/1.2026.6/plantuml-1.2026.6.jar",
                themeOutAll.toString(), "all"));
        List<String> allThemes = new ArrayList<>();
        Matcher tb = Pattern.compile("(?s)String\\[\\] NAMES = \\{(.*?)\\};")
                .matcher(Files.exists(themeOutAll) ? Files.readString(themeOutAll) : "");
        if (tb.find()) {
            Matcher tm = Pattern.compile("\"([^\"]+)\"").matcher(tb.group(1));
            while (tm.find()) allThemes.add(tm.group(1));
        }
        check("themes: every theme of the jar has its license in the registry (" + allThemes.size() + ")",
                allThemes.size() == 44 && reportExit("all-themes", "configs/full-redistributable.properties",
                        "module freetype\nres ThemeData\n", base, List.of(), allThemes) == 0);
        // Files of the project named in a configuration (fonts, themes).
        Path userCfg = WORK.resolve("user-files.properties");
        Files.writeString(userCfg, "feature.factory.sequence=true\nfeature.format.svg=true\n"
                + "feature.fonts.default=dejavu-sans,fonts/Corp-Regular.ttf\n"
                + "feature.embed.themes=minty,tests/assets/themes/puml-theme-corp.puml\n");
        int userCode = reportExit("user-files", ROOT.relativize(userCfg).toString(), "module freetype\nres ThemeData\n",
                base, List.of(), List.of("corp", "minty"));
        String userRep = userCode == 0 ? Files.readString(WORK.resolve("user-files/licenses/LICENSE.md")) : "EXIT " + userCode;
        check("user files: named in the Caution with how to leave them out, no registry entry needed",
                row(userRep, "fonts/Corp-Regular.ttf", "your font file", "remove it from feature.fonts.default")
                && row(userRep, "tests/assets/themes/puml-theme-corp.puml", "your theme file")
                && row(userRep, "themes-mit", "MIT"));

        String listed = run(List.of("java", "build-tools/Build.java", "--list"));
        check("--list names fonts, themes and libraries with their license and authors",
                listed.matches("(?s).*\\n  sunlust +GPL-3\\.0 +Artem V\\. Ageev\\n.*")
                && listed.matches("(?s).*\\n  noto-emoji +OFL-1\\.1 +Copyright 2013 Google LLC\\n.*")
                && listed.matches("(?s).*\\n  c4 +MIT +.*Ricardo Niepel.*") && !listed.contains("(not in THIRD-PARTY.md)"));
        String onlyThemes = run(List.of("java", "build-tools/Build.java", "--list", "themes"));
        check("--list themes shows the themes only",
                onlyThemes.contains("feature.embed.themes") && !onlyThemes.contains("feature.embed.stdlib")
                && !onlyThemes.contains("feature.fonts.default"));
        check("--list with an unknown section prints the usage",
                run(List.of("java", "build-tools/Build.java", "--list", "nope")).contains("usage: make list [themes|fonts|stdlib|locales]"));

        List<String> jcc = new ArrayList<>(base);
        jcc.add("meth_j_GraphicsPlotCanvas__init_");
        String jccRep = report("jcckit", "configs/full-redistributable.properties", "module freetype\nmodule graphviz\n",
                jcc, List.of());
        check("jcckit appearing would be caught (GPL-only vs Graphviz)",
                jccRep.contains("NOT REDISTRIBUTABLE") && row(jccRep, "jcckit", "GPL-3.0, LGPL-2.1", "requires the whole file under its license"));

        int code = reportExit("unreadable", "configs/full.properties", "module freetype\n",
                List.of("f0", "f1", "f2"), List.of());
        check("inventory without readable names: refused", code == 1);

        // Every text the registry cites exists (the report fails otherwise,
        // but only for the components a given build contains).
        Set<String> missing = new TreeSet<>();
        Matcher m = Pattern.compile("(?m)^- texts:(.*)$").matcher(Files.readString(ROOT.resolve("THIRD-PARTY.md")));
        while (m.find())
            for (String t : m.group(1).split(","))
                if (!t.isBlank() && !Files.exists(ROOT.resolve("licenses").resolve(t.trim()))) missing.add(t.trim());
        check("every license text of the registry exists " + missing, missing.isEmpty());

        // 2. Build configurations: the ready-made ones resolve, an unset axis is
        //    OFF, and Build.java refuses (with guidance) a broken file.
        try (var st = Files.newDirectoryStream(ROOT.resolve("configs"), "*.properties")) {
            for (Path f : st) {
                String o = run(List.of("java", "build-tools/Build.java", "--show", ROOT.relativize(f).toString()));
                check("configuration " + f.getFileName() + " resolves", o.contains("axes set") && !o.contains("error:"));
            }
        }
        Path sparse = WORK.resolve("sparse.properties");
        Files.writeString(sparse, "feature.factory.gantt=true\nfeature.format.svg=true\n");
        String outS = run(List.of("java", "build-tools/Build.java", "--show", ROOT.relativize(sparse).toString()));
        check("unset axes are off (sparse configuration)", outS.contains("(2 axes set,")
                && outS.contains("feature.factory.sequence=false") && outS.contains("feature.fonts.default=none"));
        Path typo = WORK.resolve("typo.properties");
        Files.writeString(typo, "feature.factory.sequnce=true\nfeature.format.svg=true\n");
        String out2 = run(List.of("java", "build-tools/Build.java", "--show", ROOT.relativize(typo).toString()));
        check("unknown key refused with a suggestion",
                out2.contains("unknown key 'feature.factory.sequnce'") && out2.contains("did you mean 'feature.factory.sequence'"));
        Path empty = WORK.resolve("nothing.properties");
        Files.writeString(empty, "feature.format.svg=true\n");
        String out4 = run(List.of("java", "build-tools/Build.java", "--show", ROOT.relativize(empty).toString()));
        check("no diagram family: refused", out4.contains("no diagram family turned on"));
        String out3 = run(List.of("java", "build-tools/Build.java"));
        check("Build.java without a configuration prints the usage and configs/",
                out3.contains("There is no default build") && out3.contains("configs/full-redistributable.properties"));

        check("feature.locales is a list, none when unset", outS.contains("feature.locales=none"));
        Path someLocales = WORK.resolve("some-locales.properties");
        Files.writeString(someLocales, "feature.factory.gantt=true\nfeature.format.svg=true\nfeature.locales=fr, de,ja\n");
        String outL = run(List.of("java", "build-tools/Build.java", "--show", ROOT.relativize(someLocales).toString()));
        check("feature.locales=fr,de,ja accepted", outL.contains("(3 axes set,") && outL.contains("feature.locales=fr, de,ja"));
        // The codes make list locales offers: the languages of this JDK, the
        // one JdkLocaleDataGenerator takes the data from.
        Set<String> jdk = new TreeSet<>();
        for (java.util.Locale l : java.util.Locale.getAvailableLocales())
            if (!l.getLanguage().isEmpty()) jdk.add(l.getLanguage());
        String localesList = run(List.of("java", "build-tools/Build.java", "--list", "locales"));
        Set<String> codes = new TreeSet<>();
        boolean inLocales = false;
        for (String line : localesList.split("\n")) {
            if (line.startsWith("feature.locales")) { inLocales = true; continue; }
            if (!inLocales) continue;
            if (line.isBlank()) break;
            String first = line.strip().split("\\s+")[0];
            if (!first.equals("name")) codes.add(first);
        }
        check("make list locales offers every language of the JDK (" + jdk.size() + ")", !jdk.isEmpty() && codes.equals(jdk));
        Files.writeString(someLocales, "feature.factory.gantt=true\nfeature.format.svg=true\nfeature.locales=esp\n");
        String outU = run(List.of("java", "build-tools/Build.java", "--show", ROOT.relativize(someLocales).toString()));
        check("feature.locales: a code without JDK locale data refused with a suggestion",
                outU.contains("no JDK locale data for 'esp'") && outU.contains("did you mean 'es'"));
        Files.writeString(someLocales, "feature.factory.gantt=true\nfeature.format.svg=true\nfeature.locales=true\n");
        String outT = run(List.of("java", "build-tools/Build.java", "--show", ROOT.relativize(someLocales).toString()));
        check("feature.locales=true refused: it lists language codes",
                outT.contains("lists language codes (e.g. en,fr,de), or all, or none; got 'true'"));

        check("feature.embed.themes is a list, none when unset", outS.contains("feature.embed.themes=none"));
        Path boolThemes = WORK.resolve("bool-themes.properties");
        Files.writeString(boolThemes, "feature.factory.sequence=true\nfeature.format.svg=true\nfeature.embed.themes=true\n");
        String outB = run(List.of("java", "build-tools/Build.java", "--show", ROOT.relativize(boolThemes).toString()));
        check("feature.embed.themes=true refused: it lists theme names",
                outB.contains("lists theme names (e.g. minty,plain), or all, or none; got 'true'"));
        String jar = System.getProperty("user.home")
                + "/.m2/repository/net/sourceforge/plantuml/plantuml/1.2026.6/plantuml-1.2026.6.jar";
        Path themeOut = WORK.resolve("scope/ThemeData.java");
        String t1 = run(List.of("java", "build-tools/ThemeDataGenerator.java", jar, themeOut.toString(), "plain, minty"));
        String themeJava = Files.exists(themeOut) ? Files.readString(themeOut) : "";
        check("feature.embed.themes=plain,minty embeds exactly those two",
                t1.contains("(2 themes,") && themeJava.contains("\"minty\",") && themeJava.contains("\"plain\",")
                && !themeJava.contains("\"cerulean\","));
        String t3 = run(List.of("java", "build-tools/ThemeDataGenerator.java", jar, themeOut.toString(), "all"));
        check("feature.embed.themes=all embeds every theme of the jar",
                t3.contains("themes,") && Files.readString(themeOut).contains("\"cerulean\","));
        String t4 = run(List.of("java", "build-tools/ThemeDataGenerator.java", jar, themeOut.toString(), "none"));
        check("feature.embed.themes=none: empty stub", t4.contains("empty STUB"));
        String t5 = run(List.of("java", "build-tools/ThemeDataGenerator.java", jar, themeOut.toString(),
                "minty,tests/assets/themes/puml-theme-corp.puml"));
        check("feature.embed.themes: a theme file of the project is embedded under its name",
                t5.contains("(2 themes,") && Files.readString(themeOut).contains("\"corp\","));
        Path clash = WORK.resolve("clash/puml-theme-minty.puml");
        Files.createDirectories(clash.getParent());
        Files.writeString(clash, "skinparam backgroundColor red\n");
        String t6 = run(List.of("java", "build-tools/ThemeDataGenerator.java", jar, themeOut.toString(),
                ROOT.relativize(clash).toString()));
        check("feature.embed.themes: a theme file named like a PlantUML theme is refused",
                t6.contains("which PlantUML already has: rename the file"));
        String t7 = run(List.of("java", "build-tools/ThemeDataGenerator.java", jar, themeOut.toString(), "themes/nope.puml"));
        check("feature.embed.themes: a missing theme file is refused", t7.contains("themes/nope.puml: no such file"));
        Path fontOut = WORK.resolve("scope/UserFontData.java");
        String f1 = run(List.of("java", "build-tools/UserFontDataGenerator.java", fontOut.toString(),
                "dejavu-sans," + ROOT.relativize(clash)));
        check("feature.fonts.default: a file that is not a font is refused", f1.contains("not a TrueType/OpenType font file"));
        String f2 = run(List.of("java", "build-tools/UserFontDataGenerator.java", fontOut.toString(), "dejavu-sans,dejavu-serif"));
        check("feature.fonts.default: names only, nothing of the user embedded", f2.contains("empty STUB"));
        String f3 = run(List.of("java", "build-tools/UserFontDataGenerator.java", fontOut.toString(),
                "dejavu-sans,tests/fonts/DejaVuSans.ttf"));
        check("feature.fonts.default: a font file of the project is embedded", f3.contains("1 font file(s)"));
        String t2 = run(List.of("java", "build-tools/ThemeDataGenerator.java", jar, themeOut.toString(), "minty,mintyy"));
        check("feature.embed.themes: an unknown theme is refused with the available names",
                t2.contains("unknown theme(s) mintyy") && t2.contains("available: ") && t2.contains("cerulean"));
        String s1 = run(List.of("java", "build-tools/StdlibDataGenerator.java", jar,
                WORK.resolve("scope/StdlibData.java").toString(), "c4,offfice"));
        check("feature.embed.stdlib: an unknown library is refused with the available ones",
                s1.contains("unknown library offfice") && s1.contains("available: ") && s1.contains("office"));
        String s2 = run(List.of("java", "build-tools/StdlibDataGenerator.java", jar,
                WORK.resolve("scope/StdlibData.java").toString(), "c4"));
        String stdlibJava = Files.exists(WORK.resolve("scope/StdlibData.java")) ? Files.readString(WORK.resolve("scope/StdlibData.java")) : "";
        check("feature.embed.stdlib=c4 embeds that library only",
                stdlibJava.contains("\"stdlib/c4/") && !stdlibJava.contains("\"stdlib/office/"));
        String s3 = run(List.of("java", "build-tools/StdlibDataGenerator.java", jar,
                WORK.resolve("scope/StdlibData.java").toString(), "none"));
        check("feature.embed.stdlib=none: empty stub", s3.contains("empty STUB"));
        check("feature.embed.stdlib is a list, none when unset", outS.contains("feature.embed.stdlib=none"));
        Path boolStdlib = WORK.resolve("bool-stdlib.properties");
        Files.writeString(boolStdlib, "feature.factory.sequence=true\nfeature.format.svg=true\nfeature.embed.stdlib=true\n");
        check("feature.embed.stdlib=true refused: it lists library names",
                run(List.of("java", "build-tools/Build.java", "--show", ROOT.relativize(boolStdlib).toString()))
                        .contains("lists library names (e.g. c4,office), or all, or none; got 'true'"));

        // Third-party records (build-tools/ThirdParty.java): the repository
        // passes, and every kind of drift, made on a reduced copy, is caught.
        String tpReal = runEnv(List.of("java", "build-tools/ThirdParty.java", "--check"), "THIRDPARTY_ROOT", ".");
        check("third-party records match the repository", tpReal.contains("every pin recorded, every record reviewed"));
        Path tp1 = tpRoot("bump");
        Files.writeString(tp1.resolve("third-party/zlib/fetch-zlib.sh"),
                "\n# 1111111111111111111111111111111111111111111111111111111111111111\n",
                java.nio.file.StandardOpenOption.APPEND);
        check("third-party: a changed pin asks for its record to be reviewed",
                tpCheck(tp1).contains("zlib: its pins changed since the record was reviewed"));
        Path tp2 = tpRoot("new-dir");
        Files.createDirectories(tp2.resolve("third-party/newlib"));
        Files.writeString(tp2.resolve("third-party/newlib/fetch-newlib.sh"), "curl https://example.org/newlib.tar.gz\n");
        check("third-party: a new third-party/ directory without a record is refused",
                tpCheck(tp2).contains("pin `third-party/newlib` is claimed by no component"));
        Path tp3 = tpRoot("new-dep");
        Files.writeString(tp3.resolve("pom.xml"), Files.readString(tp3.resolve("pom.xml")).replace("<dependencies>",
                "<dependencies>\n<dependency><groupId>org.example</groupId><artifactId>newdep</artifactId><version>1.0</version></dependency>"));
        check("third-party: a new Maven dependency without a record is refused",
                tpCheck(tp3).contains("pin `maven/org.example:newdep` is claimed by no component"));
        Path tp4 = tpRoot("version");
        Files.writeString(tp4.resolve("THIRD-PARTY.md"), Files.readString(tp4.resolve("THIRD-PARTY.md"))
                .replace("- version: 14.1.5", "- version: 14.1.6"));
        check("third-party: a version its pins do not fix is refused",
                tpCheck(tp4).contains("graphviz: version 14.1.6 is not what its pins fix"));
        Path tp6 = tpRoot("literal");
        Files.writeString(tp6.resolve("LICENSING.md"), "Graphviz 14.1.5\n", java.nio.file.StandardOpenOption.APPEND);
        check("third-party: a version written in LICENSING.md is refused",
                tpCheck(tp6).contains("LICENSING.md writes the version 14.1.5 of graphviz"));
        Path tp7 = tpRoot("orphan");
        Files.writeString(tp7.resolve("licenses/Orphan.txt"), "text\n");
        check("third-party: a license text no record cites is refused",
                tpCheck(tp7).contains("licenses/Orphan.txt is cited by no component"));
        Path tp8 = tpRoot("port");
        Files.writeString(tp8.resolve("src/main/java/Ported.java"), "// UPSTREAM: openjdk/jdk@jdk-26+1 x.java sha256:00\n");
        check("third-party: a file ported from an unpinned upstream is refused",
                tpCheck(tp8).contains("ported from openjdk/jdk@jdk-26+1, which no patches/upstream origin pins"));
        Path tp9 = tpRoot("font");
        Files.copy(tp9.resolve("tests/fonts/DejaVuSans.ttf"), tp9.resolve("tests/fonts/Extra.ttf"));
        new ProcessBuilder("git", "-C", tp9.toString(), "add", "tests/fonts/Extra.ttf").start().waitFor();
        check("third-party: a committed font file without a record is refused",
                tpCheck(tp9).contains("pin `file/tests/fonts/Extra.ttf` is claimed by no component"));

        // 3. The real full build states its clash.
        Path fullLic = ROOT.resolve("dist/full/licenses/LICENSE.md");
        check("dist/full/licenses/LICENSE.md states the clash",
                Files.exists(fullLic) && Files.readString(fullLic).contains("RESULT: NOT REDISTRIBUTABLE")
                        && row(Files.readString(fullLic), "plantuml-qr", "GPL-3.0"));

        // pplib is not linked: a PDF read inside a formula says why (the path
        // is unreachable from PlantUML's own LaTeX; a file of the pack stands
        // in for a PDF).
        String pdf = new String(render("dist/full/plantuml.wasm", "pplib",
                "@startuml\n:<latex>\\mbox{\\XeTeXpdffile \"texmf.cnf\" }</latex>;\n@enduml\n", "latex"));
        check("pplib removed: PDF reading explains why",
                pdf.contains("pplib was removed") && pdf.contains("for licensing reasons"));

        // 4. Effects on the redistributable binary (when built).
        Path red = ROOT.resolve("dist/full-redistributable/plantuml.wasm");
        if (Files.exists(red)) {
            Path redLic = ROOT.resolve("dist/full-redistributable/licenses/LICENSE.md");
            check("dist/full-redistributable/licenses/LICENSE.md: redistributable",
                    Files.exists(redLic) && Files.readString(redLic).contains("RESULT: REDISTRIBUTABLE"));
            String crash = "@startcrash\ncrash when drawing\n@endcrash\n";
            String crashFull = new String(render("dist/full/plantuml.wasm", "crash-full", crash));
            String crashRed = new String(render(red.toString().substring(ROOT.toString().length() + 1), "crash-red", crash));
            check("crash panel: source QR on full", crashFull.contains("decode the qrcode") && crashFull.contains("<image"));
            check("crash panel: no QR without feature.crash.qrcode",
                    crashRed.contains("has crashed") && !crashRed.contains("qrcode") && !crashRed.contains("<image"));
            String redRel = red.toString().substring(ROOT.toString().length() + 1);
            for (String[] egg : new String[][]{{"sudoku", "@startuml\nsudoku 42\n@enduml\n"},
                    {"dedication", "@startuml\nWrite your own dedication!\n@enduml\n"}}) {
                byte[] on = render("dist/full/plantuml.wasm", egg[0] + "-full", egg[1]);
                byte[] off = render(redRel, egg[0] + "-red", egg[1]);
                check(egg[0] + " egg absent without feature.misc." + egg[0],
                        on.length > 0 && off.length > 0 && !java.util.Arrays.equals(on, off));
            }
        } else {
            System.out.println("[license-cases] dist/full-redistributable not built: binary effect cases skipped");
        }

        // The vendor check of ProvenanceGate: a Python cache left in a
        // downloaded tree is not a source and does not refuse the build.
        Path tree = Files.createTempDirectory("provenance-tree");
        Files.createDirectories(tree.resolve("tests/__pycache__"));
        Files.writeString(tree.resolve("tests/gv_test.py"), "");
        Files.writeString(tree.resolve("tests/__pycache__/gv_test.cpython-312.pyc"), "");
        String treeFiles = run(List.of("java", "build-tools/ProvenanceGate.java", "--tree", tree.toString()));
        check("provenance: a vendor tree's .py is checked, its __pycache__ is not",
                treeFiles.contains("tests/gv_test.py") && !treeFiles.contains("__pycache__"));

        // OpenJDK code (GPLv2 with the Classpath Exception) stays in files of
        // its own, under its license header.
        Path jdkDir = Files.createTempDirectory("provenance-jdk");
        String pin = "// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.base/share/classes/java/util/Random.java\n";
        String ce = " * particular file as subject to the \"Classpath\" exception as provided\n";
        String oracle = " * Copyright (c) 1995, 2024, Oracle and/or its affiliates. All rights reserved.\n";
        Files.writeString(jdkDir.resolve("Bare.java"), pin + "// PROVENANCE: test\nclass Bare {}\n");
        Files.writeString(jdkDir.resolve("Headed.java"), pin + "/*\n" + oracle + ce + " */\nclass Headed {}\n");
        check("provenance: a file pinned on OpenJDK without its license header is refused",
                run(List.of("java", "build-tools/ProvenanceGate.java", "--check", jdkDir.resolve("Bare.java").toString()))
                        .contains("UNLICENSED: "));
        check("provenance: a file pinned on OpenJDK with its license header passes",
                !run(List.of("java", "build-tools/ProvenanceGate.java", "--check", jdkDir.resolve("Headed.java").toString()))
                        .contains("[provenance] "));
        String modified = "diff --git a/T.java b/T.java\nindex 1..2 100644\n--- a/T.java\n+++ b/T.java\n"
                + "@@ -1,1 +1,2 @@\n class T {\n+" + oracle;
        String created = "diff --git a/N.java b/N.java\nnew file mode 100644\nindex 0..1\n--- /dev/null\n+++ b/N.java\n"
                + "@@ -0,0 +1,3 @@\n+/*\n+" + oracle + "+" + ce;
        String createdBare = "diff --git a/M.java b/M.java\nnew file mode 100644\nindex 0..1\n--- /dev/null\n+++ b/M.java\n"
                + "@@ -0,0 +1,2 @@\n+/*\n+" + oracle;
        String rewritten = "diff --git a/R.java b/R.java\ndissimilarity index 80%\nindex 1..2 100644\n--- a/R.java\n+++ b/R.java\n"
                + "@@ -1,1 +1,3 @@\n-class R {}\n+/*\n+" + oracle + "+" + ce;
        String plain = "--- a/P.java\n+++ b/P.java\n@@ -1,1 +1,2 @@\n class P {\n+" + pin
                + "--- a/Q.java\n+++ b/Q.java\n@@ -1,1 +1,2 @@\n class Q {\n+// ours\n";
        String[][] patches = {{"modified", modified, "MIXED: "}, {"created", created, null},
                {"createdBare", createdBare, "UNLICENSED: "}, {"rewritten", rewritten, null}, {"plain", plain, "MIXED: "}};
        for (String[] c : patches) {
            Path p = jdkDir.resolve(c[0] + ".patch");
            Files.writeString(p, c[1]);
            String o = run(List.of("java", "build-tools/ProvenanceGate.java", "--check", p.toString()));
            check("provenance: patch section " + c[0] + (c[2] == null ? " passes" : " refused (" + c[2].trim() + ")"),
                    c[2] == null ? !o.contains("[provenance] ") : o.contains(c[2]) && o.contains(c[0].equals("plain") ? "P.java" : ".java")
                            && !o.contains("Q.java"));
        }

        // The Thai word dictionary comes with the Thai locale data only.
        Path thConfig = WORK.resolve("locales-th.properties");
        String seq = Files.readString(Path.of("configs/sequence-png.properties")).replace("feature.locales=en", "feature.locales=fr,th");
        Files.writeString(thConfig, seq);
        String thRep = report("locales-th", thConfig.toString(), "module freetype\nres JdkLocaleData\n", base, List.of());
        String enRep = report("locales-en", "configs/sequence-png.properties", "module freetype\nres JdkLocaleData\n", base, List.of());
        check("feature.locales with th: the Thai dictionary and its MIT notice are listed",
                row(thRep, "thai-dictionary", "MIT") && thRep.contains("The Royal Institute, Thai Royal Government"));
        check("feature.locales without th: no Thai dictionary", !enRep.contains("thai-dictionary") && enRep.contains("RESULT: "));

        System.out.println("[license-cases] TOTAL : " + ok + "/" + total);
    }

    static void check(String name, boolean cond) {
        total++;
        if (cond) ok++;
        System.out.println("[license-cases] " + (cond ? "OK   " : "FAIL ") + name);
    }

    static String report(String name, String config, String components, List<String> fns, List<String> stdlib)
            throws Exception {
        Path out = WORK.resolve(name).resolve("licenses/LICENSE.md");
        int code = reportExit(name, config, components, fns, stdlib);
        if (code != 0) return "EXIT " + code;
        return Files.readString(out);
    }

    static String reportThemes(String name, List<String> fns, List<String> themes) throws Exception {
        int code = reportExit(name, "configs/full-redistributable.properties", "module freetype\nres ThemeData\n",
                fns, List.of(), themes);
        return code != 0 ? "EXIT " + code : Files.readString(WORK.resolve(name).resolve("licenses/LICENSE.md"));
    }

    static int reportExit(String name, String config, String components, List<String> fns, List<String> stdlib)
            throws Exception {
        return reportExit(name, config, components, fns, stdlib, List.of());
    }

    static int reportExit(String name, String config, String components, List<String> fns, List<String> stdlib,
            List<String> themes) throws Exception {
        Path inv = WORK.resolve("inv-" + name);
        Files.createDirectories(inv);
        Files.writeString(inv.resolve("linked-components.txt"), components);
        List<String> pad = new ArrayList<>(fns);
        Files.write(inv.resolve("linked-functions.txt"), pad);
        StringBuilder sd = new StringBuilder();
        for (String l : stdlib) sd.append("\"stdlib/").append(l).append("/puml.spm\",\n");
        Files.writeString(inv.resolve("StdlibData.java"), sd.toString());
        StringBuilder td = new StringBuilder("    private static final String[] NAMES = {\n");
        for (String t : themes) td.append("        \"").append(t).append("\",\n");
        Files.writeString(inv.resolve("ThemeData.java"), td.append("    };\n").toString());
        Process p = new ProcessBuilder("java", "build-tools/LicenseReport.java", name, config,
                WORK.resolve(name).resolve("licenses/LICENSE.md").toString(), inv.toString())
                .redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        return p.waitFor();
    }

    /** A Markdown table row of DOC starting with CELLS (padding ignored). */
    static boolean row(String doc, String... cells) {
        StringBuilder re = new StringBuilder("(?m)^\\|");
        for (String c : cells) re.append("\\s*").append(Pattern.quote(c)).append("\\s*\\|");
        return Pattern.compile(re.toString()).matcher(doc).find();
    }

    /** Every table of DOC has rows of one width (aligned in plain monospace). */
    static boolean aligned(String doc) {
        int width = -1;
        for (String l : doc.split("\n")) {
            if (!l.startsWith("|")) { width = -1; continue; }
            if (width == -1) width = l.length();
            else if (l.length() != width) return false;
        }
        return true;
    }

    /** A reduced copy of the repository holding what ThirdParty reads. */
    static Path tpRoot(String name) throws Exception {
        Path r = WORK.resolve("third-party").resolve(name);
        if (Files.exists(r))
            try (var w = Files.walk(r)) {
                for (Path f : w.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(f);
            }
        Files.createDirectories(r);
        for (String f : List.of("LICENSING.md", "THIRD-PARTY.md", "pom.xml", "Dockerfile")) copyTo(ROOT.resolve(f), r.resolve(f));
        for (String d : List.of("licenses", "patches/teavm", "patches/upstream", "src", "tests/fonts"))
            try (var w = Files.walk(ROOT.resolve(d))) {
                for (Path f : w.filter(Files::isRegularFile).toList()) {
                    String n = f.getFileName().toString();
                    if (d.equals("patches/upstream") && !n.equals("origin.properties") && !n.equals("files.list")) continue;
                    if (d.equals("src") && !n.endsWith(".java")) continue;
                    copyTo(f, r.resolve(ROOT.relativize(f)));
                }
            }
        try (var w = Files.walk(ROOT.resolve("third-party"), 2)) {
            for (Path dir : w.filter(Files::isDirectory).toList())
                try (var l = Files.list(dir)) {
                    for (Path f : l.filter(Files::isRegularFile).toList()) {
                        String n = f.getFileName().toString();
                        if (n.matches("fetch.*\\.sh") || n.equals("PROVENANCE.sha256") || n.equals("PROVENANCE.md"))
                            copyTo(f, r.resolve(ROOT.relativize(f)));
                    }
                }
        }
        try (var l = Files.list(ROOT.resolve("build-tools"))) {
            for (Path f : l.filter(p -> p.getFileName().toString().matches("Fetch.*\\.java")).toList())
                copyTo(f, r.resolve(ROOT.relativize(f)));
        }
        new ProcessBuilder("git", "init", "-q", r.toString()).start().waitFor();
        new ProcessBuilder("git", "-C", r.toString(), "add", "tests/fonts").start().waitFor();
        return r;
    }

    static void copyTo(Path from, Path to) throws Exception {
        Files.createDirectories(to.getParent());
        Files.copy(from, to, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    static String tpCheck(Path root) throws Exception {
        return runEnv(List.of("java", "build-tools/ThirdParty.java", "--check"), "THIRDPARTY_ROOT", root.toString());
    }

    static String runEnv(List<String> cmd, String var, String value) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        pb.environment().put(var, value);
        Process p = pb.start();
        String o = new String(p.getInputStream().readAllBytes());
        p.waitFor();
        return o;
    }

    static String run(List<String> cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String o = new String(p.getInputStream().readAllBytes());
        p.waitFor();
        return o;
    }

    /** render-puml through the Typst host with the given wasm (root-relative). */
    static byte[] render(String wasm, String name, String source) throws Exception {
        return render(wasm, name, source, "svg");
    }

    static byte[] render(String wasm, String name, String source, String format) throws Exception {
        Path dir = WORK.resolve(name);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("case.puml"), source);
        String rel = ROOT.relativize(dir).toString();
        Path typ = dir.resolve("case.typ");
        Files.writeString(typ, "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/" + rel + "/case.puml\")\n"
                + "#metadata(array(render-puml(src, format: \"" + format + "\"))) <bytes>\n");
        byte[] json = ApiByteCases.exec(List.of("typst", "eval", "--root", ROOT.toString(),
                "--font-path", ROOT.resolve("tests/fonts").toString(), "--input", "plantuml-wasm=/" + wasm,
                "--in", typ.toString(), ApiByteCases.values("<bytes>")), null, null);
        return ApiByteCases.decodeJsonBytes(json);
    }
}
