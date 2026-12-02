// PROVENANCE: our own code (native WASI host). Category: GLUE (build/test).
//
// Generic WASI command host on the wasmtime C-API (static libwasmtime.a,
// same fetch as ../wasmtime/wasmdbg). Runs a STANDALONE_WASM emscripten
// module (or any wasi_snapshot_preview1 command): inherited stdio, argv
// forwarded, directories preopened, env vars defined. Used to run
// xetex-emcc.wasm (format dump + measurement bench) at build/test time.
//
// Usage:
//   wasirun module.wasm [--dir HOST::GUEST]... [--env K=V]... -- arg0 arg1...
//   wasirun module.wasm --bridge INPUT_FILE [REPEAT [PACK_FILE]]
//
// argv after `--` is the FULL guest argv (arg0 included). Traps print the
// complete named stack (name section) like wasmdbg.
//
// --bridge drives the tex_* one-shot ABI of xetex-bridge.wasm and is the
// zero-WASI PROOF harness: NO import is linked to a real implementation,
// every module import (wasi_snapshot_preview1 included) is bound to a host
// stub that TRAPS with the import name. A successful run therefore proves
// the bridge code path reaches no import at all (stricter than the no-op
// stubs WatSurgery installs in the final merged wasm). Sequence: copy
// INPUT_FILE into tex_in_buf(), call tex_measure(len), print tex_out_len()
// bytes from tex_out_buf() on stdout, exit with tex_measure's status.
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include "wasm.h"
#include "wasi.h"
#include "wasmtime.h"

static uint8_t *readfile(const char *path, size_t *len) {
    FILE *f = fopen(path, "rb");
    if (!f) { fprintf(stderr, "wasirun: cannot open %s\n", path); exit(1); }
    size_t cap = 1 << 20, n = 0; uint8_t *b = malloc(cap);
    for (;;) { if (n == cap) { cap *= 2; b = realloc(b, cap); }
        size_t r = fread(b + n, 1, cap - n, f); n += r; if (!r) break; }
    fclose(f);
    *len = n; return b;
}

static void die_err(const char *what, wasmtime_error_t *err, wasm_trap_t *trap) {
    wasm_byte_vec_t msg;
    if (err) { wasmtime_error_message(err, &msg); fprintf(stderr, "wasirun: %s: %.*s\n", what, (int)msg.size, msg.data); }
    else if (trap) { wasm_trap_message(trap, &msg); fprintf(stderr, "wasirun: %s: %.*s\n", what, (int)msg.size, msg.data); }
    exit(1);
}

static wasm_trap_t *bridge_stub(void *env, wasmtime_caller_t *caller,
                                const wasmtime_val_t *args, size_t nargs,
                                wasmtime_val_t *results, size_t nresults) {
    (void)caller; (void)args; (void)nargs; (void)results; (void)nresults;
    char msg[256];
    snprintf(msg, sizeof msg, "BRIDGE VIOLATION: import %s reached at runtime",
             (const char *)env);
    return wasmtime_trap_new(msg, strlen(msg));
}

static wasmtime_func_t get_func(wasmtime_context_t *ctx, wasmtime_instance_t *inst,
                                const char *name) {
    wasmtime_extern_t e;
    if (!wasmtime_instance_export_get(ctx, inst, name, strlen(name), &e)
            || e.kind != WASMTIME_EXTERN_FUNC) {
        fprintf(stderr, "wasirun: missing func export %s\n", name);
        exit(1);
    }
    return e.of.func;
}

static int32_t call_i32(wasmtime_context_t *ctx, wasmtime_func_t *f,
                        const wasmtime_val_t *args, size_t nargs) {
    wasmtime_val_t r; wasm_trap_t *trap = NULL;
    wasmtime_error_t *err = wasmtime_func_call(ctx, f, args, nargs, &r, 1, &trap);
    if (err || trap) die_err("bridge call", err, trap);
    return r.of.i32;
}

static int run_bridge(const char *wpath, const char *inpath, int repeat, const char *packpath) {
    size_t wlen; uint8_t *wasm = readfile(wpath, &wlen);
    size_t ilen; uint8_t *input = readfile(inpath, &ilen);

    wasm_config_t *config = wasm_config_new();
    wasmtime_config_wasm_multi_memory_set(config, true);
    wasmtime_config_wasm_bulk_memory_set(config, true);
    wasmtime_config_wasm_exceptions_set(config, true);
    wasm_engine_t *engine = wasm_engine_new_with_config(config);
    wasmtime_store_t *store = wasmtime_store_new(engine, NULL, NULL);
    wasmtime_context_t *ctx = wasmtime_store_context(store);

    wasmtime_module_t *module = NULL;
    wasmtime_error_t *err = wasmtime_module_new(engine, wasm, wlen, &module);
    if (err) die_err("module", err, NULL);
    free(wasm);

    // Every import -> trapping stub (zero-WASI proof, see header).
    wasmtime_linker_t *linker = wasmtime_linker_new(engine);
    wasm_importtype_vec_t imports;
    wasmtime_module_imports(module, &imports);
    for (size_t i = 0; i < imports.size; i++) {
        const wasm_name_t *mod = wasm_importtype_module(imports.data[i]);
        const wasm_name_t *name = wasm_importtype_name(imports.data[i]);
        const wasm_externtype_t *ty = wasm_importtype_type(imports.data[i]);
        const wasm_functype_t *fty = wasm_externtype_as_functype_const((wasm_externtype_t *)ty);
        if (!fty) { fprintf(stderr, "wasirun: non-func import\n"); return 1; }
        char *label = malloc(mod->size + name->size + 2);
        snprintf(label, mod->size + name->size + 2, "%.*s.%.*s",
                 (int)mod->size, mod->data, (int)name->size, name->data);
        err = wasmtime_linker_define_func(linker, mod->data, mod->size,
                                          name->data, name->size, fty,
                                          bridge_stub, label, NULL);
        if (err) die_err("define stub", err, NULL);
    }

    wasmtime_instance_t instance; wasm_trap_t *trap = NULL;
    err = wasmtime_linker_instantiate(linker, ctx, module, &instance, &trap);
    if (err || trap) die_err("instantiate", err, trap);

    wasmtime_extern_t mext;
    if (!wasmtime_instance_export_get(ctx, &instance, "memory", 6, &mext)
            || mext.kind != WASMTIME_EXTERN_MEMORY) {
        fprintf(stderr, "wasirun: no memory export\n"); return 1;
    }
    wasmtime_memory_t mem = mext.of.memory;

    wasmtime_func_t f_in = get_func(ctx, &instance, "tex_in_buf");
    wasmtime_func_t f_cap = get_func(ctx, &instance, "tex_in_capacity");
    wasmtime_func_t f_meas = get_func(ctx, &instance, "tex_measure");
    wasmtime_func_t f_out = get_func(ctx, &instance, "tex_out_buf");
    wasmtime_func_t f_olen = get_func(ctx, &instance, "tex_out_len");

    if (packpath) {
        size_t plen; uint8_t *pack = readfile(packpath, &plen);
        wasmtime_func_t f_pbuf = get_func(ctx, &instance, "tex_pack_buf");
        wasmtime_func_t f_pcap = get_func(ctx, &instance, "tex_pack_capacity");
        wasmtime_func_t f_pload = get_func(ctx, &instance, "tex_pack_load");
        int32_t pcap = call_i32(ctx, &f_pcap, NULL, 0);
        if ((size_t)pcap < plen) { fprintf(stderr, "wasirun: pack %zu > capacity %d\n", plen, pcap); return 1; }
        int32_t pptr = call_i32(ctx, &f_pbuf, NULL, 0);
        memcpy(wasmtime_memory_data(ctx, &mem) + pptr, pack, plen);
        free(pack);
        wasmtime_val_t parg = { .kind = WASMTIME_I32, .of = { .i32 = (int32_t)plen } };
        int32_t n = call_i32(ctx, &f_pload, &parg, 1);
        if (n <= 0) { fprintf(stderr, "wasirun: tex_pack_load => %d\n", n); return 1; }
        fprintf(stderr, "wasirun: pack loaded (%d files, %zu bytes)\n", n, plen);
    }
    int32_t cap = call_i32(ctx, &f_cap, NULL, 0);
    if ((size_t)cap < ilen) {
        fprintf(stderr, "wasirun: input %zu > tex_in capacity %d\n", ilen, cap);
        return 1;
    }
    int32_t inptr = call_i32(ctx, &f_in, NULL, 0);
    memcpy(wasmtime_memory_data(ctx, &mem) + inptr, input, ilen);
    free(input);

    // Repeat N times in the SAME instance: proves the fresh-process snapshot
    // (tex-bridge.c) - every run must produce the identical terminal output.
    wasmtime_val_t arg = { .kind = WASMTIME_I32, .of = { .i32 = (int32_t)ilen } };
    wasmtime_val_t r; trap = NULL;
    unsigned char *first = NULL; int32_t first_len = 0;
    for (int rep = 0; rep < repeat; rep++) {
    if (rep > 0) {
        int32_t plen = call_i32(ctx, &f_olen, NULL, 0);
        int32_t pptr = call_i32(ctx, &f_out, NULL, 0);
        first_len = plen; first = malloc((size_t)plen);
        memcpy(first, wasmtime_memory_data(ctx, &mem) + pptr, (size_t)plen);
    }
    err = wasmtime_func_call(ctx, &f_meas, &arg, 1, &r, 1, &trap);
    if (trap) {
        wasm_byte_vec_t msg; wasm_trap_message(trap, &msg);
        fprintf(stderr, "wasirun: TRAP: %.*s\n", (int)msg.size, msg.data);
        wasm_frame_vec_t frames; wasm_trap_trace(trap, &frames);
        for (size_t fi = 0; fi < frames.size; fi++) {
            wasm_frame_t *f = frames.data[fi];
            const wasm_name_t *name = wasmtime_frame_func_name(f);
            fprintf(stderr, "  %2zu: 0x%06zx  fn[%u]  %.*s\n", fi,
                    wasm_frame_module_offset(f), wasm_frame_func_index(f),
                    name ? (int)name->size : 1, name ? name->data : "?");
        }
        // The instance survives a trap: dump whatever TeX/kpathsea wrote to
        // tex_out before dying (banner, fatal messages) - the diagnostic.
        wasm_trap_t *t2 = NULL; wasmtime_val_t r2;
        if (!wasmtime_func_call(ctx, &f_olen, NULL, 0, &r2, 1, &t2) && !t2) {
            int32_t olen2 = r2.of.i32;
            wasm_trap_t *t3 = NULL; wasmtime_val_t r3;
            if (!wasmtime_func_call(ctx, &f_out, NULL, 0, &r3, 1, &t3) && !t3 && olen2 > 0) {
                fprintf(stderr, "wasirun: tex_out at trap (%d bytes):\n", olen2);
                fwrite(wasmtime_memory_data(ctx, &mem) + r3.of.i32, 1, (size_t)olen2, stderr);
                fputc('\n', stderr);
            }
        }
        return 3;
    }
    if (err) die_err("tex_measure", err, NULL);
    if (rep > 0) {
        int32_t olen = call_i32(ctx, &f_olen, NULL, 0);
        int32_t optr = call_i32(ctx, &f_out, NULL, 0);
        if (olen != first_len
                || memcmp(first, wasmtime_memory_data(ctx, &mem) + optr, (size_t)olen) != 0) {
            fprintf(stderr, "wasirun: run %d output differs from run %d\n", rep + 1, rep);
            return 4;
        }
        free(first); first = NULL;
        fprintf(stderr, "wasirun: run %d identical to run %d\n", rep + 1, rep);
    }
    }

    int32_t olen = call_i32(ctx, &f_olen, NULL, 0);
    int32_t optr = call_i32(ctx, &f_out, NULL, 0);
    fwrite(wasmtime_memory_data(ctx, &mem) + optr, 1, (size_t)olen, stdout);
    fflush(stdout);
    return r.of.i32;
}

int main(int argc, char **argv) {
    if (argc < 2) {
        fprintf(stderr, "usage: wasirun module.wasm [--dir HOST::GUEST]... [--env K=V]... -- arg0 arg1...\n"
                        "       wasirun module.wasm --bridge INPUT_FILE [REPEAT [PACK_FILE]]\n");
        return 2;
    }
    const char *wpath = argv[1];
    if (argc >= 4 && argc <= 6 && strcmp(argv[2], "--bridge") == 0)
        return run_bridge(wpath, argv[3], argc >= 5 ? atoi(argv[4]) : 1, argc == 6 ? argv[5] : NULL);

    wasi_config_t *wasi = wasi_config_new();
    wasi_config_inherit_stdin(wasi);
    wasi_config_inherit_stdout(wasi);
    wasi_config_inherit_stderr(wasi);

    int i = 2;
    for (; i < argc; i++) {
        if (strcmp(argv[i], "--") == 0) { i++; break; }
        if (strcmp(argv[i], "--dir") == 0 && i + 1 < argc) {
            char *spec = strdup(argv[++i]);
            char *sep = strstr(spec, "::");
            const char *host = spec, *guest = spec;
            if (sep) { *sep = 0; guest = sep + 2; }
            if (!wasi_config_preopen_dir(wasi, host, guest,
                    WASMTIME_WASI_DIR_PERMS_READ | WASMTIME_WASI_DIR_PERMS_WRITE,
                    WASMTIME_WASI_FILE_PERMS_READ | WASMTIME_WASI_FILE_PERMS_WRITE)) {
                fprintf(stderr, "wasirun: cannot preopen %s\n", host); return 1;
            }
        } else if (strcmp(argv[i], "--env") == 0 && i + 1 < argc) {
            char *kv = strdup(argv[++i]);
            char *eq = strchr(kv, '=');
            if (!eq) { fprintf(stderr, "wasirun: --env needs K=V (got %s)\n", kv); return 2; }
            *eq = 0;
            const char *k = kv, *v = eq + 1;
            if (!wasi_config_set_env(wasi, 1, &k, &v)) {
                fprintf(stderr, "wasirun: bad env %s\n", kv); return 1;
            }
        } else {
            fprintf(stderr, "wasirun: unknown option %s\n", argv[i]); return 2;
        }
    }
    if (i < argc)
        wasi_config_set_argv(wasi, (size_t)(argc - i), (const char **)&argv[i]);

    size_t wlen; uint8_t *wasm = readfile(wpath, &wlen);

    wasm_config_t *config = wasm_config_new();
    wasmtime_config_wasm_multi_memory_set(config, true);
    wasmtime_config_wasm_bulk_memory_set(config, true);
    // Exception-handling proposal: emcc -sSUPPORT_LONGJMP=wasm
    // -sWASM_LEGACY_EXCEPTIONS=0 lowers setjmp/longjmp to standard exnref.
    wasmtime_config_wasm_exceptions_set(config, true);
    wasm_engine_t *engine = wasm_engine_new_with_config(config);
    wasmtime_store_t *store = wasmtime_store_new(engine, NULL, NULL);
    wasmtime_context_t *ctx = wasmtime_store_context(store);

    wasmtime_error_t *err = wasmtime_context_set_wasi(ctx, wasi);
    if (err) die_err("set_wasi", err, NULL);

    wasmtime_module_t *module = NULL;
    err = wasmtime_module_new(engine, wasm, wlen, &module);
    if (err) die_err("module", err, NULL);
    free(wasm);

    wasmtime_linker_t *linker = wasmtime_linker_new(engine);
    err = wasmtime_linker_define_wasi(linker);
    if (err) die_err("define_wasi", err, NULL);

    wasmtime_instance_t instance; wasm_trap_t *trap = NULL;
    err = wasmtime_linker_instantiate(linker, ctx, module, &instance, &trap);
    if (err || trap) die_err("instantiate", err, trap);

    wasmtime_extern_t start;
    if (!wasmtime_instance_export_get(ctx, &instance, "_start", 6, &start)
            || start.kind != WASMTIME_EXTERN_FUNC) {
        fprintf(stderr, "wasirun: no _start export\n"); return 1;
    }
    err = wasmtime_func_call(ctx, &start.of.func, NULL, 0, NULL, 0, &trap);

    if (err) {
        // A wasi proc_exit surfaces as an "error" carrying the exit status.
        int status = 0;
        if (wasmtime_error_exit_status(err, &status)) return status;
        die_err("call", err, NULL);
    }
    if (trap) {
        wasm_byte_vec_t msg; wasm_trap_message(trap, &msg);
        fprintf(stderr, "wasirun: TRAP: %.*s\n", (int)msg.size, msg.data);
        wasm_byte_vec_delete(&msg);
        wasm_frame_vec_t frames; wasm_trap_trace(trap, &frames);
        for (size_t fi = 0; fi < frames.size; fi++) {
            wasm_frame_t *f = frames.data[fi];
            const wasm_name_t *name = wasmtime_frame_func_name(f);
            fprintf(stderr, "  %2zu: 0x%06zx  fn[%u]  %.*s\n", fi,
                    wasm_frame_module_offset(f), wasm_frame_func_index(f),
                    name ? (int)name->size : 1, name ? name->data : "?");
        }
        wasm_frame_vec_delete(&frames);
        return 3;
    }
    return 0;
}
