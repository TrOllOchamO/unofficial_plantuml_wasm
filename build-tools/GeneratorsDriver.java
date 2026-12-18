// PROVENANCE: home-grown glue. Category: GLUE (build).
//
// Runs ALL the resource generators in ONE JVM, with one stamp per
// generator. The pom's 8 exec blocks each cost ~0.7-1 s of JVM startup +
// source-launch javac, for outputs that were most often unchanged
// (the real work, brotli batch or jar extraction, is short).
//
// Usage: java GeneratorsDriver.java (--gen <Main> <args…>)+
// Stamp = sha256(name + args + (size,mtime) signature of each existing
// file arg + generator source) → target/gen-stamps/<Main>-<i>.stamp.
// Identical stamp ⇒ call skipped. Staleness of an OUTPUT deleted by hand
// stays loud downstream (mvn compile fails on the missing class).
//
// STATIC references to the generators: the JDK's multi-file source-launch
// only compiles classes referenced at compile time (Class.forName would
// trigger nothing).

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class GeneratorsDriver {

    public static void main(String[] args) throws Exception {
        List<List<String>> sections = new ArrayList<>();
        List<String> cur = null;
        for (String a : args) {
            if ("--gen".equals(a)) { cur = new ArrayList<>(); sections.add(cur); continue; }
            if (cur == null) throw new IllegalArgumentException("--gen expected before " + a);
            cur.add(a);
        }
        Files.createDirectories(Path.of("target/gen-stamps"));
        int i = 0;
        for (List<String> sec : sections) {
            String name = sec.get(0);
            String[] rest = sec.subList(1, sec.size()).toArray(new String[0]);
            Path stampFile = Path.of("target/gen-stamps", name + "-" + i + ".stamp");
            String stamp = stamp(name, rest);
            if (Files.exists(stampFile) && stamp.equals(Files.readString(stampFile).trim())) {
                System.out.println("[generators] " + name + " up to date (stamp), skipped");
                i++; continue;
            }
            switch (name) {
                case "BuildConfigGenerator"        -> BuildConfigGenerator.main(rest);
                case "UBidiDataGenerator"          -> UBidiDataGenerator.main(rest);
                case "OpenIconicDataGenerator"     -> OpenIconicDataGenerator.main(rest);
                case "ThemeDataGenerator"          -> ThemeDataGenerator.main(rest);
                case "AfmDataGenerator"            -> AfmDataGenerator.main(rest);
                case "VersionImagesGenerator"      -> VersionImagesGenerator.main(rest);
                case "DedicationDataGenerator"     -> DedicationDataGenerator.main(rest);
                case "JlmDataGenerator"            -> JlmDataGenerator.main(rest);
                case "XetexPackDataGenerator"      -> XetexPackDataGenerator.main(rest);
                case "CharsetTablesGenerator"      -> CharsetTablesGenerator.main(rest);
                case "CharsetPortGenerator"        -> CharsetPortGenerator.main(rest);
                case "ArchimateSpriteDataGenerator"-> ArchimateSpriteDataGenerator.main(rest);
                case "StdlibDataGenerator"         -> StdlibDataGenerator.main(rest);
                case "I18nDataGenerator"           -> I18nDataGenerator.main(rest);
                case "EmojiDataGenerator"          -> EmojiDataGenerator.main(rest);
                case "FontDataGenerator"           -> FontDataGenerator.main(rest);
                case "UserFontDataGenerator"       -> UserFontDataGenerator.main(rest);
                case "JdkLocaleDataGenerator"      -> JdkLocaleDataGenerator.main(rest);
                default -> throw new IllegalArgumentException("unknown generator: " + name);
            }
            Files.writeString(stampFile, stamp);
            i++;
        }
    }

    static String stamp(String name, String[] rest) throws IOException {
        try {
            var md = java.security.MessageDigest.getInstance("SHA-256");
            md.update(name.getBytes());
            // The per-generator env vars are part of the INPUTS (lesson: losing
            // them during the pom consolidation produced a StdlibData at the
            // wrong scope without invalidating any stamp).
            for (String env : new String[]{"EMOJI_SET", "EMOJI_SOURCE"})
                md.update((env + "=" + System.getenv().getOrDefault(env, "")).getBytes());
            for (String a : rest) {
                md.update(a.getBytes());
                // Paths under target/generated-sources are the regenerated
                // OUTPUTS: signing their mtime would invalidate the stamp on
                // every run (seen on BuildConfig.java). Only the INPUTS (jar,
                // ttf, fonts/emoji folders) are signed.
                if (a.contains("generated-sources")) continue;
                // A list value may name files of the project (font and
                // theme files): their content is an input too.
                if (a.contains(","))
                    for (String part : a.split(","))
                        if (UserFontDataGenerator.isPath(part) && Files.isRegularFile(Path.of(part.strip())))
                            md.update(Files.readAllBytes(Path.of(part.strip())));
                Path p = Path.of(a);
                if (Files.isRegularFile(p))
                    md.update((Files.size(p) + ":" + Files.getLastModifiedTime(p).toMillis()).getBytes());
                else if (Files.isDirectory(p))
                    try (var s = Files.newDirectoryStream(p)) {
                        for (Path f : s)
                            if (Files.isRegularFile(f))
                                md.update((f.getFileName() + ":" + Files.size(f) + ":"
                                        + Files.getLastModifiedTime(f).toMillis()).getBytes());
                    }
            }
            md.update(Files.readAllBytes(Path.of("build-tools", name + ".java")));
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest()) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
