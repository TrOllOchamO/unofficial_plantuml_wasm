/* PROVENANCE: our own code (emcc bridge/shim for the vendored library). Category: GLUE. */
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libfontmanager/freetypeScaler.c sha256:d9a3029ca65fee6c [nodiff: parts ported]
// Emscripten shim around FreeType - exposes a minimal C API for our TeaVM
// plantuml.wasm to call via wasm-merge'd multi-memory bridges. The TTF
// bytes live in freetype's memory (m1), copied there by the merge bridge ;
// glyph outlines come back as a packed segment array in output_buf, also
// in m1, that the Java side reads via the same bridge.
//
// API mirrors what FontMetricsEmbed + GlyphOutline used to do via sfntly,
// so the Java callers stay unchanged. The only difference upstream-vs-us
// is that all metric / outline math now goes through libfreetype, the
// same library OpenJDK on Linux uses via JNI for FontStrike.getCharAdvance
// and StandardGlyphVector.getOutline - eliminating the divergence between
// sfntly's parser and libfreetype's bytecode-hinted output.

/*
 * Copyright (c) 2007, 2026, Oracle and/or its affiliates. All rights reserved.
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
#include <stdlib.h>
#include <string.h>

#include <ft2build.h>
#include FT_FREETYPE_H
#include FT_OUTLINE_H
#include FT_ADVANCES_H
#include FT_SIZES_H
#include FT_MODULE_H
#include FT_DRIVER_H

// One slot per FontMetricsEmbed.Variant (currently 13 : 8 DejaVu + 4 Serif
// + 1 Noto Emoji). Partitioning (FontMetricsEmbed slot map): [0, 13) builtin
// variants, [64, 96) user-supplied fonts (recycled per render), [96, 160)
// fonts installed by Font.createFont (jlatexmath's bundled ~60 cm*/jlm_* +
// greek/cyrillic/euler TTFs; permanent, never recycled).
#define MAX_FACES 160

// Output buffer for a glyph bitmap or a serialized outline, grown on demand
// (output_reserve): a large glyph (a big font size, a high dpi) or a
// complex outline has no size limit, as on the JDK. Its address can change
// on growth: the caller reads ft_output_buf() after each call.

static FT_Library library = NULL;
static FT_Face faces[MAX_FACES] = { 0 };

// input_buf allocated ON DEMAND (see ft_input_reserve): sized to the TTF
// being loaded, so a document loading only small DejaVu faces (~700 KB)
// never reserves the 16 MB the largest font (Noto Emoji ~10 MB) would need.
static unsigned char *input_buf;   static size_t input_cap;
static unsigned char *output_buf;   static size_t output_cap;

static int output_reserve(size_t need) {
    if (need <= output_cap) return 0;
    size_t cap = output_cap ? output_cap : 16 * 1024;
    while (cap < need) cap *= 2;
    unsigned char *p = (unsigned char *)realloc(output_buf, cap);
    if (!p) return -1;
    output_buf = p;
    output_cap = cap;
    return 0;
}

// Cells the gray rasterizer takes when its pool on the stack is full
// (ft_longjmp in include-override/freetype/config/ftstdlib.h): chunks that
// never move, reused by every render (ft_gray_extra_reset at its start).
#define GRAY_CHUNK_CELLS 4096
static unsigned char **gray_chunks;  static int gray_chunk_count;
static int gray_chunk;  static int gray_used;

void* ft_gray_extra_cell(unsigned long size) {
    if (gray_chunk < gray_chunk_count && gray_used == GRAY_CHUNK_CELLS) {
        gray_chunk++;
        gray_used = 0;
    }
    if (gray_chunk == gray_chunk_count) {
        unsigned char **chunks = (unsigned char **)realloc(gray_chunks,
                sizeof(*chunks) * (size_t)(gray_chunk_count + 1));
        if (!chunks) __builtin_trap();
        gray_chunks = chunks;
        gray_chunks[gray_chunk_count] = (unsigned char *)malloc(size * GRAY_CHUNK_CELLS);
        if (!gray_chunks[gray_chunk_count]) __builtin_trap();
        gray_chunk_count++;
        gray_used = 0;
    }
    return gray_chunks[gray_chunk] + size * (size_t)gray_used++;
}

static void ft_gray_extra_reset(void) { gray_chunk = 0; gray_used = 0; }

// Per-load cursor - number of bytes written into output_buf for the
// current glyph. Not a segment count : each segment is SEGMENT_BYTES.
static int output_len = 0;
static int segment_count = 0;
static int has_open_contour = 0;   // 1 between a MOVETO and the next CLOSE

// FT_Outline_Decompose walks contour-by-contour but doesn't emit any
// "close contour" marker - it just calls moveto for the start of each
// contour and the previous one is implicitly closed. The PathIterator
// protocol on the Java side wants explicit SEG_CLOSE between contours,
// so we synthesize it : on each MOVETO past the first, emit a CLOSE
// before the MOVETO ; emit one final CLOSE after the decompose returns.
struct decompose_ctx {
    double y_flip;      // -1 for SVG-space output (Y down), +1 for raw FT
};

#define SEG_MOVETO 0
#define SEG_LINETO 1
#define SEG_QUADTO 2
#define SEG_CUBICTO 3
#define SEG_CLOSE  4

// One segment record: int32 type + 6 float32 coords (28 bytes), the unused
// coords zero. Must match GlyphOutline.SEGMENT_BYTES on the Java side.
#define SEGMENT_BYTES 28

static int emit_segment(int type, float a, float b, float c, float d, float e, float f) {
    if (output_reserve((size_t)output_len + SEGMENT_BYTES) != 0) return -1;
    int32_t t = type;
    float v[6] = { a, b, c, d, e, f };
    memcpy(output_buf + output_len, &t, 4);
    memcpy(output_buf + output_len + 4, v, 24);
    output_len += SEGMENT_BYTES;
    segment_count++;
    return 0;
}

// FreeType outline decomposition callbacks. Coords arrive in 26.6 fixed
// post-hinting (because we loaded with FT_LOAD_DEFAULT). We convert back
// to fractional pixels via /64.0 - same domain as our former
// GlyphOutline.calculatePath output.
static int dc_moveto(const FT_Vector* to, void* user) {
    struct decompose_ctx* ctx = (struct decompose_ctx*)user;
    if (has_open_contour) {
        if (emit_segment(SEG_CLOSE, 0, 0, 0, 0, 0, 0) != 0) return -1;
    }
    float x = (float)(to->x / 64.0);
    float y = (float)(to->y / 64.0 * ctx->y_flip);
    int rc = emit_segment(SEG_MOVETO, x, y, 0, 0, 0, 0);
    has_open_contour = 1;
    return rc;
}

static int dc_lineto(const FT_Vector* to, void* user) {
    struct decompose_ctx* ctx = (struct decompose_ctx*)user;
    float x = (float)(to->x / 64.0);
    float y = (float)(to->y / 64.0 * ctx->y_flip);
    return emit_segment(SEG_LINETO, x, y, 0, 0, 0, 0);
}

static int dc_conicto(const FT_Vector* ctrl, const FT_Vector* to, void* user) {
    struct decompose_ctx* ctx = (struct decompose_ctx*)user;
    float cx = (float)(ctrl->x / 64.0);
    float cy = (float)(ctrl->y / 64.0 * ctx->y_flip);
    float tx = (float)(to->x / 64.0);
    float ty = (float)(to->y / 64.0 * ctx->y_flip);
    return emit_segment(SEG_QUADTO, cx, cy, tx, ty, 0, 0);
}

// Cubic Beziers come from OpenType-CFF faces (TrueType ones are quadratic).
// Passed on as cubics, as the JDK's getFTOutline does (freetypeScaler.c,
// moveTo/lineTo/conicTo/cubicTo into a GeneralPath).
static int dc_cubicto(const FT_Vector* c1, const FT_Vector* c2,
                       const FT_Vector* to, void* user) {
    struct decompose_ctx* ctx = (struct decompose_ctx*)user;
    return emit_segment(SEG_CUBICTO,
                        (float)(c1->x / 64.0), (float)(c1->y / 64.0 * ctx->y_flip),
                        (float)(c2->x / 64.0), (float)(c2->y / 64.0 * ctx->y_flip),
                        (float)(to->x / 64.0), (float)(to->y / 64.0 * ctx->y_flip));
}

static const FT_Outline_Funcs decompose_funcs = {
    dc_moveto, dc_lineto, dc_conicto, dc_cubicto, 0, 0
};

// ---- public API ----

// Ensure input_buf holds len bytes; return its address (or 0). On demand.
int ft_input_reserve(int len) {
    if (len < 0) return 0;
    size_t need = (size_t)len ? (size_t)len : 1;
    if (need > input_cap) { free(input_buf); input_buf = (unsigned char *)malloc(need); input_cap = input_buf ? need : 0; }
    return (int)(uintptr_t)input_buf;
}
int ft_output_buf(void)     { return (int)(uintptr_t)output_buf; }

// Initialise FT_Library on first call. Idempotent.
int ft_init(void) {
    if (library != NULL) return 0;
    if (FT_Init_FreeType(&library) != 0) return -1;
    // Match OpenJDK : setInterpreterVersion (freetypeScaler.c:278) forces the
    // TrueType bytecode interpreter to version 35 (classic, no v40 minimal
    // subpixel hinting). FreeType's own default is v40, which produces a
    // different HINTED outline (~Δ7/px on the circled-char 'C' spot). The
    // greyscale TEXT path uses FT_LOAD_NO_HINTING (interpreter never runs), so
    // this affects ONLY the hinted circled-char render - no regression on text.
    FT_UInt interpreter_version = TT_INTERPRETER_VERSION_35;
    FT_Property_Set(library, "truetype", "interpreter-version", &interpreter_version);
    return 0;
}

// Load the TTF bytes from input_buf into face slot `slot`. Returns 0 on
// success, negative on error. Releases any previously-loaded face in this
// slot. Caller copies TTF bytes via the merge bridge (memory.copy from m0
// to m1) before calling.
int ft_face_load(int slot, int ttf_len) {
    if (ft_init() != 0) return -1;
    if (slot < 0 || slot >= MAX_FACES) return -2;
    if (ttf_len < 0 || (size_t)ttf_len > input_cap) return -3;

    if (faces[slot] != NULL) {
        FT_Done_Face(faces[slot]);
        faces[slot] = NULL;
    }

    // FT_New_Memory_Face takes a pointer to the bytes ; we keep the buffer
    // around since FT references it (no copy). With one face loaded at a
    // time per slot AND a single shared input_buf, this would be wrong -
    // but we malloc-copy the bytes per slot below so input_buf can be
    // reused by the next ft_face_load.
    unsigned char* copy = (unsigned char*)malloc(ttf_len);
    if (!copy) return -4;
    memcpy(copy, input_buf, ttf_len);
    if (FT_New_Memory_Face(library, copy, ttf_len, 0, &faces[slot]) != 0) {
        free(copy);
        return -5;
    }
    // FT_New_Memory_Face's automatic charmap pick relies on the encoding
    // tag (face->charmap->encoding == FT_ENCODING_UNICODE) being filled by
    // sfnt's load_charmaps. With our minimal module list - no psnames,
    // no autofit - that auto-detection can leave charmap=NULL or with
    // FT_ENCODING_NONE on every subtable, in which case FT_Select_Charmap
    // refuses with "invalid charmap handle".
    //
    // Walk the raw subtables ourselves and pick by (platform_id,
    // encoding_id) the same priority FontMetricsEmbed used to use against
    // sfntly's CMapTable :
    //   1. (3, 10) Windows UCS-4 (format 12) - full Unicode incl SMP, what
    //      Noto Emoji needs at U+1F300+
    //   2. (0,  4) Unicode 4-byte
    //   3. (3,  1) Windows BMP (format 4)
    //   4. (0,  3) Unicode BMP
    {
        FT_Face f = faces[slot];
        FT_CharMap chosen = NULL;
        int wanted[][2] = {{3, 10}, {0, 4}, {3, 1}, {0, 3}};
        for (int w = 0; w < 4 && !chosen; w++) {
            for (int i = 0; i < f->num_charmaps; i++) {
                FT_CharMap cm = f->charmaps[i];
                if (cm->platform_id == wanted[w][0]
                        && cm->encoding_id == wanted[w][1]) {
                    chosen = cm; break;
                }
            }
        }
        if (chosen == NULL && f->num_charmaps > 0) chosen = f->charmaps[0];
        if (chosen != NULL) FT_Set_Charmap(f, chosen);
    }
    return 0;
}

// Set pixel size + identity transform on the FT face. Mirrors OpenJDK's
// freetypeScaler.c::setupFTContext call sequence exactly :
//   1. FT_Set_Transform(face, identity_matrix, NULL)
//   2. FT_Set_Char_Size(face, 0, ptsz_26_6, 72, 72)
//   3. FT_Activate_Size(face->size)
// Skipping (1) or (3) leaves a stale internal state in FT that causes
// outline coords to come back with a 0.25 px Y offset vs the JDK refs
// (caught empirically on 2026-05-03 - class-diagram-001 stereotype letters).
int ft_face_set_pixel_size(int slot, double size_in_pixels) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return -1;
    FT_Matrix identity = { 0x10000, 0, 0, 0x10000 };  // 1.0 in 16.16 fixed
    FT_Set_Transform(faces[slot], &identity, NULL);
    // FT_Set_Char_Size takes 26.6 fixed-point at a given DPI. Pass DPI=72
    // so that "char_size in 26.6" with 72 DPI maps 1:1 to pixels. TRUNCATE
    // (not round) to match OpenJDK freetypeScaler.c:527 createScalerContextNative
    // `context->ptsz = (int)(ptsz * 64)`. For scale=1 the size is integral so
    // round==trunc (calibrated corpus unaffected) ; under `scale N width` the
    // scaled size is fractional and the +0.5 diverged by 1/64 px from the JDK.
    FT_F26Dot6 size = (FT_F26Dot6)(size_in_pixels * 64.0);
    if (FT_Set_Char_Size(faces[slot], 0, size, 72, 72) != 0) return -2;
    if (FT_Activate_Size(faces[slot]->size) != 0) return -3;
    return 0;
}

// cmap lookup. Returns 0 for "no glyph" (codepoint not in font), like FT.
int ft_get_glyph_index(int slot, int codepoint) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return 0;
    return (int)FT_Get_Char_Index(faces[slot], (FT_ULong)codepoint);
}

// Linear (un-snapped) advance in 1/65536 px (16.16 fixed). Caller divides
// by 65536.0 to get pixels.
//
// We read `glyph->linearHoriAdvance` rather than `glyph->advance.x` :
// linearHoriAdvance is in 16.16 fixed pixels and is always the linearly
// scaled (no-hinting, no-rounding) value, even when the bytecode
// interpreter ran. advance.x, by contrast, is in 26.6 and may be rounded
// to an integer pixel - even with FT_LOAD_NO_HINTING - because the FT
// loader sometimes pixel-snaps the final advance metric independently of
// outline hinting. Using linearHoriAdvance matches what OpenJDK's
// FreetypeFontScaler does for FontStrike.getGlyphMetrics : JDK explicitly
// reads linearHoriAdvance to keep text-bounding-box layout linear with
// ppem (so the SVG width attribute scales smoothly across font sizes).
//
// Returning 16.16 directly (no >>10 shrink to 26.6) preserves the full
// 16-bit fractional precision FT computed - the ~0.0001 px diffs we saw
// against the JDK reference came from the 4-bit precision drop.
int ft_get_advance_16_16(int slot, int gid, double size_in_pixels) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return -1;
    if (ft_face_set_pixel_size(slot, size_in_pixels) != 0) return -2;
    if (FT_Load_Glyph(faces[slot], (FT_UInt)gid,
                       FT_LOAD_DEFAULT | FT_LOAD_NO_HINTING) != 0) return -3;
    return (int)faces[slot]->glyph->linearHoriAdvance;
}

// GRID-FITTED advance, 26.6 fixed. Mirrors the JDK's FileFontStrike
// .getGlyphAdvance with FRACTIONALMETRICS OFF (INT metrics): the scaler
// loads the glyph WITH hinting (freetypeScaler.c getGlyphMetricsNative,
// target = mono when AA off, normal/gray when AA on) and reports
// glyph->advance.x after grid-fitting. Reached by the ditaa engine
// (FontMeasurer measures with the default FRC = aa off / fm off; the
// renderer draws with aa on / fm off).
int ft_get_hinted_advance_26_6(int slot, int gid, double size_in_pixels, int mono) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return -1;
    if (ft_face_set_pixel_size(slot, size_in_pixels) != 0) return -2;
    if (FT_Load_Glyph(faces[slot], (FT_UInt)gid,
                       FT_LOAD_DEFAULT | (mono ? FT_LOAD_TARGET_MONO
                                               : FT_LOAD_TARGET_NORMAL)) != 0) return -3;
    return (int)faces[slot]->glyph->advance.x;
}

// Combined cmap + linear advance. Returns 16.16 fixed.
int ft_get_codepoint_advance_16_16(int slot, int codepoint, double size_in_pixels) {
    int gid = ft_get_glyph_index(slot, codepoint);
    return ft_get_advance_16_16(slot, gid, size_in_pixels);
}

// Batched advance for a string of codepoints written into input_buf as
// little-endian int32. Sums linear (unhinted) advances + UNFITTED kerning
// between consecutive glyphs, all at the requested ppem.
//
// Kerning comes back from FT in 26.6 - we shift left 10 to put it in 16.16
// before adding to the running total, so the final sum is fully 16.16.
// Returns 16.16 fixed pixels (caller divides by 65536.0 to get pixels).
int ft_string_advance_16_16(int slot, int n_codepoints, double size_in_pixels) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return -1;
    if (n_codepoints <= 0) return 0;
    if ((size_t)n_codepoints * 4 > input_cap) return -2;
    if (ft_face_set_pixel_size(slot, size_in_pixels) != 0) return -3;

    int total_16_16 = 0;
    int prev_gid = -1;
    int has_kerning = FT_HAS_KERNING(faces[slot]);
    const int32_t* cps = (const int32_t*)input_buf;
    for (int i = 0; i < n_codepoints; i++) {
        int gid = (int)FT_Get_Char_Index(faces[slot], (FT_ULong)cps[i]);
        if (FT_Load_Glyph(faces[slot], (FT_UInt)gid,
                           FT_LOAD_DEFAULT | FT_LOAD_NO_HINTING) != 0)
            return -4;
        if (prev_gid >= 0 && has_kerning && gid > 0 && prev_gid > 0) {
            FT_Vector delta;
            if (FT_Get_Kerning(faces[slot], (FT_UInt)prev_gid, (FT_UInt)gid,
                                FT_KERNING_UNFITTED, &delta) == 0) {
                total_16_16 += (int)(delta.x << 10);   // 26.6 → 16.16
            }
        }
        total_16_16 += (int)faces[slot]->glyph->linearHoriAdvance;
        prev_gid = gid;
    }
    return total_16_16;
}

// Pair kerning between gid1 → gid2 in 26.6. Uses FT_KERNING_UNFITTED
// (= UNSCALED + UNFITTED, i.e. kern table or GPOS pos). Returns 0 if the
// font has no pair (FT semantic, no error indication needed).
int ft_get_kerning_26_6(int slot, int gid1, int gid2) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return 0;
    if (!FT_HAS_KERNING(faces[slot])) return 0;
    FT_Vector delta;
    if (FT_Get_Kerning(faces[slot], (FT_UInt)gid1, (FT_UInt)gid2,
                        FT_KERNING_UNFITTED, &delta) != 0) return 0;
    return (int)delta.x;
}

int ft_face_units_per_em(int slot) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return 0;
    return faces[slot]->units_per_EM;
}

int ft_face_ascender(int slot) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return 0;
    return faces[slot]->ascender;
}

int ft_face_descender(int slot) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return 0;
    return faces[slot]->descender;
}

// Diagnostic : pack a few charmap-state ints so we can see why
// FT_Get_Char_Index returns 0 from the Java side.
//   index 0 : num_charmaps
//   index 1 : 1 if face->charmap != NULL, else 0
//   index 2 : current charmap's platform_id (or -1)
//   index 3 : current charmap's encoding_id (or -1)
int ft_face_diag(int slot, int index) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return -100;
    FT_Face f = faces[slot];
    switch (index) {
        case 0: return f->num_charmaps;
        case 1: return f->charmap != NULL ? 1 : 0;
        case 2: return f->charmap != NULL ? f->charmap->platform_id : -1;
        case 3: return f->charmap != NULL ? f->charmap->encoding_id : -1;
        case 4: return (int)(f->face_flags & 0xffff);
        default: return -200;
    }
}

// Render the glyph into an antialiased greyscale bitmap (FT_RENDER_MODE_NORMAL,
// same as JDK's `Graphics2D.drawString` does internally via libfreetype).
// Used by UnusedSpace's Chebyshev-1-center search - without a real raster
// the polyline scanline approximation drifted from JDK's 8-bit AA pixel
// coverage by sub-pixel amounts, leaving a constant 0.25 px Y offset on
// stereotype letter paths.
//
// Output layout (packed into output_buf) :
//   - bytes  0..3  : int32 bitmap_left   (x offset from glyph origin to bitmap left)
//   - bytes  4..7  : int32 bitmap_top    (y offset from glyph origin UP to bitmap top)
//   - bytes  8..11 : int32 width
//   - bytes 12..15 : int32 height
//   - bytes 16..   : grayscale pixels, row-major, 1 byte per pixel (0=blank, 255=opaque)
//
// Returns total bytes written into output_buf (header + pixels), or
// negative on error.
int ft_render_glyph_bitmap(int slot, int gid, double size_in_pixels) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return -1;
    if (ft_face_set_pixel_size(slot, size_in_pixels) != 0) return -2;
    // Match JDK's Graphics2D.drawString default flags : the rendering
    // hint pipeline ends up with TEXT_AA_DEFAULT (= ON on Linux, smooth
    // greyscale AA) and TEXT_FM_DEFAULT (= OFF, integer metrics). In
    // freetypeScaler.c::getGlyphImageNativeInternal that maps to
    // FT_LOAD_DEFAULT (hinting on) plus FT_LOAD_TARGET_NORMAL - same
    // flags we pass here.
    // Match JDK Graphics2D drawing into a BufferedImage TYPE_INT_RGB :
    // empirically the default rendering hints resolve to TEXT_AA_OFF
    // (no LCD subpixel layout for offscreen images) + FM_OFF, which in
    // freetypeScaler.c::getGlyphImageNativeInternal maps to FT_LOAD_DEFAULT
    // + FT_LOAD_TARGET_MONO + FT_RENDER_MODE_MONO. Output is a 1-bpp
    // bitmap with pixels either 0 (off) or 1 (on). We unpack to one byte
    // per pixel here so the Java side stays simple.
    if (FT_Load_Glyph(faces[slot], (FT_UInt)gid,
                       FT_LOAD_DEFAULT | FT_LOAD_TARGET_MONO) != 0) return -3;
    FT_GlyphSlot g = faces[slot]->glyph;
    if (FT_Render_Glyph(g, FT_RENDER_MODE_MONO) != 0) return -4;

    int w = (int)g->bitmap.width;
    int h = (int)g->bitmap.rows;
    int pitch = g->bitmap.pitch;            // signed: negative = bitmap stored bottom-up
    int abs_pitch = pitch < 0 ? -pitch : pitch;
    int header_bytes = 16;
    int pixel_bytes = w * h;
    if (output_reserve((size_t)(header_bytes + pixel_bytes)) != 0) return -5;

    int32_t hdr[4] = { g->bitmap_left, g->bitmap_top, w, h };
    memcpy(output_buf, hdr, header_bytes);

    // Mono bitmap : 1 bit per pixel, packed MSB-first into bytes.
    // Unpack to one byte per pixel (0 = off, 255 = on) so the Java side
    // keeps the same `pixel != 0` test it uses for greyscale.
    unsigned char* dst = output_buf + header_bytes;
    for (int y = 0; y < h; y++) {
        const unsigned char* src_row = pitch >= 0
            ? g->bitmap.buffer + y * abs_pitch
            : g->bitmap.buffer + (h - 1 - y) * abs_pitch;
        for (int x = 0; x < w; x++) {
            dst[y * w + x] = (src_row[x >> 3] & (0x80 >> (x & 7))) ? 255 : 0;
        }
    }
    return header_bytes + pixel_bytes;
}

// Render the glyph into an antialiased 8-bpp GREYSCALE bitmap, HINTED -
// byte-for-byte the same pipeline OpenJDK's Graphics2D.drawString uses when
// it rasterizes text into a BufferedImage with TEXT_ANTIALIAS_ON (the default
// on Linux, where sun.font goes through libfreetype's `smooth` renderer).
//
// JDK reference (freetypeScaler.c::getGlyphImageNativeInternal, OpenJDK 25
// jdk-25.0.5-ga) : the greyscale-AA path's load flags depend on aaType + fmType,
// which PlantUML's DriverTextG2d.printSingleText pins to TEXT_AA_ON +
// TEXT_FM_ON (it explicitly does setRenderingHint(KEY_TEXT_ANTIALIASING,
// VALUE_TEXT_ANTIALIAS_ON) AND setRenderingHint(KEY_FRACTIONALMETRICS,
// VALUE_FRACTIONALMETRICS_ON) right before drawString). With BOTH on,
// getGlyphImageNativeInternal builds renderFlags as :
//   FT_LOAD_DEFAULT
//   | FT_LOAD_NO_HINTING   (line 974-976 : "When using Fractional metrics
//                          and greyscale antialiasing, disable hinting so
//                          that the glyph shapes are constant as size
//                          increases" - the TT bytecode interpreter does NOT
//                          run, so the outline is NOT snapped to the pixel grid)
//   | FT_LOAD_NO_BITMAP    (line 978-980 : useSbits is 0 because aa==TEXT_AA_ON
//                          forces the embedded-bitmap guard at line 575 off)
//   | FT_LOAD_TARGET_NORMAL (line 988-998 : aa==TEXT_AA_ON → TARGET_NORMAL)
// then renders with
//   FT_RENDER_MODE_NORMAL  (FT_LOAD_TARGET_MODE(TARGET_NORMAL), line 1025)
//
// CRITICAL : the earlier flags here were FT_LOAD_DEFAULT | FT_LOAD_TARGET_NORMAL
// (hinting ON). That ran the bytecode interpreter, snapping each stem/baseline
// to the pixel grid BEFORE the smooth rasterizer computed AA coverage - so our
// 0..255 coverage values diverged from the CLI's by several levels per pixel
// (the dominant PNG text residual). Adding FT_LOAD_NO_HINTING | FT_LOAD_NO_BITMAP
// makes the rasterized outline IDENTICAL to the JDK's, so the AA coverage matches
// byte-for-byte. This is the same insight as getFTOutline (NO_HINTING|NO_BITMAP).
// The DPI / ppem come from ft_face_set_pixel_size (FT_Set_Char_Size at 72 DPI
// + identity transform + FT_Activate_Size - the exact setupFTContext sequence),
// matching the JDK's device-scale-1.0 text path (PlantUML PNG default scale).
//
// This differs from ft_render_glyph_bitmap (MONO, 1-bpp, used by the circled-
// char Chebyshev path) only in the load target + render mode + the fact that
// the source bitmap is already one byte per pixel (FT gives 0..255 coverage),
// so no bit-unpacking is needed - we just copy each row honouring `pitch`.
//
// Output layout (packed into output_buf), identical header to the mono variant
// so the Java blit can share the readInt() header parse :
//   - bytes  0..3  : int32 bitmap_left   (x offset glyph origin → bitmap left)
//   - bytes  4..7  : int32 bitmap_top    (y offset glyph origin UP → bitmap top)
//   - bytes  8..11 : int32 width
//   - bytes 12..15 : int32 height
//   - bytes 16..   : greyscale coverage, row-major, 1 byte/pixel (0..255)
//
// Returns total bytes written (header + pixels), or negative on error.
int ft_render_glyph_gray(int slot, int gid, double size_in_pixels) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return -1;
    if (ft_face_set_pixel_size(slot, size_in_pixels) != 0) return -2;
    // FT_LOAD_NO_HINTING | FT_LOAD_NO_BITMAP : exactly the flags OpenJDK's
    // getGlyphImageNativeInternal builds for the TEXT_AA_ON + TEXT_FM_ON path
    // (PlantUML's DriverTextG2d). Hinting OFF → outline NOT pixel-snapped →
    // AA coverage matches the CLI byte-for-byte.
    if (FT_Load_Glyph(faces[slot], (FT_UInt)gid,
                       FT_LOAD_DEFAULT | FT_LOAD_NO_HINTING | FT_LOAD_NO_BITMAP
                       | FT_LOAD_TARGET_NORMAL) != 0) return -3;
    FT_GlyphSlot g = faces[slot]->glyph;
    ft_gray_extra_reset();
    if (FT_Render_Glyph(g, FT_RENDER_MODE_NORMAL) != 0) return -4;
    // After NORMAL rendering pixel_mode is FT_PIXEL_MODE_GRAY (256 levels).
    if (g->bitmap.pixel_mode != FT_PIXEL_MODE_GRAY) return -6;

    int w = (int)g->bitmap.width;
    int h = (int)g->bitmap.rows;
    int pitch = g->bitmap.pitch;            // signed: <0 = stored bottom-up
    int abs_pitch = pitch < 0 ? -pitch : pitch;
    int header_bytes = 16;
    int pixel_bytes = w * h;
    if (output_reserve((size_t)(header_bytes + pixel_bytes)) != 0) return -5;

    int32_t hdr[4] = { g->bitmap_left, g->bitmap_top, w, h };
    memcpy(output_buf, hdr, header_bytes);

    // 8-bpp gray : one byte per pixel already, just honour pitch + top-up order.
    unsigned char* dst = output_buf + header_bytes;
    for (int y = 0; y < h; y++) {
        const unsigned char* src_row = pitch >= 0
            ? g->bitmap.buffer + y * abs_pitch
            : g->bitmap.buffer + (h - 1 - y) * abs_pitch;
        memcpy(dst + y * w, src_row, w);
    }
    return header_bytes + pixel_bytes;
}

// Render the glyph into an antialiased greyscale bitmap WITH TT bytecode
// hinting (FT_LOAD_DEFAULT | FT_LOAD_NO_BITMAP | FT_LOAD_TARGET_NORMAL, i.e.
// NO FT_LOAD_NO_HINTING). This reproduces OpenJDK's greyscale-AA path for
// TEXT_AA_ON + TEXT_FM_OFF (Integer text metrics) : getGlyphImageNativeInternal
// only adds FT_LOAD_NO_HINTING when fmType is FRACTIONAL ; with INTEGER metrics
// the TT bytecode interpreter runs, snapping each stem/baseline to the pixel
// grid before the smooth rasterizer computes coverage. PlantUML hits this for
// the FIRST UCenteredCharacter spot drawn (DriverCenteredCharacterG2d sets no
// text hints, so the still-default KEY_FRACTIONALMETRICS=Integer is in effect
// until DriverTextG2d later pins it to ON). Output layout identical to the
// non-hinted variant. Returns total bytes written, or negative on error.
int ft_render_glyph_gray_hinted(int slot, int gid, double size_in_pixels,
                                int frac_x_26_6, int frac_y_26_6) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return -1;
    if (ft_face_set_pixel_size(slot, size_in_pixels) != 0) return -2;
    // OpenJDK's FreetypeFontScaler positions the glyph at the SUBPIXEL phase of
    // the pen before running the TT bytecode hinter : it sets a translation
    // delta = fractional part of the device pen (in 26.6) via FT_Set_Transform,
    // so the hinted outline is grid-fit relative to that phase. We reproduce it
    // here (the identity matrix was set by ft_face_set_pixel_size ; we add the
    // delta). Without it the hinted glyph snaps to phase 0 → ~1 px horizontal
    // shift vs the CLI. delta y is negated : FT y is up, device y is down.
    FT_Matrix identity = { 0x10000, 0, 0, 0x10000 };
    FT_Vector delta = { (FT_Pos)frac_x_26_6, (FT_Pos)(-frac_y_26_6) };
    FT_Set_Transform(faces[slot], &identity, &delta);
    // FT_LOAD_DEFAULT (hinting ON) | FT_LOAD_NO_BITMAP | FT_LOAD_TARGET_NORMAL :
    // exactly the flags OpenJDK builds for TEXT_AA_ON + INTEGER metrics.
    if (FT_Load_Glyph(faces[slot], (FT_UInt)gid,
                       FT_LOAD_DEFAULT | FT_LOAD_NO_BITMAP
                       | FT_LOAD_TARGET_NORMAL) != 0) return -3;
    FT_GlyphSlot g = faces[slot]->glyph;
    ft_gray_extra_reset();
    if (FT_Render_Glyph(g, FT_RENDER_MODE_NORMAL) != 0) return -4;
    if (g->bitmap.pixel_mode != FT_PIXEL_MODE_GRAY) return -6;

    int w = (int)g->bitmap.width;
    int h = (int)g->bitmap.rows;
    int pitch = g->bitmap.pitch;
    int abs_pitch = pitch < 0 ? -pitch : pitch;
    int header_bytes = 16;
    int pixel_bytes = w * h;
    if (output_reserve((size_t)(header_bytes + pixel_bytes)) != 0) return -5;

    int32_t hdr[4] = { g->bitmap_left, g->bitmap_top, w, h };
    memcpy(output_buf, hdr, header_bytes);

    unsigned char* dst = output_buf + header_bytes;
    for (int y = 0; y < h; y++) {
        const unsigned char* src_row = pitch >= 0
            ? g->bitmap.buffer + y * abs_pitch
            : g->bitmap.buffer + (h - 1 - y) * abs_pitch;
        memcpy(dst + y * w, src_row, w);
    }
    return header_bytes + pixel_bytes;
}

// Render a glyph under a FULL 2x2 transform (rotated text), reproducing
// OpenJDK's FreetypeFontScaler for TEXT_AA_ON + TEXT_FM_ON verbatim
// (jdk25u freetypeScaler.c) :
//   createScalerContextNative : ptsz = hypot(dmat[2], dmat[3]) ;
//     transform = FloatToFTFixed((float)(dmat[i]/ptsz)) with yx/xy NEGATED
//     (device Y down vs FT Y up) -- the caller passes those four F16.16 ;
//   setupFTContext : FT_Set_Transform(matrix, NULL) THEN
//     FT_Set_Char_Size(0, ptsz*64, 72, 72) (this exact order) ;
//   getGlyphImageNativeInternal : FT_LOAD_DEFAULT | FT_LOAD_NO_HINTING
//     (AA_ON+FM_ON) | FT_LOAD_NO_BITMAP | FT_LOAD_TARGET_NORMAL, render NORMAL.
// Output header = 20 bytes { bitmap_left, bitmap_top, w, h,
// linearHoriAdvance(16.16) } + grey coverage rows. The advance components the
// caller derives JDK-verbatim: advX = advh*xx, advY = -advh*yx (both 16.16).
int ft_render_glyph_gray_tx(int slot, int gid, int ptsz_26_6,
                            int xx, int xy, int yx, int yy) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return -1;
    FT_Matrix m = { (FT_Fixed)xx, (FT_Fixed)xy, (FT_Fixed)yx, (FT_Fixed)yy };
    FT_Set_Transform(faces[slot], &m, NULL);
    if (FT_Set_Char_Size(faces[slot], 0, (FT_F26Dot6)ptsz_26_6, 72, 72) != 0)
        return -2;
    if (FT_Load_Glyph(faces[slot], (FT_UInt)gid,
                       FT_LOAD_DEFAULT | FT_LOAD_NO_HINTING | FT_LOAD_NO_BITMAP
                       | FT_LOAD_TARGET_NORMAL) != 0) return -3;
    FT_GlyphSlot g = faces[slot]->glyph;
    long linear_adv = (long)g->linearHoriAdvance;   // 16.16, BEFORE render
    ft_gray_extra_reset();
    if (FT_Render_Glyph(g, FT_RENDER_MODE_NORMAL) != 0) return -4;
    if (g->bitmap.pixel_mode != FT_PIXEL_MODE_GRAY) return -6;

    int w = (int)g->bitmap.width;
    int h = (int)g->bitmap.rows;
    int pitch = g->bitmap.pitch;
    int abs_pitch = pitch < 0 ? -pitch : pitch;
    int header_bytes = 20;
    int pixel_bytes = w * h;
    if (output_reserve((size_t)(header_bytes + pixel_bytes)) != 0) return -5;

    int32_t hdr[5] = { g->bitmap_left, g->bitmap_top, w, h, (int32_t)linear_adv };
    memcpy(output_buf, hdr, header_bytes);

    unsigned char* dst = output_buf + header_bytes;
    for (int y = 0; y < h; y++) {
        const unsigned char* src_row = pitch >= 0
            ? g->bitmap.buffer + y * abs_pitch
            : g->bitmap.buffer + (h - 1 - y) * abs_pitch;
        memcpy(dst + y * w, src_row, w);
    }
    return header_bytes + pixel_bytes;
}

// Load glyph + decompose the outline into output_buf as a packed list of
// (int32 type, 6 float coords) segments (SEGMENT_BYTES each). Y is flipped to SVG space (Y down). Returns the number
// of segments written, or negative on error.
int ft_load_glyph_outline(int slot, int gid, double size_in_pixels) {
    if (slot < 0 || slot >= MAX_FACES || faces[slot] == NULL) return -1;
    if (ft_face_set_pixel_size(slot, size_in_pixels) != 0) return -2;
    // Match JDK's getFTOutline (freetypeScaler.c:1233) which uses
    // FT_LOAD_NO_HINTING | FT_LOAD_NO_BITMAP for outline retrieval -
    // so coords come back linearly scaled, no pixel snap. Our previous
    // FT_LOAD_DEFAULT here ran the bytecode interpreter and produced
    // hinted outlines that didn't match the JDK refs (~0.25 px Y drift
    // on the ~145 entries in the great-divergence "fewPixel_geom" bucket).
    if (FT_Load_Glyph(faces[slot], (FT_UInt)gid,
                       FT_LOAD_NO_HINTING | FT_LOAD_NO_BITMAP) != 0) return -3;
    if (faces[slot]->glyph->format != FT_GLYPH_FORMAT_OUTLINE) return -4;

    output_len = 0;
    segment_count = 0;
    has_open_contour = 0;
    struct decompose_ctx ctx = { -1.0 };  // Y-flip into SVG space

    FT_Outline_Funcs funcs = decompose_funcs;
    if (FT_Outline_Decompose(&faces[slot]->glyph->outline, &funcs, &ctx) != 0)
        return -5;

    if (has_open_contour) emit_segment(SEG_CLOSE, 0, 0, 0, 0, 0, 0);
    return segment_count;
}
