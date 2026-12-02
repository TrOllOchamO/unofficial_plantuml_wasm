// PROVENANCE: our own build tool. Category: GLUE (build).
//
// Keeps the third-party records honest. The component registry
// THIRD-PARTY.md is the single source of truth; this tool ties it to what the
// repository actually pins, so that nothing about third-party code drifts
// silently:
//
//   java build-tools/ThirdParty.java --check          (run by every build)
//   java build-tools/ThirdParty.java --review <id>    (make license-review ID=<id>)
//
// A PIN is something of the repository that fixes third-party content, found
// automatically (never declared): a third-party/<dir> (fetch scripts and the
// PROVENANCE.sha256 of its tree), a patches/upstream/<origin> (repo, ref and
// the list of materialized files), a Maven dependency of pom.xml, a pin of
// the Dockerfile (base images, the TeaVM clone and its patch, emsdk, ARG
// *_VERSION) and a build-tools/Fetch*.java download. Its FINGERPRINT is the
// hash of what fixes the content (pinned sha256 values, versions, file lists).
//
// --check refuses (exit 1, one line per problem, each with its remedy):
//   - a pin no component claims (and that the "Not shipped" section of
//     THIRD-PARTY.md does not list): new third-party content without a record;
//   - a component naming a pin that does not exist;
//   - a component whose pins changed since its record was reviewed (the
//     `reviewed` stamp no longer matches): a version bump or a new ported file
//     must be looked at, then stamped with --review;
//   - a `version` that its pins do not contain, or a title repeating it;
//   - a license text of licenses/ no component cites;
//   - an `UPSTREAM: repo@ref` header of src/ with no patches/upstream origin;
//   - a version written in the hand-written LICENSING.md or NOTICE (versions
//     live in the records).
//
// Paths can be redirected for the harness: env THIRDPARTY_ROOT (default ".").

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ThirdParty {

    /** A pin: its fingerprint and the text a `version` must appear in. */
    record Pin(String key, String fingerprint, String text) {}

    static Path ROOT = Path.of(System.getenv().getOrDefault("THIRDPARTY_ROOT", "."));
    static final Pattern SHA = Pattern.compile("\\b[0-9a-f]{64}\\b");
    static final String REGISTRY = "THIRD-PARTY.md";
    static final List<String> HAND_WRITTEN = List.of("LICENSING.md", "NOTICE");

    public static void main(String[] args) throws Exception {
        if (args.length >= 1 && args[0].equals("--check")) System.exit(check() ? 0 : 1);
        if (args.length == 2 && args[0].equals("--review")) { review(args[1]); return; }
        System.err.println("usage: ThirdParty --check | --review <component id>");
        System.exit(2);
    }

    // --- pins ---------------------------------------------------------------

    static Map<String, Pin> discover() throws IOException {
        Map<String, Pin> pins = new TreeMap<>();
        // third-party/<dir> and third-party/<dir>/<sub>: fetch scripts + tree manifest.
        List<Path> dirs = new ArrayList<>();
        try (var s = Files.walk(ROOT.resolve("third-party"), 2)) {
            s.filter(Files::isDirectory).forEach(dirs::add);
        }
        for (Path d : dirs) {
            List<Path> fetch = new ArrayList<>();
            try (var s = Files.list(d)) {
                s.filter(f -> f.getFileName().toString().matches("fetch.*\\.sh")).sorted().forEach(fetch::add);
            }
            Path manifest = d.resolve("PROVENANCE.sha256");
            if (fetch.isEmpty() && !Files.exists(manifest)) continue;
            StringBuilder fp = new StringBuilder(), text = new StringBuilder();
            if (Files.exists(manifest)) fp.append(sha(Files.readAllBytes(manifest)));
            for (Path f : fetch) {
                String body = Files.readString(f);
                fp.append(String.join(",", new TreeSet<>(shas(body))));
                text.append(body).append('\n');
            }
            Path prov = d.resolve("PROVENANCE.md");
            if (Files.exists(prov)) text.append(Files.readString(prov));
            String key = ROOT.relativize(d).toString();
            pins.put(key, new Pin(key, sha(fp.toString()), text.toString()));
        }
        // patches/upstream/<origin>
        try (var s = Files.list(ROOT.resolve("patches/upstream"))) {
            for (Path d : s.filter(Files::isDirectory).sorted().toList()) {
                String origin = Files.readString(d.resolve("origin.properties"));
                String list = Files.exists(d.resolve("files.list")) ? Files.readString(d.resolve("files.list")) : "";
                String key = ROOT.relativize(d).toString();
                pins.put(key, new Pin(key, sha(origin + list), origin));
            }
        }
        // Maven dependencies of pom.xml (${property} versions resolved).
        String pom = Files.readString(ROOT.resolve("pom.xml"));
        Map<String, String> props = new LinkedHashMap<>();
        Matcher pm = Pattern.compile("<([a-zA-Z][\\w.]*)>([^<]*)</\\1>").matcher(
                pom.substring(pom.indexOf("<properties>"), pom.indexOf("</properties>")));
        while (pm.find()) props.put(pm.group(1), pm.group(2).trim());
        Matcher dm = Pattern.compile("(?s)<dependency>(.*?)</dependency>").matcher(pom);
        while (dm.find()) {
            String g = tag(dm.group(1), "groupId"), a = tag(dm.group(1), "artifactId"), v = tag(dm.group(1), "version");
            Matcher ref = Pattern.compile("\\$\\{([^}]+)}").matcher(v);
            if (ref.matches()) v = props.getOrDefault(ref.group(1), v);
            String key = "maven/" + g + ":" + a;
            pins.put(key, new Pin(key, sha(key + "@" + v), v));
        }
        // Dockerfile pins.
        Path df = ROOT.resolve("Dockerfile");
        for (String line : Files.readAllLines(df)) {
            Matcher m;
            String key = null;
            if ((m = Pattern.compile("^FROM\\s+(?:\\S+/)?([^/\\s]+)(?:\\s|$)").matcher(line)).find()) key = "image/" + m.group(1);
            else if ((m = Pattern.compile("git clone .*--branch\\s+\\S+\\s+\\S*/([^/\\s]+?)(?:\\.git)?\\s").matcher(line)).find()) key = "image/" + m.group(1);
            else if (line.contains("emsdk install")) key = "image/emsdk";
            else if ((m = Pattern.compile("^ARG\\s+([A-Z0-9]+)_VERSION=").matcher(line)).find()) key = "image/" + m.group(1).toLowerCase();
            if (key == null) continue;
            String fp = line.strip();
            if (key.equals("image/teavm")) {     // the clone is patched: the patch is part of the pin
                try (var s = Files.list(ROOT.resolve("patches/teavm"))) {
                    for (Path p : s.filter(f -> f.toString().endsWith(".patch")).sorted().toList())
                        fp += sha(Files.readAllBytes(p));
                }
            }
            pins.put(key, new Pin(key, sha(fp), line));
        }
        // Third-party font files committed to the repository.
        try {
            Process p = new ProcessBuilder("git", "-C", ROOT.toString(), "ls-files", "*.ttf", "*.otf")
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            for (String f : new String(p.getInputStream().readAllBytes()).split("\n")) {
                if (f.isBlank()) continue;
                String key = "file/" + f.strip();
                pins.put(key, new Pin(key, sha(Files.readAllBytes(ROOT.resolve(f.strip()))), f));
            }
            p.waitFor();
        } catch (IOException | InterruptedException e) {
            throw new IOException("git ls-files failed: committed font files cannot be listed", e);
        }
        // build-tools/Fetch*.java downloads.
        try (var s = Files.list(ROOT.resolve("build-tools"))) {
            for (Path f : s.filter(p -> p.getFileName().toString().matches("Fetch.*\\.java")).sorted().toList()) {
                String body = Files.readString(f);
                Set<String> h = new TreeSet<>(shas(body));
                String key = ROOT.relativize(f).toString();
                pins.put(key, new Pin(key, sha(h.isEmpty() ? body : String.join(",", h)), body));
            }
        }
        return pins;
    }

    /** Adds the `file/<path>` pins the records name explicitly (a file of
     *  the repository derived from third-party data): fingerprint = content. */
    static void addFilePins(Map<String, Pin> pins, List<LicenseReport.Component> comps) throws IOException {
        for (LicenseReport.Component c : comps)
            for (String k : c.pins())
                if (k.startsWith("file/") && !pins.containsKey(k) && Files.isRegularFile(ROOT.resolve(k.substring(5))))
                    pins.put(k, new Pin(k, sha(Files.readAllBytes(ROOT.resolve(k.substring(5)))), ""));
    }

    /** The review stamp of a component: its pins and their fingerprints. */
    static String stamp(List<String> keys, Map<String, Pin> pins) {
        StringBuilder b = new StringBuilder();
        for (String k : new TreeSet<>(keys)) {
            Pin p = pins.get(k);
            b.append(k).append('=').append(p == null ? "missing" : p.fingerprint()).append(';');
        }
        return sha(b.toString()).substring(0, 12);
    }

    // --- check ----------------------------------------------------------------

    static boolean check() throws Exception {
        List<String> errors = new ArrayList<>();
        Map<String, LicenseReport.License> lic = new LinkedHashMap<>();
        List<LicenseReport.Component> comps = new ArrayList<>();
        LicenseReport.parseRegistry(ROOT.resolve(REGISTRY), lic, comps);
        Map<String, Pin> pins = discover();
        addFilePins(pins, comps);
        Map<String, String> notShipped = notShipped();

        Set<String> claimed = new TreeSet<>();
        for (LicenseReport.Component c : comps) {
            List<String> keys = c.pins();
            if (keys.isEmpty()) {
                errors.add(c.id + ": no `pins` (what of the repository fixes this component: run --check output keys)");
                continue;
            }
            for (String k : keys) {
                if (k.equals("builder")) continue;
                if (!pins.containsKey(k)) errors.add(c.id + ": pin `" + k + "` does not exist (known pins: see --check help)");
                claimed.add(k);
            }
            String now = stamp(keys, pins);
            String rev = c.f.getOrDefault("reviewed", "");
            if (!now.equals(rev))
                errors.add(c.id + ": its pins changed since the record was reviewed (" + String.join(", ", keys)
                        + "). Check its license, copyright and version against the new upstream, update the"
                        + " record, then: make license-review ID=" + c.id);
            String v = c.f.get("version");
            if (v != null) {
                boolean found = false;
                for (String k : keys) if (pins.containsKey(k) && pins.get(k).text().contains(v)) found = true;
                if (!found) errors.add(c.id + ": version " + v + " is not what its pins fix (" + String.join(", ", keys) + ")");
                if (c.title.contains(v)) errors.add(c.id + ": the title repeats the version " + v + " (the `version` field holds it)");
            }
        }
        for (String k : pins.keySet())
            if (!claimed.contains(k) && !notShipped.containsKey(k))
                errors.add("pin `" + k + "` is claimed by no component: record what it brings into the wasm in"
                        + " THIRD-PARTY.md (`pins: " + k + "`), or list it under \"## Not shipped\" with the reason");
        for (String k : notShipped.keySet()) {
            if (!pins.containsKey(k)) errors.add("\"Not shipped\" lists `" + k + "`, which is no pin of the repository");
            if (claimed.contains(k)) errors.add("`" + k + "` is both claimed by a component and listed as not shipped");
        }

        // License texts: every file of licenses/ is cited, every citation exists.
        Set<String> cited = new TreeSet<>();
        for (LicenseReport.Component c : comps) cited.addAll(c.texts());
        try (var s = Files.list(ROOT.resolve("licenses"))) {
            for (Path f : s.sorted().toList()) {
                String n = f.getFileName().toString();
                if (!cited.contains(n)) errors.add("licenses/" + n + " is cited by no component (remove it, or add it to a record's `texts`)");
            }
        }
        for (String t : cited)
            if (!Files.exists(ROOT.resolve("licenses").resolve(t))) errors.add("licenses/" + t + " is cited but missing");

        // Ported files: their UPSTREAM header must name a pinned origin.
        Set<String> origins = new TreeSet<>();
        try (var s = Files.list(ROOT.resolve("patches/upstream"))) {
            for (Path d : s.filter(Files::isDirectory).toList()) {
                Map<String, String> o = properties(d.resolve("origin.properties"));
                origins.add(o.get("repo") + "@" + o.get("ref"));
            }
        }
        Set<String> headers = new TreeSet<>();
        try (var s = Files.walk(ROOT.resolve("src"))) {
            for (Path f : s.filter(p -> p.toString().endsWith(".java")).toList()) {
                Matcher m = Pattern.compile("UPSTREAM: (\\S+@\\S+)").matcher(Files.readString(f));
                while (m.find()) headers.add(m.group(1));
            }
        }
        for (String h : headers)
            if (!origins.contains(h)) errors.add("src/ has files ported from " + h + ", which no patches/upstream origin pins");

        // The hand-written texts: no version written in them (it would go
        // stale; versions live in the records).
        Map<String, String> versions = new TreeMap<>();
        for (LicenseReport.Component c : comps) if (c.f.containsKey("version")) versions.put(c.id, c.f.get("version"));
        for (String f : HAND_WRITTEN) {
            String body = Files.readString(ROOT.resolve(f));
            for (var v : versions.entrySet())
                if (Pattern.compile("(?<![\\w.])" + Pattern.quote(v.getValue()) + "(?![\\w.])").matcher(body).find())
                    errors.add(f + " writes the version " + v.getValue() + " of " + v.getKey()
                            + ": versions belong to the records of " + REGISTRY);
        }

        for (String e : errors) System.err.println("[third-party] " + e);
        if (errors.isEmpty())
            System.out.println("[third-party] " + comps.size() + " components, " + pins.size()
                    + " pins: every pin recorded, every record reviewed");
        return errors.isEmpty();
    }

    // --- review -----------------------------------------------------------------

    static void review(String id) throws Exception {
        Map<String, LicenseReport.License> lic = new LinkedHashMap<>();
        List<LicenseReport.Component> comps = new ArrayList<>();
        Path reg = ROOT.resolve(REGISTRY);
        LicenseReport.parseRegistry(reg, lic, comps);
        Map<String, Pin> pins = discover();
        addFilePins(pins, comps);
        List<String> lines = new ArrayList<>(Files.readAllLines(reg));
        int done = 0;
        for (LicenseReport.Component c : comps) {
            if (!id.equals("all") && !c.id.equals(id)) continue;
            String st = stamp(c.pins(), pins);
            int h = lines.indexOf("### `" + c.id + "`: " + c.title);
            int insertAt = h + 1, existing = -1;
            // The record ends at its last field line or continuation line.
            for (int i = h + 1; i < lines.size() && !lines.get(i).startsWith("#"); i++) {
                String l = lines.get(i);
                if (l.startsWith("- reviewed:")) existing = i;
                if (l.startsWith("- ") || (l.startsWith("  ") && !l.isBlank())) insertAt = i + 1;
                else if (l.isBlank()) break;
            }
            if (existing >= 0) lines.set(existing, "- reviewed: " + st);
            else lines.add(insertAt, "- reviewed: " + st);
            System.out.println("[third-party] " + c.id + " reviewed against " + String.join(", ", c.pins()) + " -> " + st);
            done++;
        }
        if (done == 0) { System.err.println("[third-party] no component " + id); System.exit(1); }
        Files.write(reg, lines);
    }

    // --- helpers ----------------------------------------------------------------

    /** The "## Not shipped" section of THIRD-PARTY.md: `- \`pin\`: reason`. */
    static Map<String, String> notShipped() throws IOException {
        Map<String, String> r = new TreeMap<>();
        boolean in = false;
        for (String l : Files.readAllLines(ROOT.resolve(REGISTRY))) {
            if (l.startsWith("## ")) in = l.equals("## Not shipped");
            else if (in) {
                Matcher m = Pattern.compile("^- `([^`]+)`: (.+)$").matcher(l);
                if (m.matches()) r.put(m.group(1), m.group(2));
            }
        }
        return r;
    }

    static String indent(String s) { return s.replace("\n", "\n  "); }

    static List<String> shas(String s) {
        List<String> r = new ArrayList<>();
        Matcher m = SHA.matcher(s);
        while (m.find()) r.add(m.group());
        return r;
    }

    static String tag(String xml, String t) {
        Matcher m = Pattern.compile("<" + t + ">([^<]*)</" + t + ">").matcher(xml);
        return m.find() ? m.group(1).trim() : "";
    }

    static Map<String, String> properties(Path p) throws IOException {
        Map<String, String> r = new LinkedHashMap<>();
        for (String l : Files.readAllLines(p))
            if (!l.startsWith("#") && l.contains("=")) r.put(l.substring(0, l.indexOf('=')).trim(), l.substring(l.indexOf('=') + 1).trim());
        return r;
    }

    static String sha(String s) { return sha(s.getBytes(StandardCharsets.UTF_8)); }

    static String sha(byte[] b) {
        try {
            StringBuilder h = new StringBuilder();
            for (byte x : MessageDigest.getInstance("SHA-256").digest(b)) h.append(String.format("%02x", x));
            return h.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
