// PROVENANCE: our own build tool. Category: GLUE (build). Source-launch from the
// project root: `java build-tools/LicenseReport.java <name> <config> <out licenses/LICENSE.md>
// [<inventory dir>]` (default inventory: the build's own files under target/;
// tests/LicenseCases.java passes synthetic ones).
//
// Writes the licenses/ folder of one named build, the folder a redistributor
// ships with the wasm: LICENSE.md (what the binary contains, whether and how
// it may be shared, its source and credits), the license texts it needs,
// NOTICE, and a README.md telling a reader of the project that ships it why
// the folder is there. Inputs: the component
// registry and the license table of THIRD-PARTY.md (the single source: the
// human documentation IS the data), the build's config file, and the
// inventory of what the binary actually contains, written by
// PostprocessDriver (target/linked-components.txt: merged C modules and
// resource modules; target/linked-functions.txt: TeaVM function names) plus
// the embedded stdlib keys (generated StdlibData.java). Configuration alone
// would over-report: tree-shaking decides what is linked.
//
// Never fails the build on a clash (building and running a binary yourself is
// always allowed); prints a loud warning instead. Fails on an inconsistent
// registry or an unreadable inventory, so a wrong report cannot be produced.

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LicenseReport {

    record License(String id, String kind, boolean gpl3, String note, String link) {}

    static final class Component {
        String id, title;
        final Map<String, String> f = new LinkedHashMap<>();
        List<String> licenses() { return split(f.getOrDefault("license", "")); }
        List<String> texts() { return split(f.getOrDefault("texts", "")); }
        List<String> pins() { return split(f.getOrDefault("pins", "")); }
        boolean data() { return "data".equals(f.get("nature")); }
    }

    static final Path REGISTRY = Path.of("THIRD-PARTY.md");
    static Path COMPONENTS = Path.of("target/linked-components.txt");
    static Path FUNCTIONS = Path.of("target/linked-functions.txt");
    static Path STDLIB = Path.of("target/generated-sources/wasm/org/plantumlwasm/embed/StdlibData.java");
    static Path THEMES = Path.of("target/generated-sources/wasm/org/plantumlwasm/embed/ThemeData.java");

    static Set<String> modules = new TreeSet<>(), res = new TreeSet<>(), stdlib = new TreeSet<>(), themes = new TreeSet<>();
    static List<String> functions;
    static Map<String, String> config = new LinkedHashMap<>();
    static final Map<String, Boolean> javaCache = new LinkedHashMap<>();

    public static void main(String[] args) throws IOException {
        if (args.length != 3 && args.length != 4) {
            System.err.println("usage: LicenseReport <name> <config.properties> <out licenses/LICENSE.md> [<inventory dir>]");
            System.exit(2);
        }
        if (args.length == 4) {
            Path inv = Path.of(args[3]);
            COMPONENTS = inv.resolve("linked-components.txt");
            FUNCTIONS = inv.resolve("linked-functions.txt");
            STDLIB = inv.resolve("StdlibData.java");
            THEMES = inv.resolve("ThemeData.java");
        }
        String name = args[0];
        // Unset axes take their OFF value, the pom's (as in Build.java).
        String pom = Files.readString(Path.of("pom.xml"));
        int ps = pom.indexOf("<properties>"), pe = pom.indexOf("</properties>", ps);
        Matcher pm = Pattern.compile("<([a-zA-Z][\\w.]*+)(?:\\s*/>|>([^<]*)</\\1>)").matcher(pom.substring(ps, pe));
        while (pm.find()) config.put(pm.group(1), pm.group(2) == null ? "" : pm.group(2).trim());
        for (String l : Files.readAllLines(Path.of(args[1]))) {
            String t = l.trim();
            if (t.isEmpty() || t.startsWith("#") || !t.contains("=")) continue;
            int eq = t.indexOf('=');
            config.put(t.substring(0, eq).trim(), t.substring(eq + 1).trim());
        }
        for (String l : Files.readAllLines(COMPONENTS)) {
            if (l.startsWith("module ")) modules.add(l.substring(7).trim());
            else if (l.startsWith("res ")) res.add(l.substring(4).trim());
        }
        functions = Files.readAllLines(FUNCTIONS);
        if (Files.exists(STDLIB)) {
            Matcher m = Pattern.compile("\"stdlib/([^/\"]+)/").matcher(Files.readString(STDLIB));
            while (m.find()) stdlib.add(m.group(1));
        }
        // The embedded theme names: the NAMES array of the generated ThemeData.
        if (Files.exists(THEMES)) {
            Matcher block = Pattern.compile("(?s)String\\[\\] NAMES = \\{(.*?)\\};").matcher(Files.readString(THEMES));
            if (block.find()) {
                Matcher m = Pattern.compile("\"([^\"]+)\"").matcher(block.group(1));
                while (m.find()) themes.add(m.group(1));
            }
        }

        Map<String, License> lic = new LinkedHashMap<>();
        List<Component> comps = new ArrayList<>();
        parseRegistry(lic, comps);

        // The inventory must be readable: PlantUML and TeaVM code are in every
        // binary, so their packages must match function names.
        if (!javaPresent("net.sourceforge.plantuml.BlockUmlBuilder") || !javaPresent("org.teavm.runtime.Allocator"))
            fail("the TeaVM function names in " + FUNCTIONS + " do not match the expected"
                    + " package form; LicenseReport.javaPresent needs adapting");

        // Files of the project the configuration embeds (fonts, themes): their
        // license is the builder's to establish; listed, never guessed.
        List<List<String>> userFiles = new ArrayList<>();
        Set<String> userThemes = new TreeSet<>();
        for (String[] k : new String[][]{{"feature.fonts.default", "font"}, {"feature.embed.themes", "theme"}})
            for (String e : config.getOrDefault(k[0], "").split(","))
                if (UserFontDataGenerator.isPath(e)) {
                    userFiles.add(List.of(e.strip(), "your " + k[1] + " file", "remove it from " + k[0]));
                    if (k[1].equals("theme")) userThemes.add(ThemeDataGenerator.userThemeName(e));
                }

        // Every embedded theme must have its license in the registry: a theme
        // added upstream fails here instead of shipping unaccounted for.
        for (String t : themes) {
            if (userThemes.contains(t)) continue;
            boolean covered = false;
            for (Component c : comps)
                for (String alt : c.f.get("present").split("\\|"))
                    if (alt.trim().equals("theme " + t)) covered = true;
            if (!covered) fail("embedded theme '" + t + "' has no component in THIRD-PARTY.md (read its header, add it)");
        }

        // Every C module and data module of the binary is claimed by a record
        // (its `present` condition or its `contains` list): nothing ships
        // unaccounted for. UserFontData holds the builder's own font files.
        List<String> unclaimed = new ArrayList<>();
        for (String[] kind : new String[][]{{"module", null}, {"res", null}})
            for (String item : kind[0].equals("module") ? modules : res) {
                if (item.equals("UserFontData")) continue;
                boolean ok = false;
                for (Component c : comps) {
                    String claims = (c.f.get("present") + " | " + c.f.getOrDefault("contains", "").replace(",", " |"))
                            .replaceAll("\\s+", " ");
                    for (String alt : claims.split("\\|"))
                        for (String atom : alt.split("&")) {
                            String a = atom.trim();
                            if (a.equals(kind[0] + " " + item) || (kind[0].equals("res") && a.startsWith("res ")
                                    && item.startsWith(a.substring(4)))) ok = true;
                        }
                }
                if (!ok) unclaimed.add(kind[0] + " " + item);
            }
        if (!unclaimed.isEmpty())
            fail("the binary contains " + String.join(", ", unclaimed) + ", which no record of THIRD-PARTY.md claims"
                    + " (add it to the `present` or `contains` of the component it comes from)");

        List<Component> present = new ArrayList<>();
        Map<Component, String> why = new LinkedHashMap<>();
        for (Component c : comps) {
            String w = presence(c.f.get("present"));
            if (w != null) { present.add(c); why.put(c, w); }
        }

        // Clash: a present CODE component under a strong copyleft makes the
        // whole distributed binary take that license; every present CODE
        // component whose license cannot join it clashes. Data components are
        // aggregated files and do not combine (GPLv3 §5, "aggregate").
        List<Component> strong = new ArrayList<>();
        for (Component c : present)
            if (!c.data()) for (String l : c.licenses()) if (lic.get(l).kind().equals("strong")) { strong.add(c); break; }
        List<Component> incompatible = new ArrayList<>();
        if (!strong.isEmpty())
            for (Component c : present)
                if (!c.data()) for (String l : c.licenses()) if (!lic.get(l).gpl3()) { incompatible.add(c); break; }
        boolean clash = !incompatible.isEmpty();
        List<Component> unknown = new ArrayList<>();
        for (Component c : present)
            for (String l : c.licenses()) if (lic.get(l).kind().equals("unknown")) { unknown.add(c); break; }

        // dst = <dist>/<name>/licenses/LICENSE.md: the folder to ship is its directory.
        Path dst = Path.of(args[2]);
        Path pack = dst.getParent() != null ? dst.getParent() : Path.of(".");
        Set<String> texts = new TreeSet<>();
        for (Component c : present) texts.addAll(c.texts());
        for (String t : texts)
            if (!Files.exists(Path.of("licenses", t))) fail("licenses/" + t + " is missing (registry: THIRD-PARTY.md)");
        Set<String> usedLicenses = new TreeSet<>();
        for (Component c : present) usedLicenses.addAll(c.licenses());
        List<String> sourceParts = new ArrayList<>(), credits = new ArrayList<>();
        List<List<String>> conditions = new ArrayList<>();
        for (Component c : present) {
            String d = c.f.get("duty");
            if (d == null || unknown.contains(c)) continue;
            if (d.contains("offer the corresponding source")) sourceParts.add(c.id);
            else if (d.startsWith("credit ")) credits.add(creditLine(d));
            else conditions.add(List.of(c.id, d));
        }
        String source = sourceLocation();
        List<List<String>> licenseRows = new ArrayList<>();
        for (String l : usedLicenses) licenseRows.add(List.of(l, lic.get(l).link()));
        List<List<String>> partRows = new ArrayList<>();
        for (Component c : present)
            partRows.add(List.of(c.id, String.join(", ", c.licenses()), c.f.getOrDefault("copyright", "")));

        List<String> out = new ArrayList<>();
        out.add("# plantuml.wasm, build `" + name + "`: licenses");
        out.add("");
        out.add("What this binary contains and how to share it, generated from THIRD-PARTY.md and the");
        out.add("binary itself. A careful, good-faith best effort, but it may contain mistakes: it is not");
        out.add("legal advice. Have it reviewed before you publish the binary.");
        out.add("");
        out.add("## Can I share it?");
        out.add("");
        if (clash) {
            out.add("**No** (RESULT: NOT REDISTRIBUTABLE): two of its parts have licenses that cannot both be");
            out.add("honored in one shared file. You may build it, run it, use it in your organization, run it");
            out.add("on your server and publish the diagrams; you may not give the `.wasm` to others.");
            out.add("");
            out.add("To make it shareable, turn off one side in the configuration (CLASH):");
            out.add("");
            List<List<String>> rows = new ArrayList<>();
            for (Component c : strong)
                rows.add(List.of(c.id, String.join(", ", c.licenses()), "requires the whole file under its license",
                        c.f.getOrDefault("remove", "")));
            for (Component c : incompatible) {
                List<String> bad = new ArrayList<>();
                for (String l : c.licenses()) if (!lic.get(l).gpl3()) bad.add(l);
                rows.add(List.of(c.id, String.join(", ", bad), "cannot be part of such a file",
                        c.f.getOrDefault("remove", "")));
            }
            out.addAll(table(List.of("part", "license", "conflict", "to turn it off"), rows));
            out.add("");
            out.add("`configs/full-redistributable.properties` turns off the first group.");
        } else {
            out.add("**Yes** (RESULT: REDISTRIBUTABLE). Using it yourself needs nothing. To give it to others");
            out.add("(publish it, ship it in a package or an app, serve it to browsers):");
            out.add("");
            out.add("1. **Ship this `licenses/` folder** with `plantuml.wasm`, unchanged. A link is not enough:");
            out.add("   most of these licenses require their text to travel with the binary.");
            if (source != null) {
                out.add("2. **Keep the source public**: the \"Source code\" section below points to it.");
            } else {
                out.add("2. **Say where the source is**: this build has uncommitted changes, so replace the");
                out.add("   address in the \"Source code\" section below with a public address of these exact");
                out.add("   sources (or commit, push and rebuild).");
            }
            out.add("   Required by: " + (sourceParts.isEmpty() ? "none of its parts" : String.join(", ", sourceParts)) + ".");
            if (credits.isEmpty()) out.add("3. **Credits**: none needed for this build.");
            else {
                // The folder is the documentation that accompanies the binary,
                // where FTL and IJG ask for the credit: its README.md gives it.
                out.add("3. **Credits**: the README.md of this folder gives the ones its parts require in");
                out.add("   the documentation of the binary, so shipping the folder gives them:");
                for (String c : credits) out.add("   - " + c);
            }
        }
        if (!unknown.isEmpty() || !userFiles.isEmpty()) {
            out.add("");
            out.add("## Caution");
            if (!userFiles.isEmpty()) {
                out.add("");
                out.add("Your configuration embeds these files: check that their license lets you share them,");
                out.add("and ship it along (add its text to `licenses/`).");
                out.add("");
                out.addAll(table(List.of("file", "what", "to leave it out"), userFiles));
            }
            if (!unknown.isEmpty()) {
                out.add("");
                out.add("No license is established upstream for these parts (PlantUML ships them anyway):");
                out.add("");
                List<List<String>> rows = new ArrayList<>();
                for (Component c : unknown)
                    rows.add(List.of(c.id, c.title, c.f.getOrDefault("remove", "leave it out of feature.embed.stdlib")));
                out.addAll(table(List.of("part", "what", "to leave it out"), rows));
            }
        }
        if (!conditions.isEmpty()) {
            out.add("");
            out.add("## Other conditions");
            out.add("");
            out.addAll(table(List.of("part", "condition"), conditions));
        }
        out.add("");
        out.add("## Source code");
        out.add("");
        out.add(source != null ? source
                : "<REPLACE with the public address of the exact sources of this binary>");
        out.add("");
        out.add("Its build fetches every third-party source from the pinned upstream locations of its");
        out.add("THIRD-PARTY.md, checked by hash.");
        out.add("");
        out.add("## What is inside (" + present.size() + " parts)");
        out.add("");
        out.addAll(table(List.of("part", "license", "copyright"), partRows));
        out.add("");
        out.add("## The licenses online");
        out.add("");
        out.addAll(table(List.of("license", "link"), licenseRows));

        // The folder to ship: rebuilt from scratch so nothing stale remains.
        if (Files.exists(pack))
            try (var w = Files.walk(pack)) {
                for (Path f : w.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(f);
            }
        Files.createDirectories(pack);
        for (String t : texts) Files.copy(Path.of("licenses", t), pack.resolve(t));
        // The project's NOTICE points to files of the repository: the
        // folder's own keeps its copyright line and points inside the folder.
        String copyright = Files.readAllLines(Path.of("NOTICE")).get(0);
        Files.write(pack.resolve("NOTICE"), List.of(copyright, "",
                "This binary includes third-party software, each part under its own license:",
                "see LICENSE.md and the license texts in this folder."));
        Files.write(dst, out);
        // For whoever finds this folder in a project that uses the wasm.
        int others = present.size() - 1;
        long realLicenses = usedLicenses.stream().filter(l -> !lic.get(l).kind().equals("unknown")).count();
        Files.write(pack.resolve("README.md"), List.of(
                "# Why this folder?",
                "",
                "It comes with `plantuml.wasm`, a WebAssembly build of PlantUML (the diagram tool,",
                "https://plantuml.com) that this project uses.",
                "",
                "That one file bundles PlantUML with " + others + " other components it needs (libraries,",
                "fonts, data sets), under " + realLicenses + " different licenses. Each",
                "component keeps its own license, and most of these licenses require their text to",
                "travel with the binary: hence the many files here. They apply to `plantuml.wasm`",
                "only, not to the rest of this project.",
                "",
                "- `LICENSE.md`: what the binary contains, who wrote it, under which license, and",
                "  where its source code is;",
                "- `NOTICE`: the copyright notice of the build;",
                "- the `.txt` files: the license texts."));
        if (!credits.isEmpty()) {
            List<String> credit = new ArrayList<>(List.of("", "## Credits", ""));
            for (String c : credits) credit.add("- " + c + ".");
            Files.write(pack.resolve("README.md"), credit, java.nio.file.StandardOpenOption.APPEND);
        }
        if (pack.getParent() != null)       // the report's former places
            for (String old : List.of("LICENSE.md", "LICENSE.txt")) Files.deleteIfExists(pack.getParent().resolve(old));

        if (clash) {
            String bar = "!".repeat(78);
            System.out.println(bar);
            System.out.println("!! LICENSE CLASH in build \"" + name + "\": NOT REDISTRIBUTABLE (fine to run yourself)");
            for (Component s : strong) System.out.println("!!   " + s.id + " (" + String.join(", ", s.licenses()) + ")");
            for (Component c : incompatible) System.out.println("!!   vs " + c.id + " (" + String.join(", ", c.licenses()) + ")");
            System.out.println("!! Details and how to lift it: " + dst);
            System.out.println(bar);
        } else {
            System.out.println("[license] build \"" + name + "\": redistributable, " + present.size()
                    + " components" + (unknown.isEmpty() ? "" : ", " + unknown.size() + " caution(s)")
                    + (userFiles.isEmpty() ? "" : ", " + userFiles.size() + " file(s) of yours to check") + " → " + dst);
        }
    }

    /** "<https url of the repository> commit <sha>" when the build runs on a
     *  clean git checkout with an origin remote, else null (uncommitted
     *  changes cannot be pointed at). The Makefile reads git on the host
     *  (HOST_GIT, "<sha> clean|dirty <url>"), since git in the container
     *  cannot read a submodule; without it, git is asked here. */
    static String sourceLocation() {
        try {
            String sha, dirty, url;
            String[] host = System.getenv().getOrDefault("HOST_GIT", "").trim().split(" ", 3);
            if (host.length == 3) {
                sha = host[0];
                dirty = host[1].equals("clean") ? "" : host[1];
                url = host[2];
            } else {
                sha = git("rev-parse", "HEAD");
                dirty = git("status", "--porcelain");
                url = git("config", "--get", "remote.origin.url");
            }
            if (sha == null || dirty == null || !dirty.isEmpty() || url == null || url.isEmpty()) return null;
            Matcher m = Pattern.compile("^(?:ssh://)?git@([^:/]+)[:/](.+?)(?:\\.git)?$").matcher(url);
            if (m.matches()) url = "https://" + m.group(1) + "/" + m.group(2);
            else url = url.replaceFirst("\\.git$", "");
            return url + " commit " + sha;
        } catch (Exception e) {
            return null;
        }
    }

    static String git(String... args) throws Exception {
        List<String> cmd = new ArrayList<>(List.of("git"));
        cmd.addAll(List.of(args));
        Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        String o = new String(p.getInputStream().readAllBytes()).strip();
        return p.waitFor() == 0 ? o : null;
    }

    /** A Markdown table padded with spaces, aligned in plain monospace too. */
    static List<String> table(List<String> head, List<List<String>> rows) {
        int[] w = new int[head.size()];
        List<List<String>> all = new ArrayList<>();
        all.add(head);
        for (List<String> r : rows) all.add(r.stream().map(x -> x.replace("|", "\\|")).toList());
        for (List<String> r : all) for (int i = 0; i < w.length; i++) w[i] = Math.max(w[i], Math.max(3, r.get(i).length()));
        List<String> out = new ArrayList<>();
        for (int k = 0; k < all.size(); k++) {
            StringBuilder b = new StringBuilder("|");
            for (int i = 0; i < w.length; i++) b.append(' ').append(String.format("%-" + w[i] + "s", all.get(k).get(i))).append(" |");
            out.add(b.toString());
            if (k == 0) {
                StringBuilder d = new StringBuilder("|");
                for (int i = 0; i < w.length; i++) d.append(' ').append("-".repeat(w[i])).append(" |");
                out.add(d.toString());
            }
        }
        return out;
    }

    /** The text to copy for a `credit ...` duty: its quoted sentence, else the rest. */
    static String creditLine(String duty) {
        Matcher m = Pattern.compile("\"([^\"]+)\"").matcher(duty);
        if (m.find()) return m.group(1);
        return duty.substring("credit ".length());
    }

    static String label(Component c) { return c.id + " (" + c.title + ")"; }

    /** Returns the satisfied alternative of a `present` condition, or null. */
    static String presence(String cond) {
        if (cond == null) fail("component without `present`");
        cond = cond.replaceAll("\\s+", " ");
        for (String alt : cond.split("\\|")) {
            boolean ok = true;
            for (String atom : alt.split("&")) if (!atom(atom.trim())) { ok = false; break; }
            if (ok) return alt.trim();
        }
        return null;
    }

    static boolean atom(String a) {
        if (a.equals("always")) return true;
        int sp = a.indexOf(' ');
        if (sp < 0) fail("bad condition atom: " + a);
        String kind = a.substring(0, sp), arg = a.substring(sp + 1).trim();
        switch (kind) {
            case "module": return modules.contains(arg);
            case "res": for (String r : res) if (r.startsWith(arg)) return true; return false;
            case "stdlib": return stdlib.contains(arg);
            case "theme": return themes.contains(arg);
            case "java": return javaPresent(arg);
            case "config": {
                boolean neg = arg.contains("!=");
                String[] kv = arg.split(neg ? "!=" : "=", 2);
                if (!config.containsKey(kv[0].trim())) fail("unknown config key in registry: " + kv[0]);
                String v = config.get(kv[0].trim()), want = kv.length > 1 ? kv[1].trim() : "";
                return neg != v.equals(want);
            }
            default: fail("bad condition atom: " + a); return false;
        }
    }

    /** A class is linked when a TeaVM function belongs to it. TeaVM
     *  (minifying=false) names functions <kind>_<package initials>_<Class>_<member>,
     *  e.g. meth_nspf_FlashCodeUtilsZxing_exportFlashcode for
     *  net.sourceforge.plantuml.flashcode.FlashCodeUtilsZxing; inner classes
     *  are Outer_Inner. Initials alone collide (nsps = sudoku, style,
     *  sequencediagram...), hence the registry names a CLASS. */
    static boolean javaPresent(String fqcn) {
        return javaCache.computeIfAbsent(fqcn, d -> {
            String[] seg = d.split("\\.");
            if (seg.length < 2 || !Character.isUpperCase(seg[seg.length - 1].charAt(0)) && !seg[seg.length - 1].contains("__"))
                fail("`java` condition must name a class: " + d);
            StringBuilder ini = new StringBuilder();
            for (int i = 0; i < seg.length - 1; i++) ini.append(seg[i].charAt(0));
            Pattern p = Pattern.compile("^[a-z]+_" + Pattern.quote(ini.toString()) + "_"
                    + Pattern.quote(seg[seg.length - 1].replace('$', '_')) + "(_|$)");
            for (String fn : functions) if (p.matcher(fn).find()) return true;
            return false;
        });
    }

    static void parseRegistry(Map<String, License> lic, List<Component> comps) throws IOException {
        parseRegistry(REGISTRY, lic, comps);
    }

    /** The license table and the component records of REGISTRY. A record is
     *  `### \`id\`: title` then `- key: value` lines; a value continues on
     *  the following lines indented by two spaces (kept as Markdown). The
     *  records end at the next `## ` heading. */
    static void parseRegistry(Path registry, Map<String, License> lic, List<Component> comps) throws IOException {
        List<String> lines = Files.readAllLines(registry);
        int i = 0;
        while (i < lines.size() && !lines.get(i).equals("## Licenses")) i++;
        for (; i < lines.size() && !lines.get(i).equals("## Components"); i++) {
            String l = lines.get(i);
            if (!l.startsWith("|") || l.matches("\\|\\s*License\\s*\\|.*") || l.matches("[|:\\s-]+")) continue;
            String[] c = l.split("\\|", -1);
            if (c.length < 6) fail("bad license row (License | kind | gpl3 | Note | Link): " + l);
            String id = c[1].trim(), kind = c[2].trim(), g = c[3].trim();
            if (!Set.of("permissive", "exception", "library", "file", "strong", "unknown").contains(kind))
                fail("bad license kind: " + l);
            lic.put(id, new License(id, kind, g.equals("yes"), c[4].trim(), c[5].trim()));
        }
        if (lic.isEmpty()) fail("no license table in " + registry);
        Pattern head = Pattern.compile("^### `([a-z0-9.-]+)`: (.+)$");
        Pattern field = Pattern.compile("^- ([a-z]+):\\s*(.*)$");
        Component cur = null;
        String lastKey = null;
        Set<String> ids = new LinkedHashSet<>();
        if (i < lines.size()) i++;                       // past "## Components"
        for (; i < lines.size() && !lines.get(i).startsWith("## "); i++) {
            String line = lines.get(i);
            Matcher h = head.matcher(line);
            if (h.matches()) {
                cur = new Component(); cur.id = h.group(1); cur.title = h.group(2); comps.add(cur);
                if (!ids.add(cur.id)) fail("duplicate component id: " + cur.id);
                lastKey = null;
                continue;
            }
            Matcher m = field.matcher(line);
            if (cur != null && m.matches()) { cur.f.put(m.group(1), m.group(2).trim()); lastKey = m.group(1); }
            else if (cur != null && lastKey != null && line.startsWith("  "))
                cur.f.put(lastKey, (cur.f.get(lastKey) + "\n" + line.substring(2)).strip());
            else if (line.isBlank()) lastKey = null;
        }
        for (Component c : comps) {
            for (String k : List.of("license", "nature", "present", "copyright"))
                if (!c.f.containsKey(k)) fail("component " + c.id + " lacks `" + k + "`");
            if (!Set.of("code", "data").contains(c.f.get("nature"))) fail("component " + c.id + ": bad nature");
            for (String l : c.licenses()) if (!lic.containsKey(l)) fail("component " + c.id + ": license " + l + " not in the table");
        }
    }

    static List<String> split(String s) {
        List<String> r = new ArrayList<>();
        for (String x : s.split(",")) if (!x.isBlank()) r.add(x.trim().replaceAll("\\s+", " "));
        return r;
    }

    static void fail(String msg) {
        System.err.println("LicenseReport: " + msg);
        System.exit(1);
    }
}
