// PROVENANCE: in-house tool.
// Category: HARNESS (dev measurement, not part of the committed render).
// Source-launch: `java tests/PngPixelGap.java [type] [--one=NAME]`.
//
// Measures the PNG pixel gap between our renders (tests/ours/<type>/png) and
// the CLI refs (tests/refs/<type>/png):
//   - aggregate pixel gap = divergent pixels / total pixels (same-dim entries);
//   - alpha Δmax (must stay 0); mean RGB delta over the divergent pixels.
// Decodes PNG color type 6 (RGBA) / 2 (RGB) / 3 (palette), 8-bit, non-interlaced.

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

public final class PngPixelGap {

    static Path ours, refs;

    public static void main(String[] args) throws Exception {
        String type = "sequence-diagram", one = null;
        for (String a : args) {
            if (a.startsWith("--one=")) one = a.substring("--one=".length());
            else if (!a.startsWith("-")) type = a;
        }
        ours = Path.of("tests/ours", type, "png");
        refs = Path.of("tests/refs", type, "png");

        List<String> names = new ArrayList<>();
        if (one != null) names.add(one);
        else if (Files.isDirectory(ours)) {
            TreeSet<String> set = new TreeSet<>();
            try (var s = Files.newDirectoryStream(ours, "*.png")) {
                for (Path p : s) { String n = p.getFileName().toString(); set.add(n.substring(0, n.length() - 4)); }
            }
            names.addAll(set);
        }

        long gTot = 0, gDiff = 0; int gAmax = 0, gEntries = 0;
        List<String> dimsMismatch = new ArrayList<>();
        boolean verbose = one != null || names.size() <= 5;
        for (String nm : names) {
            Path op = ours.resolve(nm + ".png"), rp = refs.resolve(nm + ".png");
            if (!Files.exists(op) || !Files.exists(rp)) continue;
            Img o, r;
            try { o = readPngRgba(op); r = readPngRgba(rp); }
            catch (Exception e) { System.out.println("  ERR " + nm + ": " + e.getMessage()); continue; }
            if (o.w != r.w || o.h != r.h) { dimsMismatch.add(nm + "(" + o.w + "," + o.h + ")vs(" + r.w + "," + r.h + ")"); continue; }
            long total = (long) o.w * o.h, diff = 0, rgbSum = 0; int amax = 0;
            for (int i = 0; i < total; i++) {
                int p = 4 * i;
                if (o.rgba[p] != r.rgba[p] || o.rgba[p+1] != r.rgba[p+1] || o.rgba[p+2] != r.rgba[p+2] || o.rgba[p+3] != r.rgba[p+3]) {
                    diff++;
                    int da = Math.abs((o.rgba[p+3] & 0xff) - (r.rgba[p+3] & 0xff));
                    if (da > amax) amax = da;
                    rgbSum += Math.abs((o.rgba[p] & 0xff) - (r.rgba[p] & 0xff))
                            + Math.abs((o.rgba[p+1] & 0xff) - (r.rgba[p+1] & 0xff))
                            + Math.abs((o.rgba[p+2] & 0xff) - (r.rgba[p+2] & 0xff));
                }
            }
            gTot += total; gDiff += diff; gEntries++;
            if (amax > gAmax) gAmax = amax;
            if (verbose) {
                double meanRgb = diff > 0 ? rgbSum / (3.0 * diff) : 0;
                System.out.printf("  %s: %d/%d = %.2f%% divergent, alpha Δmax=%d, mean ΔRGB=%.1f%n",
                        nm, diff, total, 100.0 * diff / total, amax, meanRgb);
            }
        }
        if (gTot > 0)
            System.out.printf("%n[%s] aggregate pixel gap = %d/%d = %.2f%% over %d same-dim entries; global alpha Δmax = %d%n",
                    type, gDiff, gTot, 100.0 * gDiff / gTot, gEntries, gAmax);
        if (!dimsMismatch.isEmpty())
            System.out.println("  differing dims (" + dimsMismatch.size() + ") : "
                    + String.join(", ", dimsMismatch.subList(0, Math.min(5, dimsMismatch.size()))));
    }

    record Img(int w, int h, byte[] rgba) {}

    /** Decodes a PNG (color type 6/2/3, 8-bit, non-interlaced) -> RGBA. */
    static Img readPngRgba(Path path) throws IOException, DataFormatException {
        byte[] d = Files.readAllBytes(path);
        byte[] sig = {(byte)0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
        for (int i = 0; i < 8; i++) if (d[i] != sig[i]) throw new IOException("not a PNG: " + path);
        int w = 0, h = 0, ct = -1, pos = 8;
        var idat = new java.io.ByteArrayOutputStream();
        byte[] palette = null, trns = null;
        while (pos < d.length) {
            int ln = u32(d, pos);
            String typ = new String(d, pos + 4, 4, java.nio.charset.StandardCharsets.US_ASCII);
            int c = pos + 8;
            switch (typ) {
                case "IHDR" -> { w = u32(d, c); h = u32(d, c + 4); ct = d[c + 9] & 0xff; }
                case "PLTE" -> { palette = new byte[ln]; System.arraycopy(d, c, palette, 0, ln); }
                case "tRNS" -> { trns = new byte[ln]; System.arraycopy(d, c, trns, 0, ln); }
                case "IDAT" -> idat.write(d, c, ln);
                case "IEND" -> pos = d.length;
            }
            pos += 12 + ln;
        }
        byte[] raw = inflate(idat.toByteArray());
        int bpp = switch (ct) { case 6 -> 4; case 2 -> 3; case 3 -> 1; default -> throw new IOException("color type " + ct + " unsupported (" + path + ")"); };
        int stride = w * bpp;
        byte[] out = new byte[stride * h];
        byte[] prev = new byte[stride];
        int p = 0;
        for (int y = 0; y < h; y++) {
            int ft = raw[p++] & 0xff;
            byte[] line = new byte[stride];
            System.arraycopy(raw, p, line, 0, stride); p += stride;
            for (int i = 0; i < stride; i++) {
                int a = i >= bpp ? (line[i - bpp] & 0xff) : 0;
                int b = prev[i] & 0xff;
                int cc = i >= bpp ? (prev[i - bpp] & 0xff) : 0;
                int add = switch (ft) {
                    case 1 -> a;
                    case 2 -> b;
                    case 3 -> (a + b) >> 1;
                    case 4 -> paeth(a, b, cc);
                    default -> 0;
                };
                line[i] = (byte) ((line[i] + add) & 0xff);
            }
            prev = line;
            System.arraycopy(line, 0, out, y * stride, stride);
        }
        byte[] rgba = new byte[w * h * 4];
        switch (ct) {
            case 6 -> System.arraycopy(out, 0, rgba, 0, rgba.length);
            case 2 -> { for (int i = 0; i < w * h; i++) { rgba[4*i] = out[3*i]; rgba[4*i+1] = out[3*i+1]; rgba[4*i+2] = out[3*i+2]; rgba[4*i+3] = (byte) 255; } }
            case 3 -> { for (int i = 0; i < w * h; i++) {
                int idx = out[i] & 0xff;
                rgba[4*i] = palette[3*idx]; rgba[4*i+1] = palette[3*idx+1]; rgba[4*i+2] = palette[3*idx+2];
                rgba[4*i+3] = (trns != null && idx < trns.length) ? trns[idx] : (byte) 255;
            } }
        }
        return new Img(w, h, rgba);
    }

    static int paeth(int a, int b, int c) {
        int pp = a + b - c, pa = Math.abs(pp - a), pb = Math.abs(pp - b), pc = Math.abs(pp - c);
        return (pa <= pb && pa <= pc) ? a : (pb <= pc ? b : c);
    }

    static byte[] inflate(byte[] in) throws DataFormatException {
        Inflater inf = new Inflater();
        inf.setInput(in);
        var out = new java.io.ByteArrayOutputStream(in.length * 4);
        byte[] buf = new byte[65536];
        while (!inf.finished()) {
            int n = inf.inflate(buf);
            if (n == 0 && inf.needsInput()) break;
            out.write(buf, 0, n);
        }
        inf.end();
        return out.toByteArray();
    }

    static int u32(byte[] d, int o) {
        return ((d[o] & 0xff) << 24) | ((d[o+1] & 0xff) << 16) | ((d[o+2] & 0xff) << 8) | (d[o+3] & 0xff);
    }
}
