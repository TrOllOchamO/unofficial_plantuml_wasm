/* PROVENANCE: our own code (measurement shim over vendored HarfBuzz +
 * FreeType). Category: GLUE.
 *
 * UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libfontmanager/HBShaper_Panama.c sha256:e9c736c2cd2a3197 [nodiff: parts ported]
 * UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libfontmanager/hb-jdk-font.cc sha256:49b8e068771b99e7 [nodiff: parts ported]
 * UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/font/HBShaper.java sha256:bfec71a1d4f580f0 [nodiff: parts ported]
 * UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/font/FontUtilities.java sha256:94bfdaf862f5c1fe [nodiff: parts ported]
 *
 * In-module replacement for PlantUML's LatexManager text measurement (the
 * CLI shells out to a live `xelatex`; WASI cannot). Reproduces XeTeX's TeX
 * box dimensions of `\sbox0{styleText}` BYTE-FOR-BYTE, derived source-first
 * from texk/web2c/xetexdir (XeTeXFontInst.cpp, XeTeX_ext.c), the TECkit
 * tex-text.map, and xelatex's \the\spacefactor. Proven identical to real
 * xelatex over 12000 fuzzed strings on all four Latin Modern faces
 * (third-party/harfbuzz/measure-fuzz.c is the same model with a native
 * main). The model:
 *   - shaping/advances from HarfBuzz (kern GPOS + liga GSUB), scale=upm;
 *   - glyph height/depth from FreeType control box (FT_Glyph_Get_CBox), the
 *     exact source XeTeX uses (NOT hb glyph extents, which round 1 sp off);
 *   - unitsToPoints in float, D2Fix(d) = (int)(d*65536 + 0.5);
 *   - width per space-free word = D2Fix of one unitsToPoints of the summed
 *     integer advances; interword glue = \fontdimen2 (+ \fontdimen7 when the
 *     space factor >= 2000); space factor per tex.web 1034;
 *   - tex-text input ligatures; hpack clamps height/depth to max(0, .);
 *   - \textit/\textbf add the last glyph's italic correction.
 * Measurement is always at 10pt (calculateDimension does not scale, styleText
 * does not encode a size).
 *
 * ABI: the four Latin Modern faces are baked into the module. The host
 * writes UTF-8 text into hb_text_in and calls hb_measure(len, face,
 * italicOrBold) with face in 0..3 (regular, bold, italic, bolditalic) and
 * italicOrBold=1 when styleText wraps in \textit and/or \textbf; it writes
 * [w_sp, h_sp, d_sp] (three int32 LE) into hb_out.
 */
/*
 * Copyright (c) 2008, 2025, Oracle and/or its affiliates. All rights reserved.
 * Modifications Copyright (c) 2025, 2026, the plantuml-wasm contributors.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */
#include <stdint.h>
#include <string.h>
#include <stdlib.h>

#include "hb.h"
#include "hb-ot.h"
#include <ft2build.h>
#include FT_FREETYPE_H
#include FT_GLYPH_H
#include FT_ADVANCES_H

#define BUF_CAP (4 * 1024 * 1024)
static uint8_t text_buf[BUF_CAP];
static int32_t out_buf[3];

int hb_text_in(void)       { return (int)(uintptr_t)text_buf; }
void *hb_text_ptr(void)    { return text_buf; }   /* native tests (64-bit ptr) */
int hb_text_capacity(void) { return BUF_CAP; }
int hb_out(void)           { return (int)(uintptr_t)out_buf; }

/* The four Latin Modern faces are baked into the module (fonts_data.c,
 * generated from the sha-pinned OTFs by build-emcc.sh): index 0 regular,
 * 1 bold, 2 italic, 3 bolditalic. */
extern const unsigned char *lm_faces[4];
extern const unsigned int   lm_faces_len[4];

typedef struct {
    hb_face_t *hbface; hb_font_t *hbfont; FT_Face ftface;
    int upm; int32_t fd2, fd7; int loaded;
} Face;
static Face g_faces[4];
static FT_Library g_ftlib = NULL;
static const float g_point_size = 10.0f;   /* TikZ measurement is always at 10pt */

/* current face during a measurement */
static Face *g_cur = NULL;
static float units_to_points(float units) { return (units * g_point_size) / (float)g_cur->upm; }
static int32_t D2Fix(double d) { return (int32_t)(d * 65536.0 + 0.5); }

static int load_face(int idx) {
    Face *fa = &g_faces[idx];
    if (fa->loaded) return 0;
    if (!g_ftlib) FT_Init_FreeType(&g_ftlib);
    const unsigned char *data = lm_faces[idx];
    unsigned int len = lm_faces_len[idx];
    hb_blob_t *blob = hb_blob_create((const char *)data, len,
                                     HB_MEMORY_MODE_READONLY, NULL, NULL);
    fa->hbface = hb_face_create(blob, 0);
    hb_blob_destroy(blob);
    fa->hbfont = hb_font_create(fa->hbface);
    if (FT_New_Memory_Face(g_ftlib, data, len, 0, &fa->ftface)) return -1;
    fa->upm = fa->ftface->units_per_EM;
    hb_font_set_scale(fa->hbfont, fa->upm, fa->upm);
    Face *save = g_cur; g_cur = fa;
    FT_UInt sp = FT_Get_Char_Index(fa->ftface, 0x20);
    FT_Load_Glyph(fa->ftface, sp, FT_LOAD_NO_SCALE);
    fa->fd2 = D2Fix(units_to_points((float)fa->ftface->glyph->metrics.horiAdvance));
    fa->fd7 = fa->fd2 / 3;
    g_cur = save;
    fa->loaded = 1;
    return 0;
}

static int cbox(unsigned gid, long *ymin, long *ymax) {
    if (FT_Load_Glyph(g_cur->ftface, gid, FT_LOAD_NO_SCALE)) return 0;
    FT_Glyph gl;
    if (FT_Get_Glyph(g_cur->ftface->glyph, &gl)) return 0;
    FT_BBox bb;
    FT_Glyph_Get_CBox(gl, FT_GLYPH_BBOX_UNSCALED, &bb);
    FT_Done_Glyph(gl);
    *ymin = bb.yMin; *ymax = bb.yMax;
    return 1;
}

/* XeTeXFontInst::getGlyphItalCorr for the last glyph (added by \textit/\textbf). */
static int32_t ital_corr(unsigned gid) {
    if (FT_Load_Glyph(g_cur->ftface, gid, FT_LOAD_NO_SCALE)) return 0;
    FT_Glyph gl;
    if (FT_Get_Glyph(g_cur->ftface->glyph, &gl)) return 0;
    FT_BBox bb;
    FT_Glyph_Get_CBox(gl, FT_GLYPH_BBOX_UNSCALED, &bb);
    FT_Done_Glyph(gl);
    FT_Fixed adv = 0; FT_Get_Advance(g_cur->ftface, gid, FT_LOAD_NO_SCALE, &adv);
    float w = units_to_points((float)adv);
    float xm = units_to_points((float)bb.xMax);
    return (xm > w) ? D2Fix(xm - w) : 0;
}

/* TECkit tex-text.map (complete): ASCII input ligatures. */
static int tex_text_map(const uint32_t *in, int n, uint32_t *out) {
    int i = 0, o = 0;
    while (i < n) {
        uint32_t c = in[i];
        if (c == '-' && i+2 < n && in[i+1] == '-' && in[i+2] == '-') { out[o++] = 0x2014; i += 3; }
        else if (c == '-' && i+1 < n && in[i+1] == '-') { out[o++] = 0x2013; i += 2; }
        else if (c == '`' && i+1 < n && in[i+1] == '`') { out[o++] = 0x201C; i += 2; }
        else if (c == '\'' && i+1 < n && in[i+1] == '\'') { out[o++] = 0x201D; i += 2; }
        else if (c == ',' && i+1 < n && in[i+1] == ',') { out[o++] = 0x201E; i += 2; }
        else if (c == '<' && i+1 < n && in[i+1] == '<') { out[o++] = 0x00AB; i += 2; }
        else if (c == '>' && i+1 < n && in[i+1] == '>') { out[o++] = 0x00BB; i += 2; }
        else if (c == '`') { out[o++] = 0x2018; i += 1; }
        else if (c == '\'') { out[o++] = 0x2019; i += 1; }
        else if (c == '"') { out[o++] = 0x201D; i += 1; }
        else if (c == '!' && i+1 < n && in[i+1] == '`') { out[o++] = 0x00A1; i += 2; }
        else if (c == '?' && i+1 < n && in[i+1] == '`') { out[o++] = 0x00BF; i += 2; }
        else { out[o++] = c; i += 1; }
    }
    return o;
}

static unsigned g_last_gid = 0;
static int64_t shape_word(const uint32_t *cps, int ncp, float *yMax, float *yMin) {
    uint32_t mapped[2048];
    int nm = tex_text_map(cps, ncp, mapped);
    hb_buffer_t *buf = hb_buffer_create();
    for (int k = 0; k < nm; k++) hb_buffer_add(buf, mapped[k], k);
    hb_buffer_set_content_type(buf, HB_BUFFER_CONTENT_TYPE_UNICODE);
    hb_buffer_set_direction(buf, HB_DIRECTION_LTR);
    hb_buffer_set_script(buf, HB_SCRIPT_LATIN);
    hb_buffer_set_language(buf, hb_language_from_string("en", -1));
    hb_shape(g_cur->hbfont, buf, NULL, 0);
    unsigned n = hb_buffer_get_length(buf);
    hb_glyph_info_t *info = hb_buffer_get_glyph_infos(buf, NULL);
    hb_glyph_position_t *pos = hb_buffer_get_glyph_positions(buf, NULL);
    int64_t units = 0;
    for (unsigned i = 0; i < n; i++) {
        units += pos[i].x_advance;
        long ymin, ymax;
        if (cbox(info[i].codepoint, &ymin, &ymax)) {
            float ht = units_to_points((float)ymax);
            float dp = units_to_points((float)ymin);
            if (ht > *yMax) *yMax = ht;
            if (dp < *yMin) *yMin = dp;
        }
    }
    if (n > 0) g_last_gid = info[n-1].codepoint;
    hb_buffer_destroy(buf);
    return units;
}

/* \sfcode (LaTeX nonfrenchspacing): uppercase 999, sentence punctuation
 * raises the space factor; closing marks )]'} and closing guillemet are
 * transparent (0). Verified from xelatex \the\spacefactor. */
static int sfcode(uint32_t c) {
    if (c >= 'A' && c <= 'Z') return 999;
    if ((c >= 0xC0 && c <= 0xD6) || (c >= 0xD8 && c <= 0xDE)) return 999;
    switch (c) {
        case '.': case '?': case '!': return 3000;
        case ':': return 2000;
        case ';': return 1500;
        case ',': return 1250;
        case ')': case '\'': case ']': case '}': return 0;
        case 0xBB: return 0;
        default: return 1000;
    }
}

static int utf8_decode(const uint8_t *p, int len, uint32_t *out, int cap) {
    int o = 0, i = 0;
    while (i < len && o < cap) {
        uint32_t c; uint8_t b = p[i];
        if (b < 0x80) { c = b; i += 1; }
        else if ((b >> 5) == 6 && i+1 < len) { c = (b & 0x1f) << 6 | (p[i+1] & 0x3f); i += 2; }
        else if ((b >> 4) == 14 && i+2 < len) { c = (b & 0x0f) << 12 | (p[i+1] & 0x3f) << 6 | (p[i+2] & 0x3f); i += 3; }
        else if (i+3 < len) { c = (b & 0x07) << 18 | (p[i+1] & 0x3f) << 12 | (p[i+2] & 0x3f) << 6 | (p[i+3] & 0x3f); i += 4; }
        else { i += 1; continue; }
        out[o++] = c;
    }
    return o;
}

/* italicOrBold: 1 when styleText wraps in \textit and/or \textbf (adds the
 * last glyph's italic correction), 0 for the regular face. */
int hb_measure(int text_len, int face, int italicOrBold) {
    if (face < 0 || face > 3) return -1;
    if (load_face(face) != 0) return -1;
    g_cur = &g_faces[face];
    static uint32_t cp[65536];
    int n = utf8_decode(text_buf, text_len, cp, 65536);
    int64_t width = 0;
    float yMax = -65536.0f, yMin = 65536.0f;
    int f = 1000, i = 0, any = 0;
    g_last_gid = 0;
    while (i < n) {
        if (cp[i] == ' ') {                          /* one glue per run of spaces */
            width += g_cur->fd2 + (f >= 2000 ? g_cur->fd7 : 0);
            while (i < n && cp[i] == ' ') i++;
            continue;
        }
        if (cp[i] == 0xA0) {                          /* ~ / nbsp = TeX control space
                                                        "\ ": plain fd2, ignores the
                                                        space factor (no fd7) */
            width += g_cur->fd2;
            i++;
            continue;
        }
        int j = i;
        while (j < n && cp[j] != ' ' && cp[j] != 0xA0) {
            int s = sfcode(cp[j]);
            if (s) f = (f < 1000 && s > 1000) ? 1000 : s;
            j++;
        }
        if (j > i) {
            int64_t units = shape_word(cp + i, j - i, &yMax, &yMin);
            width += D2Fix(units_to_points((float)units));
            any = 1;
        }
        i = j;
    }
    if (italicOrBold && any) width += ital_corr(g_last_gid);

    int32_t hh = (yMax > -65535.0f) ? D2Fix(yMax) : 0;
    int32_t dd = (yMin <  65535.0f) ? -D2Fix(yMin) : 0;
    out_buf[0] = (int32_t)width;
    out_buf[1] = hh > 0 ? hh : 0;
    out_buf[2] = dd > 0 ? dd : 0;
    return 0;
}

/* ===================================================================== */
/* JDK TextLayout shaping (complex-text raster parity).                  */
/*                                                                       */
/* Replicates the CLI's sun.font layout chain for COMPLEX text           */
/* (GlyphListPipe.drawString falls back to TextLayout -> SunLayoutEngine */
/* -> jdk_hb_shape, openjdk/jdk25u@jdk-25.0.5-ga HBShaper_Panama.c +     */
/* hb-jdk-font.cc; the JDK bundles harfbuzz 14.2.0, this module builds   */
/* the same release):                                                   */
/*   - hb_font scale = HBFloatToFixed(ptSize * devScale), devScale = 1   */
/*     (the JDK default: HB_NODEVTX unset);                              */
/*   - custom font funcs, hb-jdk-font.cc verbatim: nominal glyph = the   */
/*     JDK CharToGlyphMapper (cmap + default-ignorables -> INVISIBLE     */
/*     65535), h_advance = the STRIKE advance (FreeType linear advance   */
/*     at the pixel size, FTFixedToFloat -> HBFloatToFixed float         */
/*     round-trip), v_advance y = 0, h_origin = (0,0) true, v_origin =   */
/*     false, h/v_kerning = 0, extents = false, contour_point via the    */
/*     FT outline at pixel size (strike getGlyphPoint);                  */
/*   - buffer: script, invisible glyph 65535, default OT language,       */
/*     direction LTR/RTL per run, cluster level MONOTONE_CHARACTERS,     */
/*     UTF-16 with full-string context;                                  */
/*   - features: kern/liga toggled per the JDK typo flags (both OFF for  */
/*     a plain TextLayout: "-kern","-liga"); mandatory features (ccmp,   */
/*     rlig, mark, mkmk) stay on, hb_shape_full.                         */
/* Output records are the raw hb fixed positions; the Java side applies  */
/* HBShaper.store_layout_results verbatim (scale = 1/65536/devScale,     */
/* float accumulation).                                                  */

#define JDK_MAX_FONTS 24
typedef struct {
    hb_face_t *face; FT_Face ft;
    uint8_t *data; unsigned int len;
    int loaded;
} JdkFont;
static JdkFont g_jdk[JDK_MAX_FONTS];

/* out record: 6 x int32 per glyph, after a 1 x int32 count header */
#define JDK_OUT_CAP (1 + 6 * 4096)
static int32_t jdk_out_buf[JDK_OUT_CAP];
int jdk_out(void) { return (int)(uintptr_t)jdk_out_buf; }
void *jdk_out_ptr(void) { return jdk_out_buf; }   /* native tests */

/* openjdk FontUtilities.isIgnorableWhitespace + isDefaultIgnorable
 * (jdk-25.0.5-ga), the codepoints TrueTypeGlyphMapper sends to
 * INVISIBLE_GLYPH_ID before the cmap lookup. C transposition. */
static int jdk_is_ignorable(unsigned int ch) {
    if ((ch >= 0x0009 && ch <= 0x000d) || ch == 0x0085
        || ch == 0x2028 || ch == 0x2029) return 1;   /* ignorable whitespace */
    if (ch < 0x00AD) return 0;
    unsigned int plane = ch >> 16;
    if (plane == 0) {
        unsigned int page = ch >> 8;
        switch (page) {
            case 0x00: return ch == 0x00AD;
            case 0x03: return ch == 0x034F;
            case 0x06: return ch == 0x061C;
            case 0x17: return ch >= 0x17B4 && ch <= 0x17B5;
            case 0x18: return ch >= 0x180B && ch <= 0x180E;
            case 0x20: return (ch >= 0x200B && ch <= 0x200F)
                           || (ch >= 0x202A && ch <= 0x202E)
                           || (ch >= 0x2060 && ch <= 0x206F);
            case 0xFE: return (ch >= 0xFE00 && ch <= 0xFE0F) || ch == 0xFEFF;
            case 0xFF: return ch >= 0xFFF0 && ch <= 0xFFF8;
            default: return 0;
        }
    } else if (plane == 1) {
        return ch >= 0x1D173 && ch <= 0x1D17A;
    } else if (plane == 0x0E) {
        return ch >= 0xE0000 && ch <= 0xE0FFF;
    }
    return 0;
}

#define JDK_INVISIBLE_GLYPH 65535
#define HBFloatToFixed(f) ((int)((f) * (float)(1 << 16)))

/* JDK strike advance for AA+FM (our raster's DriverTextG2d context):
 * FreetypeFontScaler under FM = FTFixedToFloat(linearHoriAdvance) - the
 * float round-trip is part of the contract. */
static float jdk_strike_advance(JdkFont *jf, unsigned int gid, float ptSize) {
    /* FloatToF26Dot6 truncates in freetypeScaler.c */
    if (FT_Set_Char_Size(jf->ft, 0, (FT_F26Dot6)(ptSize * 64), 72, 72)) return 0.0f;
    FT_Fixed adv = 0;
    if (FT_Get_Advance(jf->ft, gid, FT_LOAD_NO_HINTING, &adv)) return 0.0f;
    return (float)adv / (float)(1 << 16);   /* FTFixedToFloat */
}

typedef struct { JdkFont *jf; float ptSize; } JdkShapeCtx;

static hb_bool_t jdkf_nominal(hb_font_t *f, void *data, hb_codepoint_t u,
                              hb_codepoint_t *glyph, void *ud) {
    (void)f; (void)ud;
    JdkShapeCtx *c = (JdkShapeCtx *)data;
    if (jdk_is_ignorable(u)) { *glyph = JDK_INVISIBLE_GLYPH; return 1; }
    *glyph = FT_Get_Char_Index(c->jf->ft, u);
    return *glyph != 0;
}

static hb_bool_t jdkf_variation(hb_font_t *f, void *data, hb_codepoint_t u,
                                hb_codepoint_t vs, hb_codepoint_t *glyph, void *ud) {
    (void)f; (void)ud;
    JdkShapeCtx *c = (JdkShapeCtx *)data;
    *glyph = FT_Face_GetCharVariantIndex(c->jf->ft, u, vs);
    return *glyph != 0;
}

static hb_position_t jdkf_h_advance(hb_font_t *f, void *data, hb_codepoint_t g, void *ud) {
    (void)f; (void)ud;
    JdkShapeCtx *c = (JdkShapeCtx *)data;
    if ((g & 0xfffe) == 0xfffe) return 0;
    return HBFloatToFixed(jdk_strike_advance(c->jf, g, c->ptSize));
}

static hb_position_t jdkf_v_advance(hb_font_t *f, void *data, hb_codepoint_t g, void *ud) {
    (void)f; (void)data; (void)g; (void)ud;
    return 0;   /* strike pt.y == 0 for horizontal text */
}

static hb_bool_t jdkf_h_origin(hb_font_t *f, void *data, hb_codepoint_t g,
                               hb_position_t *x, hb_position_t *y, void *ud) {
    (void)f; (void)data; (void)g; (void)ud;
    *x = 0; *y = 0; return 1;
}

static hb_bool_t jdkf_v_origin(hb_font_t *f, void *data, hb_codepoint_t g,
                               hb_position_t *x, hb_position_t *y, void *ud) {
    (void)f; (void)data; (void)g; (void)x; (void)y; (void)ud;
    return 0;
}

static hb_position_t jdkf_kerning0(hb_font_t *f, void *data, hb_codepoint_t a,
                                   hb_codepoint_t b, void *ud) {
    (void)f; (void)data; (void)a; (void)b; (void)ud;
    return 0;
}

static hb_bool_t jdkf_extents(hb_font_t *f, void *data, hb_codepoint_t g,
                              hb_glyph_extents_t *e, void *ud) {
    (void)f; (void)data; (void)g; (void)e; (void)ud;
    return 0;   /* hb-jdk: TODO/false */
}

static hb_bool_t jdkf_contour_point(hb_font_t *f, void *data, hb_codepoint_t g,
                                    unsigned int idx, hb_position_t *x,
                                    hb_position_t *y, void *ud) {
    (void)f; (void)ud;
    JdkShapeCtx *c = (JdkShapeCtx *)data;
    if ((g & 0xfffe) == 0xfffe) { *x = 0; *y = 0; return 1; }
    /* strike getGlyphPoint: outline point at the pixel size */
    if (FT_Set_Char_Size(c->jf->ft, 0, (FT_F26Dot6)(c->ptSize * 64), 72, 72)
        || FT_Load_Glyph(c->jf->ft, g, FT_LOAD_NO_HINTING)
        || c->jf->ft->glyph->format != FT_GLYPH_FORMAT_OUTLINE
        || idx >= (unsigned int)c->jf->ft->glyph->outline.n_points) {
        *x = 0; *y = 0; return 1;
    }
    /* 26.6 outline coords -> float px -> HBFloatToFixed */
    *x = HBFloatToFixed((float)c->jf->ft->glyph->outline.points[idx].x / 64.0f);
    *y = HBFloatToFixed((float)c->jf->ft->glyph->outline.points[idx].y / 64.0f);
    return 1;
}

static hb_font_funcs_t *jdk_font_funcs(void) {
    static hb_font_funcs_t *ff = NULL;
    if (!ff) {
        ff = hb_font_funcs_create();
        hb_font_funcs_set_nominal_glyph_func(ff, jdkf_nominal, NULL, NULL);
        hb_font_funcs_set_variation_glyph_func(ff, jdkf_variation, NULL, NULL);
        hb_font_funcs_set_glyph_h_advance_func(ff, jdkf_h_advance, NULL, NULL);
        hb_font_funcs_set_glyph_v_advance_func(ff, jdkf_v_advance, NULL, NULL);
        hb_font_funcs_set_glyph_h_origin_func(ff, jdkf_h_origin, NULL, NULL);
        hb_font_funcs_set_glyph_v_origin_func(ff, jdkf_v_origin, NULL, NULL);
        hb_font_funcs_set_glyph_h_kerning_func(ff, jdkf_kerning0, NULL, NULL);
        hb_font_funcs_set_glyph_v_kerning_func(ff, jdkf_kerning0, NULL, NULL);
        hb_font_funcs_set_glyph_extents_func(ff, jdkf_extents, NULL, NULL);
        hb_font_funcs_set_glyph_contour_point_func(ff, jdkf_contour_point, NULL, NULL);
        hb_font_funcs_make_immutable(ff);
    }
    return ff;
}

/* Loads a font for JDK shaping: the TTF/OTF bytes are in hb_text_in.
 * Returns 0, or <0 on error. The bytes are COPIED (the input buffer is
 * reused by every call). */
int jdk_load_font(int slot, int len) {
    if (slot < 0 || slot >= JDK_MAX_FONTS || len <= 0 || len > BUF_CAP) return -1;
    JdkFont *jf = &g_jdk[slot];
    if (jf->loaded) {          /* replace (user-font slots can be reused) */
        hb_face_destroy(jf->face);
        FT_Done_Face(jf->ft);
        free(jf->data);
        jf->loaded = 0;
    }
    if (!g_ftlib) FT_Init_FreeType(&g_ftlib);
    jf->data = (uint8_t *)malloc((size_t)len);
    if (!jf->data) return -2;
    memcpy(jf->data, text_buf, (size_t)len);
    jf->len = (unsigned int)len;
    hb_blob_t *blob = hb_blob_create((const char *)jf->data, jf->len,
                                     HB_MEMORY_MODE_READONLY, NULL, NULL);
    jf->face = hb_face_create(blob, 0);
    hb_blob_destroy(blob);
    if (FT_New_Memory_Face(g_ftlib, jf->data, (FT_Long)jf->len, 0, &jf->ft)) {
        hb_face_destroy(jf->face); free(jf->data); return -3;
    }
    jf->loaded = 1;
    return 0;
}

/* Shapes ONE directional run, jdk_hb_shape verbatim.
 * Input: UTF-16 code units in hb_text_in (the FULL string, context);
 * nUnits = total units, offset/limit = the run within it.
 * script = hb_script_t tag (u32), rtl/kern/liga = the JDK typo flags,
 * ptSizeFixed = HBFloatToFixed(ptSize * devScale) with devScale = 1.
 * Output in jdk_out: [count][gid, cluster, x_adv, y_adv, x_off, y_off]...
 * (raw hb fixed values). Returns count, or <0 on error. */
int jdk_shape(int slot, int nUnits, int offset, int limit,
              int script, int rtl, int kern, int liga, int ptSizeFixed) {
    if (slot < 0 || slot >= JDK_MAX_FONTS || !g_jdk[slot].loaded) return -1;
    if (nUnits < 0 || (unsigned)(nUnits * 2) > BUF_CAP) return -2;
    JdkFont *jf = &g_jdk[slot];
    JdkShapeCtx ctx; ctx.jf = jf; ctx.ptSize = (float)ptSizeFixed / (float)(1 << 16);

    hb_font_t *font = hb_font_create(jf->face);
    hb_font_set_funcs(font, jdk_font_funcs(), &ctx, NULL);
    hb_font_set_scale(font, ptSizeFixed, ptSizeFixed);

    hb_buffer_t *buffer = hb_buffer_create();
    hb_buffer_set_script(buffer, (hb_script_t)script);
    hb_buffer_set_invisible_glyph(buffer, JDK_INVISIBLE_GLYPH);
    hb_buffer_set_language(buffer, hb_ot_tag_to_language(HB_OT_TAG_DEFAULT_LANGUAGE));
    hb_buffer_set_direction(buffer, rtl ? HB_DIRECTION_RTL : HB_DIRECTION_LTR);
    hb_buffer_set_cluster_level(buffer, HB_BUFFER_CLUSTER_LEVEL_MONOTONE_CHARACTERS);
    hb_buffer_add_utf16(buffer, (const uint16_t *)text_buf, nUnits,
                        (unsigned int)offset, limit - offset);

    hb_feature_t features[2];
    unsigned int featureCount = 0;
    hb_feature_from_string(kern ? "kern" : "-kern", -1, &features[featureCount++]);
    hb_feature_from_string(liga ? "liga" : "-liga", -1, &features[featureCount++]);

    hb_shape_full(font, buffer, features, featureCount, 0);

    unsigned int glyphCount = hb_buffer_get_length(buffer);
    hb_glyph_info_t *info = hb_buffer_get_glyph_infos(buffer, 0);
    unsigned int posLen = 0;
    hb_glyph_position_t *pos = hb_buffer_get_glyph_positions(buffer, &posLen);

    if (1 + 6 * glyphCount > JDK_OUT_CAP) { glyphCount = (JDK_OUT_CAP - 1) / 6; }
    jdk_out_buf[0] = (int32_t)glyphCount;
    for (unsigned int i = 0; i < glyphCount; i++) {
        int32_t *r = &jdk_out_buf[1 + 6 * i];
        r[0] = (int32_t)info[i].codepoint;    /* glyph id */
        r[1] = (int32_t)info[i].cluster;
        r[2] = pos[i].x_advance;
        r[3] = pos[i].y_advance;
        r[4] = pos[i].x_offset;
        r[5] = pos[i].y_offset;
    }
    hb_buffer_destroy(buffer);
    hb_font_destroy(font);
    return (int)jdk_out_buf[0];
}

