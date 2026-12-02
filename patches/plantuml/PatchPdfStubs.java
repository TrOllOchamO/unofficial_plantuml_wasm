// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
// Traced in patches/MANIFEST.md (pdf-deadpath-stubs).
//
// feature.format.pdf gate: neutralizes the OpenPDF methods (bundled in the
// 1.2026.6 jar, org.openpdf.*) that prevent the TeaVM-WASI LINK by
// referencing unsupported JDK APIs, while being DEAD for our path (Latin
// text + standard-14 AFM fonts, no memory-mapped font reading, no
// batch/signature, no complex-script shaping):
//
//   - font-file mmap: java.nio.channels.FileChannel / File.toPath /
//     FileInputStream.getChannel (RandomAccessFileOrArray,
//     MappedRandomAccessFile, LongMappedByteBuffer);
//   - batch/signature: PdfBatchUtils, PdfStamper.createSignature (java.nio.file);
//   - complex scripts: GlyphVector / Font.layoutGlyphVector / Bidi /
//     Character.getDirectionality / java.awt.font.TextAttribute
//     (LayoutProcessor, GlyphLayoutManager, GlyphLayoutFontManager,
//     BidiLine, ArabicLigaturizer, PdfGraphics2D) and FOP (org.apache.fop.*,
//     not even bundled) via FopGlyphProcessor / TTFCache;
//   - native loading: System.loadLibrary / load / mapLibraryName.
//
// Each targeted method has its body replaced by
// `throw new UnsupportedOperationException(...)`: this removes the CALLS to
// the unsupported JDK methods, and FAILS LOUDLY at runtime if a happy path
// ever reached one of them by mistake (never silent). Constructors are NOT
// touched (the verifier requires super() first). TYPE references in
// signatures (FileChannel as return, etc.) are handled separately by making
// the class unreachable or via a type stub.
//
// Targets by internal qualified name + method name (all overloads). Loud
// failure if a targeted class is absent (upstream changed).
//
// Usage: java PatchPdfStubs <in.jar> <out.jar>

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;

public final class PatchPdfStubs {

    /** internal class name -> set of method names to neutralise (all
     *  descriptors; constructors excluded unless listed in CTOR_STUB). */
    private static final Map<String, Set<String>> TARGETS = new LinkedHashMap<>();

    /** classes whose constructors must also be neutralised (super() call kept,
     *  then throw): used when a dead class's constructor itself calls an
     *  unsupported JDK method (e.g. MappedRandomAccessFile opens a FileChannel).
     *  Requires the superclass to have a no-arg constructor. */
    private static final Set<String> CTOR_STUB = new LinkedHashSet<>();

    /** classes whose <clinit> must have a Class.getDeclaredFields() reflection
     *  loop excised (TeaVM-WASI has no reflection metadata). */
    private static final Set<String> REFLECT_STRIP = new LinkedHashSet<>();

    private static void stub(String internalClass, String... methods) {
        Set<String> s = TARGETS.computeIfAbsent(internalClass, k -> new LinkedHashSet<>());
        for (String m : methods) s.add(m);
    }

    /** internal class name -> set of "name desc" for descriptor-precise
     *  targeting (when other overloads of the same name must be left alone). */
    private static final Map<String, Set<String>> DESC_TARGETS = new LinkedHashMap<>();

    private static void stubDesc(String internalClass, String nameAndDesc) {
        DESC_TARGETS.computeIfAbsent(internalClass, k -> new LinkedHashSet<>()).add(nameAndDesc);
    }

    /** internal class name -> set of method names whose body becomes a plain
     *  no-op return (NOT a throw): used for a REACHABLE method whose upstream
     *  behaviour is already a no-op in our runtime, but which still references
     *  unsupported JDK API on an un-taken branch (so it must be excised to LINK).
     *  e.g. LayoutProcessor.loadFont: enabled==false (PlantUML never calls
     *  enable()) so upstream returns immediately, but the un-taken branch
     *  touches java.awt.Font. Called on every BaseFont fontCache hit -> must not
     *  throw. */
    private static final Map<String, Set<String>> NOOP_TARGETS = new LinkedHashMap<>();

    private static void stubNoop(String internalClass, String... methods) {
        Set<String> s = NOOP_TARGETS.computeIfAbsent(internalClass, k -> new LinkedHashSet<>());
        for (String m : methods) s.add(m);
    }

    static {
        // --- mmap fontes-fichier (java.nio.channels / File.toPath) ---
        stub("org/openpdf/text/pdf/RandomAccessFileOrArray", "getNioByteBuffer", "reOpen");
        stub("org/openpdf/text/pdf/MappedRandomAccessFile", "init", "getChannel", "clean", "close");
        // MappedRandomAccessFile's constructor opens a FileChannel (getChannel);
        // neutralise it too so java.io.{FileInputStream,RandomAccessFile}.getChannel
        // (absent from TeaVM-WASI) leave the reachable graph.
        CTOR_STUB.add("org/openpdf/text/pdf/MappedRandomAccessFile");
        stub("org/openpdf/text/utils/LongMappedByteBuffer",
                "get", "put", "position", "force", "clean", "capacity", "hasRemaining");

        // --- complex scripts (GlyphVector / Bidi / getDirectionality / TextAttribute) ---
        // loadFont IS REACHABLE (BaseFont.createFont calls it on every
        // fontCache hit and after TTF construction): two DISTINCT custom
        // fonts resolved to the SAME standard-14 (e.g. Helvetica) trigger a
        // hit on the 2nd createFont -> loadFont. Upstream returns
        // immediately there (enabled==false, PlantUML never calls
        // enable()) -> no-op, not throw.
        stubNoop("org/openpdf/text/pdf/LayoutProcessor", "loadFont");
        stub("org/openpdf/text/pdf/LayoutProcessor", "computeGlyphVector", "showText");
        stub("org/openpdf/text/pdf/GlyphLayoutManager",
                "ifMixedThenDivideTextAndShow", "computeBidiFlags", "layout");
        stub("org/openpdf/text/pdf/GlyphLayoutFontManager", "getInputStream", "getTextAttributes");
        stub("org/openpdf/text/pdf/BidiLine", "getParagraph");
        stub("org/openpdf/text/pdf/ArabicLigaturizer", "shapeToArabicDigitsWithContext");
        stub("org/openpdf/text/pdf/PdfGraphics2D", "drawString", "drawGlyphVector", "doAttributes");
        // CompositeFontDrawer (inner) reflectively resolves optional composite-
        // font methods via Class.getDeclaredMethod -> triggers TeaVM reflection
        // metadata (unsupported WASI). Dead with PdfGraphics2D; stub the reflective
        // helper so the getDeclaredMethod call leaves the reachable graph.
        stub("org/openpdf/text/pdf/PdfGraphics2D$CompositeFontDrawer",
                "getMethod", "getClassForName", "updateModuleToOpenPackage",
                "isCompositeFont", "splitStringIntoDisplayableParts");

        // --- FOP (org.apache.fop.*, not bundled) ---
        stub("org/openpdf/text/pdf/FopGlyphProcessor", "convertToBytesWithGlyphs", "isFopSupported");
        stub("org/openpdf/text/pdf/TTFCache", "getTTFFile", "loadTTF", "getStreamFromFont");

        // --- Brotli PDF stream filter (brotli4j native lib): default output =
        //     Flate (zlib), hence dead ---
        stub("org/openpdf/text/pdf/codec/BrotliFilter", "ensureAvailable", "encode", "encoder", "decode");

        // --- batch/signature (java.nio.file + Guava MoreFiles): dead ---
        stub("org/openpdf/text/pdf/PdfBatchUtils", "merge", "watermark", "encrypt", "split",
                "batchMerge", "batchWatermark", "batchEncrypt", "batchSplit");
        stub("org/openpdf/text/pdf/PdfStamper", "createSignature");

        // --- reflection in <clinit> (getDeclaredFields): PdfName builds an
        //     interning map `staticNames` by reflection over its own
        //     constants; read only by PdfReader (PDF reading, dead for
        //     writing). TeaVM-WASI has no reflection metadata. ---
        REFLECT_STRIP.add("org/openpdf/text/pdf/PdfName");

        // Image.getInstance(Image) COPIES an image by reflectively invoking the
        // subclass constructor (getDeclaredConstructor) -> reflection metadata.
        // Dead for us (reached only via PdfCell/PdfTable image cells); the LIVE
        // overloads getInstance([B) / getInstance(java.awt.Image,...) are left
        // untouched, hence descriptor-precise targeting.
        stubDesc("org/openpdf/text/Image", "getInstance (Lorg/openpdf/text/Image;)Lorg/openpdf/text/Image;");
    }

    private static final String PDFNAME = "org/openpdf/text/pdf/PdfName";

    /** Excise the `staticNames = ...getDeclaredFields()...` loop from a
     *  <clinit>, replacing it with an empty HashMap so the field stays non-null.
     *  The loop uses no ArrayList, so the first NEW java/util/ArrayList after
     *  getDeclaredFields (the widgetNames init) is a robust end anchor. */
    private static boolean stripStaticReflection(ClassNode cn, int[] stubbed) {
        for (MethodNode mn : cn.methods) {
            if (!mn.name.equals("<clinit>")) continue;
            AbstractInsnNode start = null, end = null;
            for (AbstractInsnNode n = mn.instructions.getFirst(); n != null; n = n.getNext()) {
                if (start == null && n instanceof MethodInsnNode mi
                        && mi.getOpcode() == Opcodes.INVOKEVIRTUAL
                        && mi.owner.equals("java/lang/Class") && mi.name.equals("getDeclaredFields")) {
                    start = n;
                } else if (start != null && n instanceof TypeInsnNode ti
                        && ti.getOpcode() == Opcodes.NEW && ti.desc.equals("java/util/ArrayList")) {
                    end = n;
                    break;
                }
            }
            if (start == null || end == null)
                throw new RuntimeException("PatchPdfStubs: PdfName <clinit> reflection loop not found");
            InsnList repl = new InsnList();
            repl.add(new TypeInsnNode(Opcodes.NEW, "java/util/HashMap"));
            repl.add(new InsnNode(Opcodes.DUP));
            repl.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/util/HashMap", "<init>", "()V", false));
            repl.add(new FieldInsnNode(Opcodes.PUTSTATIC, cn.name, "staticNames", "Ljava/util/Map;"));
            mn.instructions.insertBefore(start, repl);
            for (AbstractInsnNode n = start; n != end; ) {
                AbstractInsnNode next = n.getNext();
                mn.instructions.remove(n);
                n = next;
            }
            if (mn.tryCatchBlocks != null) mn.tryCatchBlocks.clear();
            if (mn.localVariables != null) mn.localVariables.clear();
            stubbed[0]++;
            return true;
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchPdfStubs <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        Set<String> classesSeen = new LinkedHashSet<>();
        int[] stubbed = {0};
        ByteArrayOutputStream out = new ByteArrayOutputStream(jar.length);
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(out)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                String cls = e.getName().endsWith(".class")
                        ? e.getName().substring(0, e.getName().length() - ".class".length()) : null;
                if (cls != null && (TARGETS.containsKey(cls) || CTOR_STUB.contains(cls)
                        || REFLECT_STRIP.contains(cls) || DESC_TARGETS.containsKey(cls)
                        || NOOP_TARGETS.containsKey(cls))) {
                    data = patch(cls, data, stubbed);
                    classesSeen.add(cls);
                }
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), out.toByteArray());
        Set<String> missing = new LinkedHashSet<>(TARGETS.keySet());
        missing.addAll(CTOR_STUB);
        missing.addAll(REFLECT_STRIP);
        missing.addAll(DESC_TARGETS.keySet());
        missing.addAll(NOOP_TARGETS.keySet());
        missing.removeAll(classesSeen);
        if (!missing.isEmpty())
            throw new IOException("PatchPdfStubs: target classes absent (upstream changed?): " + missing);
        System.out.println("PatchPdfStubs: neutralised " + stubbed[0]
                + " dead OpenPDF method(s) across " + classesSeen.size() + " class(es)");
    }

    private static byte[] patch(String cls, byte[] classBytes, int[] stubbed) {
        Set<String> methods = TARGETS.getOrDefault(cls, java.util.Collections.emptySet());
        Set<String> descMethods = DESC_TARGETS.getOrDefault(cls, java.util.Collections.emptySet());
        Set<String> noopMethods = NOOP_TARGETS.getOrDefault(cls, java.util.Collections.emptySet());
        boolean ctorStub = CTOR_STUB.contains(cls);
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        for (MethodNode mn : cn.methods) {
            boolean isCtor = mn.name.equals("<init>");
            if (mn.name.equals("<clinit>")) continue;
            if (!isCtor && noopMethods.contains(mn.name)) {
                InsnList nb = new InsnList();
                int ret = returnOpcode(mn.desc);
                switch (ret) {
                    case Opcodes.RETURN: break;
                    case Opcodes.LRETURN: nb.add(new InsnNode(Opcodes.LCONST_0)); break;
                    case Opcodes.FRETURN: nb.add(new InsnNode(Opcodes.FCONST_0)); break;
                    case Opcodes.DRETURN: nb.add(new InsnNode(Opcodes.DCONST_0)); break;
                    case Opcodes.ARETURN: nb.add(new InsnNode(Opcodes.ACONST_NULL)); break;
                    default: nb.add(new InsnNode(Opcodes.ICONST_0)); break;
                }
                nb.add(new InsnNode(ret));
                mn.instructions.clear();
                if (mn.tryCatchBlocks != null) mn.tryCatchBlocks.clear();
                if (mn.localVariables != null) mn.localVariables.clear();
                mn.instructions.add(nb);
                mn.maxStack = 2;
                stubbed[0]++;
                continue;
            }
            if (isCtor && !ctorStub) continue;
            if (!isCtor && !methods.contains(mn.name)
                    && !descMethods.contains(mn.name + " " + mn.desc)) continue;
            InsnList body = new InsnList();
            if (isCtor) {
                // keep a valid super() so the verifier accepts an object under
                // construction, then throw (superclass has a no-arg ctor).
                body.add(new org.objectweb.asm.tree.VarInsnNode(Opcodes.ALOAD, 0));
                body.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, cn.superName, "<init>", "()V", false));
            }
            body.add(new TypeInsnNode(Opcodes.NEW, "java/lang/UnsupportedOperationException"));
            body.add(new InsnNode(Opcodes.DUP));
            body.add(new MethodInsnNode(Opcodes.INVOKESPECIAL,
                    "java/lang/UnsupportedOperationException", "<init>", "()V", false));
            body.add(new InsnNode(Opcodes.ATHROW));
            mn.instructions.clear();
            if (mn.tryCatchBlocks != null) mn.tryCatchBlocks.clear();
            if (mn.localVariables != null) mn.localVariables.clear();
            mn.instructions.add(body);
            mn.maxStack = 2;
            stubbed[0]++;
        }
        if (REFLECT_STRIP.contains(cls)) stripStaticReflection(cn, stubbed);
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES) {
            @Override protected String getCommonSuperClass(String a, String b) {
                try { return super.getCommonSuperClass(a, b); }
                catch (Throwable t) { return "java/lang/Object"; }
            }
        };
        cn.accept(cw);
        return cw.toByteArray();
    }

    /** return opcode matching a method descriptor's return type (no-op stub). */
    private static int returnOpcode(String desc) {
        char r = desc.charAt(desc.indexOf(')') + 1);
        switch (r) {
            case 'V': return Opcodes.RETURN;
            case 'J': return Opcodes.LRETURN;
            case 'F': return Opcodes.FRETURN;
            case 'D': return Opcodes.DRETURN;
            case 'L': case '[': return Opcodes.ARETURN;
            default: return Opcodes.IRETURN;
        }
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toByteArray();
    }
}
