// PROVENANCE: in-house harness (verification vs the host JDK). Category: GLUE (test).
// HARNESS: pins Font.getMaxCharBounds and the LineMetrics style metrics
// (strikethrough/underline) against the real JDK on the vendored DejaVu
// faces. Our shim used to answer getMaxCharBounds with a 0.8/1.2 x pointSize
// heuristic and invented style-metric defaults; both are now the verbatim
// upstream chains:
//   - maxAdvance = FT26Dot6ToFloat(FT_PIX_ROUND(FT_MulFix(hhea
//     .advanceWidthMax, x_scale))) (freetypeScaler getFontMetricsNative +
//     FreeType ft_recompute_scaled_metrics under GRID_FIT_METRICS);
//   - strikethrough/underline = TrueTypeFont.getStyleMetrics (OS/2 + post
//     table values / upem, with upstream's fallbacks and clamps).
// This harness re-derives both formulas from the raw TTF bytes (same reads
// as FontMetricsEmbed.maxAdvance / styleMetrics) and compares them with what
// the real JDK reports for Font.createFont on the same files.
//
// Run (host JDK): java tests/verify_max_char_bounds.java
import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.nio.file.*;

public class verify_max_char_bounds {

    static int u16(byte[] d, int off) { return ((d[off] & 0xff) << 8) | (d[off + 1] & 0xff); }
    static short i16(byte[] d, int off) { return (short) u16(d, off); }

    static int[] tableSpan(byte[] ttf, int tag) {
        int numTables = u16(ttf, 4);
        for (int i = 0; i < numTables; i++) {
            int rec = 12 + i * 16;
            int t = ((ttf[rec] & 0xff) << 24) | ((ttf[rec + 1] & 0xff) << 16)
                    | ((ttf[rec + 2] & 0xff) << 8) | (ttf[rec + 3] & 0xff);
            if (t == tag) {
                int off = ((ttf[rec + 8] & 0xff) << 24) | ((ttf[rec + 9] & 0xff) << 16)
                        | ((ttf[rec + 10] & 0xff) << 8) | (ttf[rec + 11] & 0xff);
                int len = ((ttf[rec + 12] & 0xff) << 24) | ((ttf[rec + 13] & 0xff) << 16)
                        | ((ttf[rec + 14] & 0xff) << 8) | (ttf[rec + 15] & 0xff);
                return new int[]{off, len};
            }
        }
        return null;
    }

    /** FontMetricsEmbed.maxAdvance formula, re-derived from the raw bytes. */
    static float ourMaxAdvance(byte[] ttf, float size) {
        int[] hhea = tableSpan(ttf, 0x68686561);
        int[] head = tableSpan(ttf, 0x68656164);
        int upem = u16(ttf, head[0] + 18);
        int advanceWidthMax = u16(ttf, hhea[0] + 10);
        long xScale = (Math.round((double) size * 64) * 65536L + upem / 2) / upem; // FT_DivFix
        long mulFix = (advanceWidthMax * xScale + 0x8000L) >> 16;                   // FT_MulFix
        long pixRound = (mulFix + 32) & ~63L;                                       // FT_PIX_ROUND
        return pixRound / 64f;
    }

    /** TrueTypeFont.getStyleMetrics formula: {stPos, stSize, ulPos, ulSize} * ptSize. */
    static float[] ourStyleMetrics(byte[] ttf, float size) {
        int[] head = tableSpan(ttf, 0x68656164);
        int upem = u16(ttf, head[0] + 18);
        if (upem < 16 || upem > 16384) upem = 2048;
        float stSize, stPos, ulSize, ulPos;
        int[] os2 = tableSpan(ttf, 0x4F532F32);
        if (os2 == null || os2[1] < 30) { stSize = 0.05f; stPos = -0.4f; }
        else {
            stSize = i16(ttf, os2[0] + 26) / (float) upem;
            stPos = -i16(ttf, os2[0] + 28) / (float) upem;
            if (stSize < 0f) stSize = 0.05f;
            if (Math.abs(stPos) > 2.0f) stPos = -0.4f;
        }
        int[] post = tableSpan(ttf, 0x706F7374);
        if (post == null || post[1] < 12) { ulSize = 0.05f; ulPos = 0.1f; }
        else {
            ulSize = i16(ttf, post[0] + 10) / (float) upem;
            ulPos = -i16(ttf, post[0] + 8) / (float) upem;
            if (ulSize < 0f) ulSize = 0.05f;
            if (Math.abs(ulPos) > 2.0f) ulPos = 0.1f;
        }
        return new float[]{stPos * size, stSize * size, ulPos * size, ulSize * size};
    }

    public static void main(String[] args) throws Exception {
        FontRenderContext frc = new FontRenderContext(new AffineTransform(), true, true);
        String[] faces = {"DejaVuSans.ttf", "DejaVuSans-Bold.ttf", "DejaVuSansMono.ttf", "DejaVuSerif.ttf"};
        float[] sizes = {9f, 11f, 12f, 13f, 14f, 18f, 27.3f};
        int fail = 0, n = 0;
        for (String face : faces) {
            byte[] ttf = Files.readAllBytes(Path.of("tests/fonts", face));
            Font base = Font.createFont(Font.TRUETYPE_FONT, new java.io.ByteArrayInputStream(ttf));
            for (float size : sizes) {
                Font f = base.deriveFont(size);
                // --- maxAdvance (via getMaxCharBounds width) ---
                Rectangle2D real = f.getMaxCharBounds(frc);
                float ourW = ourMaxAdvance(ttf, size);
                n++;
                if ((float) real.getWidth() != ourW) {
                    fail++;
                    System.out.println("DIFF maxAdvance " + face + "@" + size
                            + " real=" + (float) real.getWidth() + " ours=" + ourW);
                }
                // --- style metrics (strikethrough/underline) ---
                LineMetrics lm = f.getLineMetrics("Hg", frc);
                float[] ours = ourStyleMetrics(ttf, size);
                float[] reals = {lm.getStrikethroughOffset(), lm.getStrikethroughThickness(),
                                 lm.getUnderlineOffset(), lm.getUnderlineThickness()};
                n++;
                if (!java.util.Arrays.equals(reals, ours)) {
                    fail++;
                    System.out.println("DIFF style " + face + "@" + size
                            + " real=" + java.util.Arrays.toString(reals)
                            + " ours=" + java.util.Arrays.toString(ours));
                }
            }
        }
        System.out.println("[verify_max_char_bounds] " + (n - fail) + "/" + n
                + " checks identical to the real JDK" + (fail > 0 ? " - " + fail + " DIFF(S)" : ""));
        if (fail > 0) System.exit(1);
    }
}
