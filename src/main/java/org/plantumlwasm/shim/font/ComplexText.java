// PROVENANCE: home-grown glue over VERBATIM upstream engines. Category: GLUE.
/*
 * Complex-text RASTER drawing: the CLI draws complex text
 * (FontUtilities.isComplexText) through GlyphListPipe's fallback:
 * new TextLayout(s, font, frc).draw(x, y). This class mirrors that chain
 * for the plain single-font case, calling the PORTED upstream engines:
 *
 *   - paragraph bidi: java.text.Bidi -> jdk.internal.icu BidiBase (ported
 *     verbatim to shim.java_text / shim.icu.*, ubidi.icu data embedded),
 *     exactly TextLine.fastCreateTextLine: requiresBidi gate,
 *     DIRECTION_DEFAULT_LEFT_TO_RIGHT, levels + visual maps via BidiUtils;
 *   - components = maximal same-level chunks (TextLine.firstVisualChunk,
 *     "new version": split at level boundaries);
 *   - per component, GlyphLayout.layout mirrored: sun.font.ScriptRun
 *     itemization (ported verbatim), engine records iterated in REVERSE
 *     when the component level is RTL, each record shaped by the hb module
 *     (jdk_shape = HBShaper_Panama.c replica) with the record's script
 *     mapped through scriptMapping.c's table (ScriptMapping) and the
 *     component's rtl flag; positions chained across records like
 *     HBShaper.store_layout_results (startX float chaining);
 *   - component origins = TextLine.init's locs: x accumulation of component
 *     advances in VISUAL order (computeComponentOrder verbatim). The
 *     italic-angle adjustment between components cancels for a single
 *     font+style (pcm == cm), and y stays on the roman baseline.
 *
 * The caller blits each glyph at
 * floor((float)(penX + componentLoc) + 0.5f + posX + topLeftX): one
 * drawGlyphVector call per component upstream = one +0.5f bias per
 * component (GlyphList.setFromGlyphVector).
 */
package org.plantumlwasm.shim.font;

import org.plantumlwasm.bridge.HbBridge;
import org.plantumlwasm.shim.java_text.Bidi;
import org.plantumlwasm.shim.sun_font.BidiUtils;
import org.plantumlwasm.shim.sun_font.ScriptRun;

public final class ComplexText {

    private ComplexText() {}

    /** hb-module slot registry (JDK_MAX_FONTS = 24 in the shim). */
    private static final String[] slotKeys = new String[24];
    private static int nextSlot = 0;

    private static int slotFor(FontMetricsEmbed m) {
        // outlineKey() is null for built-in non-DejaVu faces (Noto Emoji):
        // fall back to a per-instance identity key (the FontMetricsEmbed
        // registry hands out one stable instance per face).
        String key = m.outlineKey();
        if (key == null) key = "face@" + System.identityHashCode(m);
        for (int i = 0; i < nextSlot; i++)
            if (slotKeys[i].equals(key)) return i;
        final int slot = (nextSlot < slotKeys.length) ? nextSlot : slotKeys.length - 1;
        HbBridge.loadJdkFont(slot, m.rawTtfBytes());
        slotKeys[slot] = key;
        if (nextSlot < slotKeys.length) nextSlot++;
        return slot;
    }

    /** Shaped glyphs. posX/posY are WITHIN the glyph's component (run of
     *  constant bidi level); compLoc is the component's visual origin
     *  (TextLine locs). Blit at
     *  floor((float)(penX + compLoc[g]) + 0.5f + posX[g] + topLeftX). */
    public static final class Shaped {
        public int[] gids;
        public float[] posX, posY, compLoc;
        public int count;
        Shaped(int cap) {
            gids = new int[cap]; posX = new float[cap];
            posY = new float[cap]; compLoc = new float[cap];
        }
        void add(int gid, float x, float y, float loc) {
            if (count == gids.length) {
                int n = count * 2 + 8;
                int[] g2 = new int[n]; System.arraycopy(gids, 0, g2, 0, count); gids = g2;
                float[] a = new float[n]; System.arraycopy(posX, 0, a, 0, count); posX = a;
                float[] b = new float[n]; System.arraycopy(posY, 0, b, 0, count); posY = b;
                float[] c = new float[n]; System.arraycopy(compLoc, 0, c, 0, count); compLoc = c;
            }
            gids[count] = gid; posX[count] = x; posY[count] = y; compLoc[count] = loc;
            count++;
        }
        public int count() { return count; }
    }

    private static final class Component {
        final int start, limit, level;
        int glyphFrom, glyphTo;      // range in the Shaped arrays
        float advance;               // store_layout_results final startX
        Component(int s, int l, int lv) { start = s; limit = l; level = lv; }
    }

    /** TextLayout-equivalent layout of a whole paragraph.
     *
     *  ptSize = the DEVICE point size (user size x devScale, what the hb
     *  font/strike sees: SDCache gtx = dtx.scale(ptSizeUser)); devScale =
     *  the FRC's linear scale (dtx). Positions come back in USER units,
     *  matching the observed upstream contract (TextLayout.getAdvance is
     *  frc-scale-invariant; host-probed): store_layout_results scale =
     *  1/65536/devScale. The caller then applies dtx to the positions and
     *  the component origins, like StandardGlyphVector.setupGlyphImages +
     *  TextLine.draw do. */
    public static Shaped layout(FontMetricsEmbed m, String text, float ptSize,
                                float devScale) {
        final char[] chars = text.toCharArray();
        final int len = chars.length;

        // --- TextLine.fastCreateTextLine verbatim flow ---
        byte[] levels = null;
        int[] charsLtoV = null;
        if (Bidi.requiresBidi(chars, 0, len)) {
            Bidi bidi = new Bidi(chars, 0, null, 0, len,
                    Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT);
            if (!bidi.isLeftToRight()) {
                levels = BidiUtils.getLevels(bidi);
                int[] charsVtoL = BidiUtils.createVisualToLogicalMap(levels);
                charsLtoV = BidiUtils.createInverseMap(charsVtoL);
            }
        }

        // components = maximal same-level chunks (firstVisualChunk "new version")
        java.util.List<Component> comps = new java.util.ArrayList<>(4);
        int pos = 0;
        while (pos < len) {
            int limit = len;
            if (charsLtoV != null && levels != null) {
                byte dir = levels[pos];
                int p = pos;
                while (++p < len && levels[p] == dir) { }
                limit = p;
            }
            comps.add(new Component(pos, limit, levels == null ? 0 : levels[pos]));
            pos = limit;
        }

        // --- per component: GlyphLayout.layout mirror ---
        final int slot = slotFor(m);
        final Shaped out = new Shaped(len + 4);
        final ScriptRun scriptRuns = new ScriptRun();
        for (Component comp : comps) {
            final boolean rtl = (comp.level & 1) != 0;
            comp.glyphFrom = out.count;
            // engine records = script runs, logical order
            scriptRuns.init(chars, comp.start, comp.limit - comp.start);
            java.util.List<int[]> records = new java.util.ArrayList<>(2);
            int start = comp.start;
            while (scriptRuns.next()) {
                int rl = scriptRuns.getScriptLimit();
                records.add(new int[]{start, rl, scriptRuns.getScriptCode()});
                start = rl;
            }
            // RTL components iterate records in reverse (GlyphLayout ix/dir)
            float x = 0f, y = 0f;   // pt chaining (store_layout_results startX/startY)
            final int n = records.size();
            for (int r = 0; r < n; r++) {
                int[] er = records.get(rtl ? n - 1 - r : r);
                int tag = ScriptMapping.hbScriptTag(er[2]);
                int[] rec = HbBridge.shapeRun(slot, chars, er[0], er[1], tag, rtl, ptSize);
                int gc = rec[0];
                // store_layout_results verbatim: scale = 1/65536/devScale,
                // float accumulation, y_offset subtracted.
                final float scale = 1.0f / 65536.0f / devScale;
                float rx = 0f, ry = 0f;
                for (int i = 0; i < gc; i++) {
                    int gid = rec[1 + 6 * i];
                    int xa = rec[1 + 6 * i + 2], ya = rec[1 + 6 * i + 3];
                    int xo = rec[1 + 6 * i + 4], yo = rec[1 + 6 * i + 5];
                    out.add(gid, x + rx + xo * scale, y + ry - yo * scale, 0f);
                    rx += xa * scale;
                    ry += ya * scale;
                }
                x += rx;
                y += ry;
            }
            comp.glyphTo = out.count;
            comp.advance = x;
        }

        // --- TextLine.init locs: component origins in VISUAL order ---
        int nc = comps.size();
        int[] visualOf = null;       // computeComponentOrder verbatim
        if (charsLtoV != null && nc > 1) {
            int[] componentOrder = new int[nc];
            for (int i = 0; i < nc; i++)
                componentOrder[i] = charsLtoV[comps.get(i).start];
            componentOrder = BidiUtils.createContiguousOrder(componentOrder);
            visualOf = BidiUtils.createInverseMap(componentOrder);
        }
        float x = 0f;
        for (int vi = 0; vi < nc; vi++) {
            Component comp = comps.get(visualOf == null ? vi : visualOf[vi]);
            for (int g = comp.glyphFrom; g < comp.glyphTo; g++) out.compLoc[g] = x;
            x += comp.advance;
        }
        return out;
    }
}
