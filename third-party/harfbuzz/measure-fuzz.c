/* PROVENANCE: our own test harness (native measurement reference).
 * Category: GLUE (test).
 *
Native measurement mirroring XeTeX's exact arithmetic (texk/web2c/xetexdir
 * XeTeXFontInst.cpp getGlyphBounds/unitsToPoints + XeTeX_ext.c
 * measure_native_node). Width: per space-free word, sum float-point advances
 * (HarfBuzz, with kern/liga) then D2Fix; spaces = \fontdimen2 glue. h/d: over
 * all glyphs, CBox (control box) -> unitsToPoints (float) -> yMax/yMin ->
 * D2Fix. Prints w,h,d in sp for fuzzing vs xelatex. */
#include <stdint.h>
#include <string.h>
#include <stdlib.h>
#include <stdio.h>
#include <hb.h>
#include <hb-ot.h>
#include <ft2build.h>
#include FT_FREETYPE_H
#include FT_GLYPH_H
#include FT_ADVANCES_H

static hb_face_t *face; static hb_font_t *font;
static FT_Library ftlib; static FT_Face ftface;
static float point_size; static int upm;

/* XeTeXFontInst::unitsToPoints - computed in float. */
static float units_to_points(float units) { return (units * point_size) / (float)upm; }

/* D2Fix(d) = (Fixed)(int)(d*65536.0 + 0.5) ; C truncation toward zero. */
static int32_t D2Fix(double d) { return (int32_t)(d * 65536.0 + 0.5); }

static void load(const char *path, float pt) {
    hb_blob_t *blob = hb_blob_create_from_file(path);
    face = hb_face_create(blob, 0); hb_blob_destroy(blob);
    font = hb_font_create(face);
    FT_Init_FreeType(&ftlib); FT_New_Face(ftlib, path, 0, &ftface);
    upm = ftface->units_per_EM;
    point_size = pt;
    hb_font_set_scale(font, upm, upm);   /* HB advances in design units */
}

/* glyph CBox in font units (like XeTeX getGlyphBounds: NO_SCALE + CBox). */
static int cbox(unsigned gid, long *ymin, long *ymax) {
    if (FT_Load_Glyph(ftface, gid, FT_LOAD_NO_SCALE)) return 0;
    FT_Glyph g; if (FT_Get_Glyph(ftface->glyph, &g)) return 0;
    FT_BBox bb; FT_Glyph_Get_CBox(g, FT_GLYPH_BBOX_UNSCALED, &bb);
    FT_Done_Glyph(g);
    *ymin = bb.yMin; *ymax = bb.yMax;
    return 1;
}

static int32_t fd2_sp(void) {   /* interword glue = D2Fix(unitsToPoints(space advance)) */
    FT_UInt g = FT_Get_Char_Index(ftface, 0x20);
    FT_Load_Glyph(ftface, g, FT_LOAD_NO_SCALE);
    return D2Fix(units_to_points((float)ftface->glyph->metrics.horiAdvance));
}

/* XeTeXFontInst::getGlyphItalCorr : max(0, unitsToPoints(CBox.xMax) -
 * unitsToPoints(nominal advance)); \textit adds it for the last glyph. */
static int g_italic = 0;
static int32_t ital_corr(unsigned gid) {
    long ymin, ymax; int xmax_ok = 0; long xmax = 0;
    if (FT_Load_Glyph(ftface, gid, FT_LOAD_NO_SCALE) == 0) {
        FT_Glyph gl;
        if (FT_Get_Glyph(ftface->glyph, &gl) == 0) {
            FT_BBox bb; FT_Glyph_Get_CBox(gl, FT_GLYPH_BBOX_UNSCALED, &bb);
            FT_Done_Glyph(gl); xmax = bb.xMax; xmax_ok = 1;
        }
    }
    (void)ymin; (void)ymax;
    if (!xmax_ok) return 0;
    FT_Fixed adv = 0; FT_Get_Advance(ftface, gid, FT_LOAD_NO_SCALE, &adv);
    float w = units_to_points((float)adv);
    float xm = units_to_points((float)xmax);
    return (xm > w) ? D2Fix(xm - w) : 0;
}

/* Latin Modern's default `mapping=tex-text` (TECkit) rewrites ASCII input
 * ligatures before shaping. The common cases for label text: */
static int tex_text_map(const uint32_t *in, int n, uint32_t *out) {
    int i = 0, o = 0;
    while (i < n) {
        uint32_t c = in[i];
        if (c == '-' && i + 2 < n && in[i+1] == '-' && in[i+2] == '-') { out[o++] = 0x2014; i += 3; }
        else if (c == '-' && i + 1 < n && in[i+1] == '-') { out[o++] = 0x2013; i += 2; }
        else if (c == '`' && i + 1 < n && in[i+1] == '`') { out[o++] = 0x201C; i += 2; }
        else if (c == '\'' && i + 1 < n && in[i+1] == '\'') { out[o++] = 0x201D; i += 2; }
        else if (c == ',' && i + 1 < n && in[i+1] == ',') { out[o++] = 0x201E; i += 2; }
        else if (c == '<' && i + 1 < n && in[i+1] == '<') { out[o++] = 0x00AB; i += 2; }
        else if (c == '>' && i + 1 < n && in[i+1] == '>') { out[o++] = 0x00BB; i += 2; }
        else if (c == '`') { out[o++] = 0x2018; i += 1; }
        else if (c == '\'') { out[o++] = 0x2019; i += 1; }
        else if (c == '"') { out[o++] = 0x201D; i += 1; }
        else if (c == '!' && i + 1 < n && in[i+1] == '`') { out[o++] = 0x00A1; i += 2; }
        else if (c == '?' && i + 1 < n && in[i+1] == '`') { out[o++] = 0x00BF; i += 2; }
        else { out[o++] = c; i += 1; }
    }
    return o;
}

/* Returns the integer design-unit advance sum (HB accumulates exactly at
 * scale=upm; XeTeX reads positions[n].x = that pen sum, then converts to
 * points ONCE), and folds glyph CBox into yMax/yMin. */
static unsigned g_last_gid = 0;
static int64_t shape_word(const uint32_t *cps, int ncp, float *yMax, float *yMin) {
    uint32_t mapped[512]; int nm = tex_text_map(cps, ncp, mapped);
    hb_buffer_t *buf = hb_buffer_create();
    for (int k = 0; k < nm; k++) hb_buffer_add(buf, mapped[k], k);
    hb_buffer_set_content_type(buf, HB_BUFFER_CONTENT_TYPE_UNICODE);
    hb_buffer_set_direction(buf, HB_DIRECTION_LTR);
    hb_buffer_set_script(buf, HB_SCRIPT_LATIN);
    hb_buffer_set_language(buf, hb_language_from_string("en", -1));
    hb_shape(font, buf, NULL, 0);
    unsigned n = hb_buffer_get_length(buf);
    hb_glyph_info_t *info = hb_buffer_get_glyph_infos(buf, NULL);
    hb_glyph_position_t *pos = hb_buffer_get_glyph_positions(buf, NULL);
    int64_t units = 0;
    for (unsigned i = 0; i < n; i++) {
        units += pos[i].x_advance;                  /* integer design units */
        long ymin, ymax;
        if (cbox(info[i].codepoint, &ymin, &ymax)) {
            float ht = units_to_points((float)ymax);
            float dp = units_to_points((float)ymin);
            if (ht > *yMax) *yMax = ht;
            if (dp < *yMin) *yMin = dp;
        }
    }
    if (n > 0) g_last_gid = info[n - 1].codepoint;
    hb_buffer_destroy(buf);
    return units;
}

/* minimal UTF-8 -> codepoints */
static int utf8_decode(const char *s, uint32_t *out) {
    const unsigned char *p = (const unsigned char *)s; int o = 0;
    while (*p) {
        uint32_t c;
        if (*p < 0x80) c = *p++;
        else if ((*p >> 5) == 6) { c = (*p++ & 0x1f) << 6; c |= (*p++ & 0x3f); }
        else if ((*p >> 4) == 14) { c = (*p++ & 0x0f) << 12; c |= (*p++ & 0x3f) << 6; c |= (*p++ & 0x3f); }
        else { c = (*p++ & 0x07) << 18; c |= (*p++ & 0x3f) << 12; c |= (*p++ & 0x3f) << 6; c |= (*p++ & 0x3f); }
        out[o++] = c;
    }
    return o;
}

/* \sfcode (LaTeX nonfrenchspacing default): uppercase 999, sentence
 * punctuation raises the space factor, )'] are transparent (0). */
static int sfcode(uint32_t c) {
    if (c >= 'A' && c <= 'Z') return 999;
    /* Unicode uppercase letters also get sfcode 999 (LaTeX kernel). Latin-1
     * uppercase range covers the common accented capitals in labels. */
    if ((c >= 0xC0 && c <= 0xD6) || (c >= 0xD8 && c <= 0xDE)) return 999;
    switch (c) {
        case '.': case '?': case '!': return 3000;
        case ':': return 2000;
        case ';': return 1500;
        case ',': return 1250;
        /* Transparent marks (sfcode 0, keep the space factor): closing
         * delimiters and quotes. Verified from xelatex \the\spacefactor for
         * the protectText control sequences \} and \guillemotright{}. */
        case ')': case '\'': case ']': case '}': return 0;
        case 0xBB: return 0;   /* closing guillemet */
        default: return 1000;
    }
}

static void measure(const char *s, int32_t *w, int32_t *h, int32_t *d) {
    int fd2 = fd2_sp();
    int fd7 = fd2 / 3;   /* \fontdimen7 (extra_space) = space/3 for LM/cmr */
    uint32_t cp[1024]; int n = utf8_decode(s, cp);
    int64_t width = 0; float yMax = -65536.0f, yMin = 65536.0f;
    int f = 1000, i = 0, any = 0;
    g_last_gid = 0;
    while (i < n) {
        if (cp[i] == ' ') {                      /* one interword glue per run:
                                                    TeX collapses consecutive
                                                    spaces to a single token */
            width += fd2 + (f >= 2000 ? fd7 : 0);
            while (i < n && cp[i] == ' ') i++;   /* space does not change f */
            continue;
        }
        if (cp[i] == 0xA0) {                      /* ~ / nbsp = TeX control space
                                                    "\ ": plain fd2, ignores the
                                                    space factor (no fd7), does
                                                    not collapse */
            width += fd2;
            i++;
            continue;
        }
        int j = i;
        while (j < n && cp[j] != ' ' && cp[j] != 0xA0) {  /* update f across word */
            int s2 = sfcode(cp[j]);
            if (s2) f = (f < 1000 && s2 > 1000) ? 1000 : s2;
            j++;
        }
        if (j > i) {
            int64_t units = shape_word(cp + i, j - i, &yMax, &yMin);
            width += D2Fix(units_to_points((float)units));
            any = 1;
        }
        i = j;
    }
    /* \textit adds the last glyph's italic correction at the end of the box. */
    if (g_italic && any) width += ital_corr(g_last_gid);
    /* hpack initialises box height and depth to 0, so both are max(0, ...):
     * a glyph sitting entirely above the baseline (e.g. '*') has no depth. */
    int32_t hh = (yMax > -65535.0f) ? D2Fix(yMax) : 0;
    int32_t dd = (yMin <  65535.0f) ? -D2Fix(yMin) : 0;
    *w = (int32_t)width;
    *h = hh > 0 ? hh : 0;
    *d = dd > 0 ? dd : 0;
}

int main(int argc, char **argv) {
    /* argv: font at_size_sp italic(0|1) string... */
    load(argv[1], (float)(atoi(argv[2]) / 65536.0));
    g_italic = atoi(argv[3]);
    for (int a = 4; a < argc; a++) {
        int32_t w,h,d; measure(argv[a], &w,&h,&d);
        printf("%d,%d,%d\n", w, h, d);
    }
    return 0;
}
