// PROVENANCE: in-house tool. Category: GLUE (build). Source-launch: `java
// build-tools/GenResourcesModule.java <out.wat> <bin.res.bin>`. NO dependency.
//
// Wraps ONE .res.bin file (already brotli-compressed bytes of an embedded
// resource) into a data-only wasm module: (memory (export
// "resmem_<stem>")) + one (data) segment. wasm-merge assigns it a distinct
// memory (mRES), read by the res_<stem> bridge (memory.copy). One module per
// file => correct base-0 offsets + per-file tree-shaking preserved.

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class GenResourcesModule {

    public static void main(String[] args) throws IOException {
        if (args.length != 2) { System.err.println("usage: GenResourcesModule <out.wat> <bin.res.bin>"); System.exit(2); }
        Path outWat = Path.of(args[0]);
        Path binPath = Path.of(args[1]);
        byte[] blob = Files.readAllBytes(binPath);

        int total = blob.length;
        int page = 65536;
        int pages = (total + page - 1) / page;

        // escapes ALL bytes as \XX (safe, accepted by wasm-as; binary)
        StringBuilder data = new StringBuilder(total * 3);
        for (byte b : blob) data.append('\\').append(String.format("%02x", b & 0xff));

        // UNIQUE export name per resource (otherwise wasm-merge merges the memories)
        String fn = binPath.getFileName().toString();
        String stem = fn.endsWith(".res.bin") ? fn.substring(0, fn.length() - ".res.bin".length())
            : (fn.contains(".") ? fn.substring(0, fn.lastIndexOf('.')) : fn);
        String exportName = "resmem_" + stem;

        String wat = "(module\n"
            + "  (memory (export \"" + exportName + "\") " + pages + " " + pages + ")\n"
            + "  (data (i32.const 0) \"" + data + "\")\n"
            + ")\n";
        Files.writeString(outWat, wat);
        System.err.printf("gen_resources_module: %s -> %d B, %d pages%n", fn, total, pages);
    }
}
