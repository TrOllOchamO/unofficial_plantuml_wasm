// PROVENANCE: our own code (test host). Category: GLUE (tests).
//
// Host of plantuml.wasm on the standard wasm C API (wasm.h), built once
// against wasmtime (-DWASMTIME) and once against wasmer. Driven by
// tests/RuntimeCases.java:
//
//   host <plantuml.wasm> <request> <output> [<request> <output> ...]
//
// prints "version <runtime version>", then renders every request with ONE
// instance and writes each result, printing "rc <code> <output>" (or
// "trap <output>" and exit status 3, the instance being unusable after). A request file is the 9 argument lengths
// (u32 little-endian) followed by the 9 blobs concatenated (examples/ABI.md).

#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wasm.h>
#ifdef WASMTIME
#include <wasmtime.h>
#else
#include <wasmer.h>
#endif

static wasm_memory_t *memory;
static uint8_t *args;
static size_t argsLen;
static uint8_t *result;
static size_t resultLen;

static void die(const char *what) {
    fprintf(stderr, "error: %s\n", what);
    exit(1);
}

static uint8_t *readAll(const char *path, size_t *len) {
    FILE *f = fopen(path, "rb");
    if (!f) die(path);
    fseek(f, 0, SEEK_END);
    *len = (size_t)ftell(f);
    rewind(f);
    uint8_t *b = malloc(*len ? *len : 1);
    if (fread(b, 1, *len, f) != *len) die(path);
    fclose(f);
    return b;
}

static uint32_t u32le(const uint8_t *p) {
    return (uint32_t)p[0] | (uint32_t)p[1] << 8 | (uint32_t)p[2] << 16 | (uint32_t)p[3] << 24;
}

static int named(const wasm_name_t *n, const char *s) {
    return n->size == strlen(s) && !memcmp(n->data, s, n->size);
}

static wasm_trap_t *writeArgs(const wasm_val_vec_t *in, wasm_val_vec_t *out) {
    (void)out;
    uint32_t ptr = (uint32_t)in->data[0].of.i32;
    if ((size_t)ptr + argsLen > wasm_memory_data_size(memory)) die("write_args_to_buffer out of bounds");
    memcpy(wasm_memory_data(memory) + ptr, args, argsLen);
    return NULL;
}

static wasm_trap_t *sendResult(const wasm_val_vec_t *in, wasm_val_vec_t *out) {
    (void)out;
    uint32_t ptr = (uint32_t)in->data[0].of.i32, len = (uint32_t)in->data[1].of.i32;
    if ((size_t)ptr + len > wasm_memory_data_size(memory)) die("send_result_to_host out of bounds");
    free(result);
    result = malloc(len ? len : 1);
    memcpy(result, wasm_memory_data(memory) + ptr, len);
    resultLen = len;
    return NULL;
}

int main(int argc, char **argv) {
    if (argc < 4 || argc % 2) die("usage: host <wasm> <request> <output> [<request> <output> ...]");
#ifdef WASMTIME
    printf("version %s\n", WASMTIME_VERSION);
    wasm_config_t *config = wasm_config_new();
    wasmtime_config_wasm_multi_memory_set(config, true);
    wasm_engine_t *engine = wasm_engine_new_with_config(config);
#else
    printf("version %s\n", wasmer_version());
    wasm_engine_t *engine = wasm_engine_new();
#endif
    fflush(stdout);
    wasm_store_t *store = wasm_store_new(engine);

    size_t wasmLen;
    uint8_t *wasm = readAll(argv[1], &wasmLen);
    wasm_byte_vec_t binary = { wasmLen, (wasm_byte_t *)wasm };
    wasm_module_t *module = wasm_module_new(store, &binary);
    if (!module) die("compile");

    wasm_functype_t *t1 = wasm_functype_new_1_0(wasm_valtype_new_i32());
    wasm_functype_t *t2 = wasm_functype_new_2_0(wasm_valtype_new_i32(), wasm_valtype_new_i32());
    wasm_func_t *fWrite = wasm_func_new(store, t1, writeArgs);
    wasm_func_t *fSend = wasm_func_new(store, t2, sendResult);

    // Imports are positional: match each declared import by name.
    wasm_importtype_vec_t imports;
    wasm_module_imports(module, &imports);
    wasm_extern_t **externs = calloc(imports.size, sizeof *externs);
    for (size_t i = 0; i < imports.size; i++) {
        const wasm_name_t *n = wasm_importtype_name(imports.data[i]);
        if (named(n, "wasm_minimal_protocol_write_args_to_buffer")) externs[i] = wasm_func_as_extern(fWrite);
        else if (named(n, "wasm_minimal_protocol_send_result_to_host")) externs[i] = wasm_func_as_extern(fSend);
        else die("unexpected import");
    }
    wasm_extern_vec_t importVec = { imports.size, externs };
    wasm_trap_t *trap = NULL;
    wasm_instance_t *instance = wasm_instance_new(store, module, &importVec, &trap);
    if (!instance || trap) die("instantiate");

    wasm_exporttype_vec_t exportTypes;
    wasm_module_exports(module, &exportTypes);
    wasm_extern_vec_t exports;
    wasm_instance_exports(instance, &exports);
    wasm_func_t *render = NULL;
    for (size_t i = 0; i < exportTypes.size; i++) {
        const wasm_name_t *n = wasm_exporttype_name(exportTypes.data[i]);
        if (named(n, "memory")) memory = wasm_extern_as_memory(exports.data[i]);
        if (named(n, "render")) render = wasm_extern_as_func(exports.data[i]);
    }
    if (!memory || !render) die("missing export");

    for (int r = 2; r < argc; r += 2) {
        size_t reqLen;
        uint8_t *req = readAll(argv[r], &reqLen);
        if (reqLen < 36) die("short request");
        wasm_val_t a[9];
        argsLen = 0;
        for (int i = 0; i < 9; i++) {
            uint32_t len = u32le(req + 4 * i);
            a[i] = (wasm_val_t)WASM_I32_VAL((int32_t)len);
            argsLen += len;
        }
        if (argsLen != reqLen - 36) die("request lengths do not add up");
        args = req + 36;
        wasm_val_t rc = WASM_INIT_VAL;
        wasm_val_vec_t in = WASM_ARRAY_VEC(a), out = { 1, &rc };
        resultLen = 0;
        if (wasm_func_call(render, &in, &out)) {
            printf("trap %s\n", argv[r + 1]);
            return 3;
        }
        FILE *f = fopen(argv[r + 1], "wb");
        if (!f || fwrite(result, 1, resultLen, f) != resultLen) die(argv[r + 1]);
        fclose(f);
        printf("rc %d %s\n", rc.of.i32, argv[r + 1]);
        fflush(stdout);
        free(req);
    }
    return 0;
}
