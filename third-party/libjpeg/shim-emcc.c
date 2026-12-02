/* PROVENANCE: our own code (emcc bridge/shim for the vendored library). Category: GLUE.
 *
 * JPEG decode backed by the JDK'S OWN libjpeg (OpenJDK jdk-25.0.2-ga tree
 * src/java.desktop/share/native/libjavajpeg = IJG jpeg-6b + Sun patches,
 * fetched sha-pinned by fetch-jdk-jpeg.sh). The CLI decodes <img:*.jpg> and
 * in-class JPEGs (rip) through javax.imageio, whose native plugin is THIS
 * code: same sources + same settings => BIT-IDENTICAL pixels, the same play
 * as third-party/zlib (deflate from the OpenJDK tree). Other decoders
 * (stb_image for instance) round a few levels away from ImageIO on every
 * photo.
 *
 * Settings mirroring the ImageIO decode path for a baseline/progressive
 * JFIF: defaults everywhere (dct_method=JDCT_ISLOW, do_fancy_upsampling=TRUE)
 * and out_color_space=JCS_RGB (what the Java reader requests for YCbCr/RGB
 * and grayscale sources when targeting an RGB raster).
 *
 * setjmp/longjmp: unavailable under wasmi (no native EH), so the IJG
 * error_exit cannot unwind. jpeg_prevalidate (prevalidate.h) makes it
 * UNREACHABLE: every structural ERREXIT condition is checked up front and
 * malformed input returns -1 cleanly; inside entropy data IJG only warns
 * and recovers. The trap below is a backstop assert, not a reachable path
 * (spec audit in prevalidate.h, exercised by vectors-main.c).
 */
#include <stdarg.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

/* Sun's tree routes its error-string formatting through jio_snprintf
 * (defined in the JDK's libjava, not in libjavajpeg): plain vsnprintf. */
int jio_snprintf(char *str, size_t count, const char *fmt, ...) {
    va_list args;
    va_start(args, fmt);
    int r = vsnprintf(str, count, fmt, args);
    va_end(args);
    return r;
}

#include "src/jdk/jinclude.h"
#include "src/jdk/jpeglib.h"
#include "src/jdk/jerror.h"

#include <stdlib.h>

// Buffers allocated ON DEMAND (not static BSS): a document that never decodes
// a JPEG keeps libjpeg at its tiny INITIAL_MEMORY instead of reserving 16 MiB
// up front. malloc IS available (libjpeg uses it internally). Input is sized
// to the compressed stream; output is sized to 8 + width*height*4 once the
// dimensions are known.
static uint8_t *g_in;   static size_t g_in_cap;
static uint8_t *g_out;  static size_t g_out_cap;

// Ensure the input buffer holds len bytes; return its address (or 0).
int jpeg_input_reserve(int len) {
    if (len < 0) return 0;
    size_t need = (size_t)len ? (size_t)len : 1;
    if (need > g_in_cap) { free(g_in); g_in = (uint8_t *)malloc(need); g_in_cap = g_in ? need : 0; }
    return (int)(uintptr_t)g_in;
}
// Address of the packed [w][h][RGBA] output (valid after jpeg_decode).
int jpeg_output_ptr(void) { return (int)(uintptr_t)g_out; }

/* --- error manager: no longjmp available => trap on decode error --------- */
#ifdef PV_NATIVE_TEST
void pv_test_error_exit(j_common_ptr cinfo);   /* vectors-main.c: longjmp */
#endif
static void shim_error_exit(j_common_ptr cinfo) {
#ifdef PV_NATIVE_TEST
    pv_test_error_exit(cinfo);
#else
    (void)cinfo;
    __builtin_trap();
#endif
}
static void shim_emit_message(j_common_ptr cinfo, int msg_level) {
    (void)cinfo; (void)msg_level;   /* silence warnings entirely */
}

/* --- memory source manager (jpeg-6b predates jpeg_mem_src) --------------- */
static void src_init(j_decompress_ptr cinfo) { (void)cinfo; }
static boolean src_fill(j_decompress_ptr cinfo) {
    /* Input is fully in memory: running dry means truncated data. The IJG
     * convention is to fake an EOI so the decoder terminates. */
    static const JOCTET eoi[2] = { 0xFF, JPEG_EOI };
    cinfo->src->next_input_byte = eoi;
    cinfo->src->bytes_in_buffer = 2;
    return TRUE;
}
static void src_skip(j_decompress_ptr cinfo, long num_bytes) {
    if (num_bytes <= 0) return;
    if ((size_t)num_bytes > cinfo->src->bytes_in_buffer) {
        cinfo->src->bytes_in_buffer = 0;
        src_fill(cinfo);
        return;
    }
    cinfo->src->next_input_byte += num_bytes;
    cinfo->src->bytes_in_buffer -= (size_t)num_bytes;
}
static void src_term(j_decompress_ptr cinfo) { (void)cinfo; }

#include "prevalidate.h"

#ifdef PV_NATIVE_TEST
int pv_skip_prevalidate = 0;   /* vectors-main.c: measure over-strictness */
#define PV_ACCEPTS(buf, len) (pv_skip_prevalidate || jpeg_prevalidate(buf, len))
#else
#define PV_ACCEPTS(buf, len) jpeg_prevalidate(buf, len)
#endif

/* Decode g_in[0..in_len) ; g_out = [w u32LE][h u32LE][RGBA...].
 * Returns payload length, -1 on reject (malformed structure), -2 if the
 * output would not fit. */
int jpeg_decode(int in_len) {
    if (in_len <= 0 || g_in == 0) return -1;
    if (!PV_ACCEPTS(g_in, in_len)) return -1;

    struct jpeg_decompress_struct cinfo;
    struct jpeg_error_mgr jerr;
    struct jpeg_source_mgr src;

    cinfo.err = jpeg_std_error(&jerr);
    jerr.error_exit = shim_error_exit;
    jerr.emit_message = shim_emit_message;
    jpeg_create_decompress(&cinfo);

    src.init_source = src_init;
    src.fill_input_buffer = src_fill;
    src.skip_input_data = src_skip;
    src.resync_to_restart = jpeg_resync_to_restart;
    src.term_source = src_term;
    src.next_input_byte = (const JOCTET *)g_in;
    src.bytes_in_buffer = (size_t)in_len;
    cinfo.src = &src;

    (void)jpeg_read_header(&cinfo, TRUE);
    cinfo.out_color_space = JCS_RGB;
    (void)jpeg_start_decompress(&cinfo);

    const int width = (int)cinfo.output_width;
    const int height = (int)cinfo.output_height;
    const long payload = (long)width * height * 4;
    if (payload <= 0) {
        jpeg_destroy_decompress(&cinfo);
        return -2;
    }
    if ((size_t)(8 + payload) > g_out_cap) {
        free(g_out); g_out = (uint8_t *)malloc((size_t)(8 + payload));
        if (g_out == 0) { g_out_cap = 0; jpeg_destroy_decompress(&cinfo); return -2; }
        g_out_cap = (size_t)(8 + payload);
    }

    g_out[0] = (uint8_t)(width         & 0xff);
    g_out[1] = (uint8_t)((width  >> 8)  & 0xff);
    g_out[2] = (uint8_t)((width  >> 16) & 0xff);
    g_out[3] = (uint8_t)((width  >> 24) & 0xff);
    g_out[4] = (uint8_t)(height        & 0xff);
    g_out[5] = (uint8_t)((height >> 8)  & 0xff);
    g_out[6] = (uint8_t)((height >> 16) & 0xff);
    g_out[7] = (uint8_t)((height >> 24) & 0xff);

    JSAMPARRAY row = (*cinfo.mem->alloc_sarray)((j_common_ptr)&cinfo, JPOOL_IMAGE,
            (JDIMENSION)(width * 3), 1);
    uint8_t *out = g_out + 8;
    while (cinfo.output_scanline < cinfo.output_height) {
        (void)jpeg_read_scanlines(&cinfo, row, 1);
        const JSAMPLE *px = row[0];
        for (int x = 0; x < width; x++) {
            *out++ = px[3 * x];         /* R */
            *out++ = px[3 * x + 1];     /* G */
            *out++ = px[3 * x + 2];     /* B */
            *out++ = 0xFF;              /* A (opaque: the CLI decodes JPEG to
                                           an alpha-less raster) */
        }
    }
    (void)jpeg_finish_decompress(&cinfo);
    jpeg_destroy_decompress(&cinfo);
    return (int)(8 + payload);
}
