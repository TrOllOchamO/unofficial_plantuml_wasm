// PROVENANCE: our own code (embedding example). Category: GLUE (examples).
// MINIMAL C host for plantuml.wasm on the wasmtime C-API, everything
// hardcoded: it shows the exact wiring and nothing else. Source, date,
// locale and format are raw strings; the other five ABI blobs are empty
// (empty = default). Full contract: examples/ABI.md; full-featured hosts:
// examples/js and examples/typst.
//
// Build and run from this directory: make run   (writes demo.svg; needs an
// unpacked wasmtime C API, see README.md).
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include "wasm.h"
#include "wasmtime.h"

#define WASM_PATH "../../dist/full-redistributable/plantuml.wasm"
#define SOURCE "@startuml\nAlice -> Bob : hello from C\n@enduml\n"
#define DATE   "1970-01-01"
#define LOCALE "en-US"
#define FORMAT "svg"
#define OUT    "demo.svg"

static uint8_t *g_args; static size_t g_args_len;   /* concatenated blobs */
static uint8_t *g_result; static size_t g_result_len;

static uint8_t *caller_mem(wasmtime_caller_t *caller) {
    wasmtime_extern_t item;
    wasmtime_caller_export_get(caller, "memory", 6, &item);
    return wasmtime_memory_data(wasmtime_caller_context(caller), &item.of.memory);
}
static wasm_trap_t *write_args(void *e, wasmtime_caller_t *c,
        const wasmtime_val_t *a, size_t na, wasmtime_val_t *r, size_t nr) {
    memcpy(caller_mem(c) + (uint32_t)a[0].of.i32, g_args, g_args_len);
    return NULL;
}
static wasm_trap_t *send_result(void *e, wasmtime_caller_t *c,
        const wasmtime_val_t *a, size_t na, wasmtime_val_t *r, size_t nr) {
    g_result_len = (uint32_t)a[1].of.i32;
    g_result = malloc(g_result_len ? g_result_len : 1);
    memcpy(g_result, caller_mem(c) + (uint32_t)a[0].of.i32, g_result_len);
    return NULL;
}
static void die(const char *what, wasmtime_error_t *err, wasm_trap_t *trap) {
    wasm_byte_vec_t m;
    if (err) wasmtime_error_message(err, &m); else wasm_trap_message(trap, &m);
    fprintf(stderr, "%s: %.*s\n", what, (int)m.size, m.data);
    exit(1);
}

int main(void) {
    FILE *wf = fopen(WASM_PATH, "rb");
    if (!wf) { fprintf(stderr, "cannot open " WASM_PATH " (run from the repository root)\n"); return 1; }
    fseek(wf, 0, SEEK_END); size_t wl = ftell(wf); fseek(wf, 0, SEEK_SET);
    uint8_t *wasm = malloc(wl);
    if (fread(wasm, 1, wl, wf) != wl) { fprintf(stderr, "short read\n"); return 1; }
    fclose(wf);

    wasm_config_t *config = wasm_config_new();
    wasmtime_config_wasm_multi_memory_set(config, true);
    wasm_engine_t *engine = wasm_engine_new_with_config(config);
    wasmtime_store_t *store = wasmtime_store_new(engine, NULL, NULL);
    wasmtime_context_t *ctx = wasmtime_store_context(store);
    wasmtime_module_t *module = NULL;
    wasmtime_error_t *err = wasmtime_module_new(engine, wasm, wl, &module);
    if (err) die("compile", err, NULL);

    wasmtime_linker_t *linker = wasmtime_linker_new(engine);
    wasmtime_linker_define_func(linker, "typst_env", 9,
        "wasm_minimal_protocol_write_args_to_buffer", 42,
        wasm_functype_new_1_0(wasm_valtype_new_i32()), write_args, NULL, NULL);
    wasmtime_linker_define_func(linker, "typst_env", 9,
        "wasm_minimal_protocol_send_result_to_host", 41,
        wasm_functype_new_2_0(wasm_valtype_new_i32(), wasm_valtype_new_i32()),
        send_result, NULL, NULL);
    wasmtime_instance_t inst; wasm_trap_t *trap = NULL;
    err = wasmtime_linker_instantiate(linker, ctx, module, &inst, &trap);
    if (err || trap) die("instantiate", err, trap);

    /* 9 blobs: source, date, resources, fonts, seeds, locale, format, cli,
       env; the raw-string ones concatenated, the rest empty (= defaults). */
    static const char args[] = SOURCE DATE LOCALE FORMAT;
    g_args = (uint8_t *)args; g_args_len = sizeof args - 1;
    int lens[9] = {sizeof SOURCE - 1, sizeof DATE - 1, 0, 0, 0,
                   sizeof LOCALE - 1, sizeof FORMAT - 1, 0, 0};
    wasmtime_val_t a[9], r[1];
    for (int i = 0; i < 9; i++) { a[i].kind = WASMTIME_I32; a[i].of.i32 = lens[i]; }

    wasmtime_extern_t render;
    wasmtime_instance_export_get(ctx, &inst, "render", 6, &render);
    err = wasmtime_func_call(ctx, &render.of.func, a, 9, r, 1, &trap);
    if (err || trap) die("render", err, trap);
    if (r[0].of.i32 != 0) {
        fprintf(stderr, "plantuml.wasm: %.*s\n", (int)g_result_len, (char *)g_result);
        return 1;
    }
    FILE *f = fopen(OUT, "wb");
    fwrite(g_result, 1, g_result_len, f);
    fclose(f);
    printf("wrote " OUT " (%zu bytes)\n", g_result_len);
    return 0;
}
