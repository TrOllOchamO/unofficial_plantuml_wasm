/* PROVENANCE: our own code (emcc bridge/shim for the vendored library). Category: GLUE. */
// Emscripten shim - everything lives in graphviz's memory (m1 after merge).
// No direct cross-module callback: output SVG is accumulated in output_buf,
// and plantuml pulls it via bridge functions post-render.

#include <stdlib.h>
#include <string.h>
#include <wasi/api.h>
#include <gvc/gvc.h>
#include <gvc/gvcint.h>
#include <cgraph/cgraph.h>

extern gvplugin_library_t gvplugin_core_LTX_library;
extern gvplugin_library_t gvplugin_dot_layout_LTX_library;

static lt_symlist_t preloaded[] = {
    {"gvplugin_core_LTX_library",       (void*)&gvplugin_core_LTX_library},
    {"gvplugin_dot_layout_LTX_library", (void*)&gvplugin_dot_layout_LTX_library},
    {0, 0}
};

// Scratch buffers in graphviz's memory.
#define INPUT_BUF_SIZE  (256 * 1024)      // 256 KB DOT source max
#define OUTPUT_BUF_SIZE (4 * 1024 * 1024) // 4 MB SVG output max

// Stubs for env imports that wasm-merge + strip_all_nontypst.py zero out
// in the real pipeline, but we need resolved here so wasmtime can load the
// standalone module for isolated testing.
int __syscall_faccessat(int dirfd, const char *p, int mode, int flags) { return -1; }
int __syscall_openat(int dirfd, const char *p, int flags, int mode) { return -1; }

// Provide real implementations for the wasi calls graphviz hits, so in
// the merged pipeline we override the zero-return stubs emitted by
// strip_all_nontypst.py. A clock_time_get stub that always returns 0
// makes "while (now - start < ms) { ... }" loops run forever - caught
// on state-diagram-003 (nested composite with HTML-label edges).
__wasi_errno_t __wasi_clock_time_get(__wasi_clockid_t id,
                                     __wasi_timestamp_t precision,
                                     __wasi_timestamp_t *time) {
    static __wasi_timestamp_t tick = 0;
    tick += 1000;   // 1 microsecond per call, monotone
    *time = tick;
    return 0;
}

// Silent fd_write that reports all bytes "written" - critical because
// strip_all_nontypst.py stubs wasi imports to "(i32.const 0)" which
// returns errno=0 (success) but leaves *nwritten unchanged. stdio's
// fwrite checks *nwritten and, seeing 0, loops forever retrying when
// graphviz calls fprintf to warn about un-parseable HTML labels. This
// caused the "state-diagram-003 hang" first misdiagnosed as a graphviz
// bug on 2026-04-22. Providing a real implementation here wins the
// link over the stub and drops the bytes silently with nwritten=total.
__wasi_errno_t __wasi_fd_write(__wasi_fd_t fd, const __wasi_ciovec_t *iovs,
                               size_t iovs_len, __wasi_size_t *nwritten) {
    __wasi_size_t total = 0;
    for (size_t i = 0; i < iovs_len; i++) total += iovs[i].buf_len;
    *nwritten = total;
    return 0;
}

static char input_buf[INPUT_BUF_SIZE];
static char output_buf[OUTPUT_BUF_SIZE];
static int output_len = 0;

static size_t gv_write_adapter(GVJ_t *job, const char *s, size_t len) {
    (void)job;
    size_t space = (size_t)OUTPUT_BUF_SIZE - (size_t)output_len;
    if (len > space) len = space;
    memcpy(output_buf + output_len, s, len);
    output_len += (int)len;
    return len;
}

// ---- public API ----

// Returns the address of the input scratch buffer in graphviz's memory.
// Plantuml copies DOT source bytes there via a multi-memory bridge helper.
int dot_input_buf(void) { return (int)(uintptr_t)input_buf; }

// Returns capacity of the input buffer.
int dot_input_capacity(void) { return INPUT_BUF_SIZE; }

// Returns the address of the output SVG buffer.
int dot_output_buf(void) { return (int)(uintptr_t)output_buf; }

// Runs the full pipeline on the DOT source already copied into input_buf.
// Returns the number of SVG bytes written into output_buf, or a negative
// error code.
int dot_render_buffered(int dot_len) {
    if (dot_len < 0 || dot_len >= INPUT_BUF_SIZE) return -2;
    input_buf[dot_len] = '\0';  // null-terminate for agmemread
    output_len = 0;

    GVC_t *gvc = gvContextPlugins(preloaded, 0);
    if (!gvc) return -1;
    gvc->write_fn = gv_write_adapter;

    Agraph_t *g = agmemread(input_buf);
    if (!g) { gvFreeContext(gvc); return -3; }

    if (gvLayout(gvc, g, "dot") != 0) {
        agclose(g); gvFreeContext(gvc);
        return -4;
    }

    int rc = gvRender(gvc, g, "svg", NULL);

    gvFreeLayout(gvc, g);
    agclose(g);
    gvFreeContext(gvc);

    if (rc != 0) return -5;
    return output_len;
}


// Self-contained test path (for wasmtime sanity / CI).
int dot_render_test(void) {
    const char *s = "digraph G { a -> b; }";
    int n = (int)strlen(s);
    memcpy(input_buf, s, n);
    return dot_render_buffered(n);
}

