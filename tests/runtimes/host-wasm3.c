// PROVENANCE: our own code (test host). Category: GLUE (tests).
//
// Host of plantuml.wasm on wasm3, same interface as host-wasm-c-api.c
// (driven by tests/RuntimeCases.java):
//
//   host <plantuml.wasm> <request> <output> [<request> <output> ...]

#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "wasm3.h"

static IM3Module module;
static uint32_t memoryIndex;
static uint8_t *args;
static size_t argsLen;
static uint8_t *result;
static size_t resultLen;

static void die(const char *what, const char *why) {
    fprintf(stderr, "error: %s%s%s\n", what, why ? ": " : "", why ? why : "");
    exit(1);
}

static uint8_t *readAll(const char *path, size_t *len) {
    FILE *f = fopen(path, "rb");
    if (!f) die(path, NULL);
    fseek(f, 0, SEEK_END);
    *len = (size_t)ftell(f);
    rewind(f);
    uint8_t *b = malloc(*len ? *len : 1);
    if (fread(b, 1, *len, f) != *len) die(path, NULL);
    fclose(f);
    return b;
}

static uint32_t u32le(const uint8_t *p) {
    return (uint32_t)p[0] | (uint32_t)p[1] << 8 | (uint32_t)p[2] << 16 | (uint32_t)p[3] << 24;
}

// The protocol addresses the exported "memory", which need not be the one
// wasm3 hands raw functions: look it up by index.
static m3ApiRawFunction(writeArgs) {
    m3ApiGetArg(uint32_t, ptr);
    size_t size;
    uint8_t *mem = m3_GetMemory(module, &size, memoryIndex);
    if ((size_t)ptr + argsLen > size) m3ApiTrap(m3Err_trapOutOfBoundsMemoryAccess);
    memcpy(mem + ptr, args, argsLen);
    m3ApiSuccess();
}

static m3ApiRawFunction(sendResult) {
    m3ApiGetArg(uint32_t, ptr);
    m3ApiGetArg(uint32_t, len);
    size_t size;
    uint8_t *mem = m3_GetMemory(module, &size, memoryIndex);
    if ((size_t)ptr + len > size) m3ApiTrap(m3Err_trapOutOfBoundsMemoryAccess);
    free(result);
    result = malloc(len ? len : 1);
    memcpy(result, mem + ptr, len);
    resultLen = len;
    m3ApiSuccess();
}

static void check(M3Result r, const char *what) {
    if (r) die(what, r);
}

int main(int argc, char **argv) {
    if (argc < 4 || argc % 2) die("usage: host <wasm> <request> <output> [<request> <output> ...]", NULL);
    printf("version %s\n", M3_VERSION);
    fflush(stdout);
    size_t wasmLen;
    uint8_t *wasm = readAll(argv[1], &wasmLen);
    IM3Environment env = m3_NewEnvironment();
    IM3Runtime runtime = m3_NewRuntime(env, 64 * 1024 * 1024, NULL);
    check(m3_ParseModule(env, &module, wasm, (uint32_t)wasmLen), "parse");
    check(m3_LoadModule(runtime, module), "load");
    check(m3_LinkRawFunction(module, "typst_env", "wasm_minimal_protocol_write_args_to_buffer", "v(i)", writeArgs), "link");
    check(m3_LinkRawFunction(module, "typst_env", "wasm_minimal_protocol_send_result_to_host", "v(ii)", sendResult), "link");
    check(m3_FindExportedMemory(module, "memory", &memoryIndex), "memory export");
    check(m3_RunStart(module), "start");
    IM3Function render;
    check(m3_FindFunction(&render, runtime, "render"), "render export");

    for (int r = 2; r < argc; r += 2) {
        size_t reqLen;
        uint8_t *req = readAll(argv[r], &reqLen);
        if (reqLen < 36) die(argv[r], "short request");
        int32_t a[9];
        const void *ap[9];
        argsLen = 0;
        for (int i = 0; i < 9; i++) {
            a[i] = (int32_t)u32le(req + 4 * i);
            ap[i] = &a[i];
            argsLen += (uint32_t)a[i];
        }
        if (argsLen != reqLen - 36) die(argv[r], "request lengths do not add up");
        args = req + 36;
        resultLen = 0;
        if (m3_Call(render, 9, ap)) {
            printf("trap %s\n", argv[r + 1]);
            return 3;
        }
        int32_t rc;
        const void *rp[1] = { &rc };
        check(m3_GetResults(render, 1, rp), "render result");
        FILE *f = fopen(argv[r + 1], "wb");
        if (!f || fwrite(result, 1, resultLen, f) != resultLen) die(argv[r + 1], NULL);
        fclose(f);
        printf("rc %d %s\n", rc, argv[r + 1]);
        fflush(stdout);
        free(req);
    }
    return 0;
}
