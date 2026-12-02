/* PROVENANCE: our own code (emcc bridge/shim for the vendored library). Category: GLUE. */
// Minimal zlib 1.3.1 (OpenJDK 25 sources) deflate wrapper compiled to
// STANDALONE_WASM. Output: ./zlib-emcc.wasm - merged by PostprocessDriver.java and
// driven cross-memory by build-tools/inject_bridges.py (bridges zlib_in /
// zlib_out), called from the Java side via ZlibBridge.
//
// WHY this module exists (PNG jalon 8) :
//   The CLI `-tpng` encodes the IDAT with java.util.zip.Deflater, which under
//   the Temurin OpenJDK 25.0.2 JDK is the BUNDLED NATIVE zlib 1.3.1
//   (lib/libzip.so : "deflate 1.3.1 Copyright 1995-2024"). TeaVM-WASI ports
//   java.util.zip.Deflater onto JZlib (com.jcraft.jzlib 1.1.3), a port of an
//   OLDER zlib whose deflate block-splitting / lazy-match heuristics DIVERGE
//   from zlib 1.3.1 on larger streams (proven: sequence-diagram-068 truecolor,
//   inflated 534 KB → JDK Deflater(7) reproduces the ref IDAT byte-for-byte
//   (24167 B), JZlib(7) does NOT (24248 B, first diff @ byte 4)).
//
//   To make our IDAT byte-identical to the CLI we must produce EXACTLY the
//   same deflate stream as the JDK's zlib. So we compile the SAME zlib version
//   (1.3.1, sources lifted verbatim from OpenJDK jdk-25.0.2-ga, only the Oracle
//   license header differs from upstream madler/zlib v1.3.1 - deflate.c/trees.c
//   bodies are byte-identical) and call it through the same parameters the JDK
//   uses: deflateInit2(level, Z_DEFLATED, MAX_WBITS=15, DEF_MEM_LEVEL=8,
//   Z_DEFAULT_STRATEGY) - i.e. exactly what java.util.zip.Deflater(level) does
//   via deflateInit(level) → deflateInit2_(...,15,8,Z_DEFAULT_STRATEGY,...).
//
// Buffer protocol mirrors third-party/libjpeg/shim-emcc.c : the Java caller copies the
// uncompressed bytes into the reserved input buffer via the bridge, calls
// zlib_deflate(len, level), then reads the compressed stream back from
// the compressed stream back from zlib_output_ptr()[0..ret).

#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>
#include "src/current/zlib.h"

// Buffers allocated ON DEMAND (not static BSS): a document that never emits
// PNG keeps zlib at its tiny INITIAL_MEMORY instead of reserving 32 MiB up
// front. malloc IS available to the shim (emscripten provides it; -DZ_SOLO
// only drops zlib's OWN zcalloc/zcfree, replaced by the static arena below
// for zlib's internal z_stream state). deflate output is bounded by
// deflateBound(), so the output buffer is sized exactly, no growth loop.
static uint8_t *g_in;   static size_t g_in_cap;
static uint8_t *g_out;  static size_t g_out_cap;

// Under -DZ_SOLO, zlib does NOT supply a default zcalloc/zcfree (those live in
// zutil.c behind !Z_SOLO and would pull in <stdlib.h> malloc). We give the
// z_stream our own allocator backed by a static arena. deflate at memLevel 8 /
// windowBits 15 allocates a fixed, bounded working set (~256 KB: pending buf,
// window, prev/head hash tables, sym buf), so a simple bump allocator with no
// free suffices for one deflate() lifecycle. We reset the bump on each call.
#define ARENA_CAPACITY (2 * 1024 * 1024)
static uint8_t arena[ARENA_CAPACITY];
static size_t  arena_off;

static voidpf z_arena_alloc(voidpf opaque, uInt items, uInt size) {
    (void)opaque;
    size_t bytes = (size_t)items * (size_t)size;
    // 8-byte align
    arena_off = (arena_off + 7u) & ~(size_t)7u;
    if (arena_off + bytes > ARENA_CAPACITY) return Z_NULL;
    void *p = &arena[arena_off];
    arena_off += bytes;
    return (voidpf)p;
}
static void z_arena_free(voidpf opaque, voidpf address) {
    (void)opaque; (void)address; // bump allocator: freed wholesale per call
}

// Ensure the input buffer holds len bytes; return its address (or 0).
int zlib_input_reserve(int len) {
    if (len < 0) return 0;
    size_t need = (size_t)len ? (size_t)len : 1;
    if (need > g_in_cap) { free(g_in); g_in = (uint8_t *)malloc(need); g_in_cap = g_in ? need : 0; }
    return (int)(uintptr_t)g_in;
}
// Address of the compressed output (valid after zlib_deflate).
int zlib_output_ptr(void) { return (int)(uintptr_t)g_out; }

// Deflate input_buf[0..in_len) at the given level using the EXACT parameters
// java.util.zip.Deflater(level) uses (zlib wrapper, windowBits 15, memLevel 8,
// Z_DEFAULT_STRATEGY). Single Z_FINISH pass - the IDAT payload always fits in
// output_buf for the corpus. Returns the compressed length in output_buf, or:
//   -1 : deflateInit2 failed
//   -2 : output buffer too small
//   -3 : deflate did not reach Z_STREAM_END
int zlib_deflate(int in_len, int level) {
    if (in_len < 0) return -1;

    arena_off = 0; // reset the bump arena for this deflate lifecycle

    z_stream strm;
    strm.zalloc = z_arena_alloc;
    strm.zfree  = z_arena_free;
    strm.opaque = Z_NULL;

    // Match java.util.zip.Deflater(level): deflateInit(level) expands to
    // deflateInit2_(strm, level, Z_DEFLATED, MAX_WBITS, DEF_MEM_LEVEL,
    // Z_DEFAULT_STRATEGY). MAX_WBITS=15 (zconf.h); DEF_MEM_LEVEL=8 (deflate.c,
    // internal - not exported through zlib.h, so we spell the 8 out here).
    int rc = deflateInit2(&strm, level, Z_DEFLATED, MAX_WBITS,
                          8, Z_DEFAULT_STRATEGY);
    if (rc != Z_OK) return -1;

    // deflate output is bounded; size g_out to deflateBound (strm must be
    // initialized first, which it is above).
    uLong bound = deflateBound(&strm, (uLong)in_len);
    if ((size_t)bound > g_out_cap) {
        free(g_out); g_out = (uint8_t *)malloc((size_t)bound ? (size_t)bound : 1);
        if (g_out == 0) { g_out_cap = 0; deflateEnd(&strm); return -2; }
        g_out_cap = (size_t)bound;
    }

    strm.next_in   = g_in;
    strm.avail_in  = (uInt)in_len;
    strm.next_out  = g_out;
    strm.avail_out = (uInt)g_out_cap;

    rc = deflate(&strm, Z_FINISH);
    if (rc != Z_STREAM_END) {
        deflateEnd(&strm);
        return (strm.avail_out == 0) ? -2 : -3;
    }

    int out_len = (int)(g_out_cap - strm.avail_out);
    deflateEnd(&strm);
    return out_len;
}
