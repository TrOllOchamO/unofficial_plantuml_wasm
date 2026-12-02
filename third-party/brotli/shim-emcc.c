/* PROVENANCE: our own code (emcc bridge/shim for the vendored library). Category: GLUE. */
// Minimal brotli DECODER (google/brotli v1.1.0) wrapper compiled to
// STANDALONE_WASM. Output: ./brotli-emcc.wasm - merged by PostprocessDriver.java and
// driven cross-memory by build-tools/WatSurgery.java (bridges brotli_in /
// brotli_out), called from the Java side via BrotliBridge.
//
// WHY: the PlantUML stdlib's .spm are brotli-compressed. Upstream
// decompresses them at runtime through the PURE-JAVA org.brotli port
// (BrotliInputStream), which FAILS under TeaVM-WASI ("Brotli stream decoding
// failed", 64-bit arith bug). So we compile the OFFICIAL C brotli decoder to
// wasm and decode at runtime -> we embed the COMPRESSED stdlib (~8.5 MB)
// instead of the decompressed one (~226 MB).
//
// Buffers are ALLOCATED ON DEMAND (not static .bss): a module that never
// decompresses a large .spm keeps brotli at its tiny INITIAL_MEMORY instead
// of reserving ~100 MB up front. The input buffer is sized to the compressed
// stream; the output buffer grows by doubling as the decoder fills it. wasm
// memory never shrinks, so after a big stdlib decompression brotli stays
// large for the instance lifetime - but a document that only decompresses
// fonts (a few MB) never pays the stdlib cost.
//
// Protocol: the Java side calls brotli_input_reserve(len) to get the input
// address, copies the brotli bytes there via the memory.copy bridge, calls
// brotli_decode(len), then reads back brotli_output_len() bytes at
// brotli_output_ptr().

#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>
#include "include/brotli/decode.h"

static uint8_t *g_in;        static size_t g_in_cap;
static uint8_t *g_out;       static size_t g_out_cap, g_out_len;

static int last_result = 0;
static int last_error = 0;
int brotli_last_result(void) { return last_result; }
int brotli_last_error(void)  { return last_error; }

// Ensure the input buffer holds at least len bytes; return its address (or 0).
int brotli_input_reserve(int len) {
    if (len < 0) return 0;
    size_t need = (size_t)len ? (size_t)len : 1;
    if (need > g_in_cap) {
        free(g_in);
        g_in = (uint8_t *)malloc(need);
        g_in_cap = g_in ? need : 0;
    }
    return (int)(uintptr_t)g_in;
}

int brotli_output_ptr(void) { return (int)(uintptr_t)g_out; }
int brotli_output_len(void) { return (int)g_out_len; }

// Decompresses g_in[0..in_len) into the on-demand output buffer. Returns the
// decompressed size (also readable via brotli_output_len; the bytes live at
// brotli_output_ptr), or a negative code:
//   -1: invalid in_len / no input reserved
//   -2: brotli decode failure (result != SUCCESS)
//   -3: cannot create the decoder instance
//   -4: out-of-memory growing a buffer
//
// STREAMING API (not one-shot BrotliDecoderDecompress) so we can enable
// BROTLI_DECODER_PARAM_LARGE_WINDOW: some big stdlib .spm (aws/sprite,
// awslib20/*, ibm/...) are "large window" brotli (window > 22 bits), which the
// default decoder REFUSES. The output buffer doubles on NEEDS_MORE_OUTPUT.
int brotli_decode(int in_len) {
    if (in_len < 0 || g_in == 0) return -1;
    BrotliDecoderState* s = BrotliDecoderCreateInstance(0, 0, 0);
    if (s == 0) return -3;
    BrotliDecoderSetParameter(s, BROTLI_DECODER_PARAM_LARGE_WINDOW, 1u);

    if (g_out_cap == 0) {
        g_out_cap = 1u << 20;                    /* 1 MiB, grows by doubling */
        g_out = (uint8_t *)malloc(g_out_cap);
        if (g_out == 0) { g_out_cap = 0; BrotliDecoderDestroyInstance(s); return -4; }
    }

    size_t avail_in = (size_t)in_len;
    const uint8_t* next_in = g_in;
    size_t produced = 0;
    BrotliDecoderResult r;
    for (;;) {
        size_t avail_out = g_out_cap - produced;
        uint8_t* next_out = g_out + produced;
        r = BrotliDecoderDecompressStream(s, &avail_in, &next_in,
                                          &avail_out, &next_out, 0);
        produced = (size_t)(next_out - g_out);
        if (r == BROTLI_DECODER_RESULT_NEEDS_MORE_OUTPUT) {
            size_t nc = g_out_cap * 2;
            uint8_t* ng = (uint8_t *)realloc(g_out, nc);
            if (ng == 0) { BrotliDecoderDestroyInstance(s); return -4; }
            g_out = ng; g_out_cap = nc;
            continue;
        }
        if (r == BROTLI_DECODER_RESULT_NEEDS_MORE_INPUT && avail_in > 0) continue;
        break;
    }

    last_result = (int)r;
    last_error = (int)BrotliDecoderGetErrorCode(s);
    BrotliDecoderDestroyInstance(s);
    if (r != BROTLI_DECODER_RESULT_SUCCESS) return -2;
    g_out_len = produced;
    return (int)produced;
}
