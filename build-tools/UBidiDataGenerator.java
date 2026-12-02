// PROVENANCE: in-house build tool. Category: GLUE (build).
// Embeds the pinned ICU bidi property data (ubidi.icu, materialized by
// ProvenanceGate from openjdk/jdk25u@jdk-25.0.2-ga
// jdk/internal/icu/impl/data/icudt76b/ubidi.icu) as RAW bytes:
// UBidiData.res.bin + the UBidiData bridge class (module res_UBidiData at
// postprocess, LogoData pattern). Consumed by the ICUBinary port
// (getRequiredData) for the BidiBase paragraph algorithm of the
// complex-text raster path. Gate: feature.format.png (the only consumer);
// OFF => empty stub, no data byte in the wasm.
//
// Usage: java UBidiDataGenerator <out.java> <gate true|false> <ubidi.icu path>
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class UBidiDataGenerator {
    public static void main(String[] args) throws IOException {
        if (args.length != 3) {
            System.err.println("usage: UBidiDataGenerator <out.java> <gate> <ubidi.icu>");
            System.exit(2);
        }
        Path out = Path.of(args[0]);
        boolean on = Boolean.parseBoolean(args[1]);
        Path data = Path.of(args[2]);
        Files.createDirectories(out.getParent());
        Path bin = out.resolveSibling("UBidiData.res.bin");

        if (!on) {
            Files.deleteIfExists(bin);
            Files.writeString(out, "// GENERATED (UBidiDataGenerator) - gate OFF: empty stub, tree-shaken.\n"
                    + "package org.plantumlwasm.embed;\n"
                    + "public final class UBidiData {\n"
                    + "    private UBidiData() {}\n"
                    + "    public static byte[] bytes() { throw new IllegalStateException(\"ubidi.icu not embedded (feature.format.png off)\"); }\n"
                    + "}\n");
            System.out.println("[gen] UBidiData: stub (gate off)");
            return;
        }
        byte[] bytes = Files.readAllBytes(data);
        Files.write(bin, bytes);
        Files.writeString(out, "// GENERATED (UBidiDataGenerator) - do not edit. Raw pinned ubidi.icu\n"
                + "// (openjdk/jdk25u@jdk-25.0.2-ga icudt76b), module res_UBidiData.\n"
                + "package org.plantumlwasm.embed;\n\n"
                + "import org.teavm.interop.Address;\n"
                + "import org.teavm.interop.Import;\n\n"
                + "public final class UBidiData {\n"
                + "    private UBidiData() {}\n\n"
                + "    private static final int LEN = " + bytes.length + ";\n"
                + "    private static byte[] CACHE;\n\n"
                + "    @Import(name = \"res_UBidiData\", module = \"bridge\")\n"
                + "    private static native void resOut(int dst, int srcOffset, int len);\n\n"
                + "    public static byte[] bytes() {\n"
                + "        if (CACHE == null) {\n"
                + "            byte[] b = new byte[LEN];\n"
                + "            resOut(Address.ofData(b).toInt(), 0, LEN);\n"
                + "            CACHE = b;\n"
                + "        }\n"
                + "        return CACHE;\n"
                + "    }\n"
                + "}\n");
        System.out.println("[gen] UBidiData: " + bytes.length + " B raw (res_UBidiData)");
    }
}
