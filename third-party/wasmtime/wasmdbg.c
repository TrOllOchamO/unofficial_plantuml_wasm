// PROVENANCE: our own code (native debug host). Category: GLUE (build/debug).
//
// NATIVE debug host for dist/<name>/plantuml.wasm, built on the wasmtime C-API
// (prebuilt lib fetched sha-pinned, like emsdk; 100% C host). Typst's runtime
// (wasmi) only reports an opaque trap message with no stack; here we load the
// SAME wasm, wire the two wasm-minimal-protocol imports (typst_env), call the
// `render` export, and on a trap print the FULL STACK with names
// (name section), function index and offset.
//
// wasmtime handles the MULTI-MEMORY module (29 memories after merging the C
// modules) that minimalist C interpreters (wasm3) refuse.
//
// Usage: wasmdbg <plantuml.wasm> [source.puml|-] [format] [out]
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include "wasm.h"
#include "wasmtime.h"

static uint8_t *g_args; static size_t g_args_len;
static uint8_t *g_result; static size_t g_result_len;

static uint8_t *readfile(const char *path, size_t *len) {
    FILE *f = strcmp(path, "-") == 0 ? stdin : fopen(path, "rb");
    if (!f) { fprintf(stderr, "cannot open %s\n", path); exit(1); }
    size_t cap = 1 << 20, n = 0; uint8_t *b = malloc(cap);
    for (;;) { if (n == cap) { cap *= 2; b = realloc(b, cap); }
        size_t r = fread(b + n, 1, cap - n, f); n += r; if (!r) break; }
    if (f != stdin) fclose(f);
    *len = n; return b;
}

static uint8_t *caller_mem(wasmtime_caller_t *caller, wasmtime_context_t **ctx_out) {
    wasmtime_context_t *ctx = wasmtime_caller_context(caller);
    wasmtime_extern_t item;
    if (!wasmtime_caller_export_get(caller, "memory", 6, &item)) { fprintf(stderr, "no memory export\n"); exit(1); }
    *ctx_out = ctx;
    return wasmtime_memory_data(ctx, &item.of.memory);
}

static wasm_trap_t *write_args(void *env, wasmtime_caller_t *caller,
        const wasmtime_val_t *args, size_t na, wasmtime_val_t *res, size_t nr) {
    (void)env; (void)res; (void)nr; (void)na;
    wasmtime_context_t *ctx;
    uint8_t *mem = caller_mem(caller, &ctx);
    memcpy(mem + (uint32_t)args[0].of.i32, g_args, g_args_len);
    return NULL;
}

static wasm_trap_t *send_result(void *env, wasmtime_caller_t *caller,
        const wasmtime_val_t *args, size_t na, wasmtime_val_t *res, size_t nr) {
    (void)env; (void)res; (void)nr; (void)na;
    wasmtime_context_t *ctx;
    uint8_t *mem = caller_mem(caller, &ctx);
    uint32_t ptr = (uint32_t)args[0].of.i32, len = (uint32_t)args[1].of.i32;
    g_result_len = len; g_result = malloc(len ? len : 1);
    memcpy(g_result, mem + ptr, len);
    return NULL;
}

static void die_err(const char *what, wasmtime_error_t *err, wasm_trap_t *trap) {
    wasm_byte_vec_t msg;
    if (err) { wasmtime_error_message(err, &msg); fprintf(stderr, "%s: %.*s\n", what, (int)msg.size, msg.data); wasm_byte_vec_delete(&msg); wasmtime_error_delete(err); }
    else if (trap) { wasm_trap_message(trap, &msg); fprintf(stderr, "%s: %.*s\n", what, (int)msg.size, msg.data); wasm_byte_vec_delete(&msg); }
    exit(1);
}

int main(int argc, char **argv) {
    if (argc < 2) { fprintf(stderr, "usage: wasmdbg <plantuml.wasm> [source.puml|-] [format] [out]\n"); return 2; }
    const char *wpath = argv[1];
    const char *fmt = argc > 3 ? argv[3] : "png";
    const char *now = "2002-02-08", *locale = "en_US";

    uint8_t *src; size_t sl;
    if (argc > 2 && argv[2][0]) src = readfile(argv[2], &sl);
    else { const char *d = "@startuml\nskinparam backgroundColor Red/Yellow\nAlice -> Bob : hi\n@enduml\n";
        sl = strlen(d); src = malloc(sl); memcpy(src, d, sl); }

    // wasm-minimal-protocol ABI: source, now, res, font, seed, locale, fmt, cli, env.
    size_t nl = strlen(now), ll = strlen(locale), fl = strlen(fmt);
    g_args_len = sl + nl + ll + fl; g_args = malloc(g_args_len);
    size_t o = 0;
    memcpy(g_args + o, src, sl); o += sl;
    memcpy(g_args + o, now, nl); o += nl;
    memcpy(g_args + o, locale, ll); o += ll;
    memcpy(g_args + o, fmt, fl);

    size_t wlen; uint8_t *wasm = readfile(wpath, &wlen);

    wasm_config_t *config = wasm_config_new();
    wasmtime_config_wasm_multi_memory_set(config, true);
    wasmtime_config_wasm_bulk_memory_set(config, true);
    wasm_engine_t *engine = wasm_engine_new_with_config(config);
    wasmtime_store_t *store = wasmtime_store_new(engine, NULL, NULL);
    wasmtime_context_t *ctx = wasmtime_store_context(store);

    wasmtime_module_t *module = NULL;
    wasmtime_error_t *err = wasmtime_module_new(engine, wasm, wlen, &module);
    if (err) die_err("module", err, NULL);

    wasmtime_linker_t *linker = wasmtime_linker_new(engine);
    wasm_functype_t *ft1 = wasm_functype_new_1_0(wasm_valtype_new_i32());
    wasm_functype_t *ft2 = wasm_functype_new_2_0(wasm_valtype_new_i32(), wasm_valtype_new_i32());
    err = wasmtime_linker_define_func(linker, "typst_env", 9, "wasm_minimal_protocol_write_args_to_buffer", 42, ft1, write_args, NULL, NULL);
    if (err) die_err("define write_args", err, NULL);
    err = wasmtime_linker_define_func(linker, "typst_env", 9, "wasm_minimal_protocol_send_result_to_host", 41, ft2, send_result, NULL, NULL);
    if (err) die_err("define send_result", err, NULL);

    wasmtime_instance_t instance; wasm_trap_t *trap = NULL;
    err = wasmtime_linker_instantiate(linker, ctx, module, &instance, &trap);
    if (err || trap) die_err("instantiate", err, trap);

    wasmtime_extern_t render;
    if (!wasmtime_instance_export_get(ctx, &instance, "render", 6, &render)) { fprintf(stderr, "no render export\n"); return 1; }

    wasmtime_val_t a[9]; int lens[9] = {(int)sl,(int)nl,0,0,0,(int)ll,(int)fl,0,0};
    for (int i = 0; i < 9; i++) { a[i].kind = WASMTIME_I32; a[i].of.i32 = lens[i]; }
    wasmtime_val_t r[1];
    err = wasmtime_func_call(ctx, &render.of.func, a, 9, r, 1, &trap);

    if (err) die_err("call", err, NULL);
    if (trap) {
        wasm_byte_vec_t msg; wasm_trap_message(trap, &msg);
        fprintf(stderr, "TRAP: %.*s\n", (int)msg.size, msg.data); wasm_byte_vec_delete(&msg);
        wasm_frame_vec_t frames; wasm_trap_trace(trap, &frames);
        for (size_t i = 0; i < frames.size; i++) {
            wasm_frame_t *f = frames.data[i];
            const wasm_name_t *name = wasmtime_frame_func_name(f);
            fprintf(stderr, "  %2zu: 0x%06zx  fn[%u]  %.*s\n", i,
                    wasm_frame_module_offset(f), wasm_frame_func_index(f),
                    name ? (int)name->size : 1, name ? name->data : "?");
        }
        wasm_frame_vec_delete(&frames);
        return 3;
    }
    fprintf(stderr, "OK: render -> %zu octets\n", g_result_len);
    if (argc > 4 && g_result) { FILE *fo = fopen(argv[4], "wb"); fwrite(g_result, 1, g_result_len, fo); fclose(fo); fprintf(stderr, "ecrit -> %s\n", argv[4]); }
    return 0;
}
