/* PROVENANCE: our own code (emcc build shim). Category: GLUE (build).
 * Forced-include for the whole xetex wasm build: NO setjmp/longjmp anywhere.
 * The only users are libpng's error handling (xetexdir/pngimage.c + pdftexdir, DEAD
 * path in DVI mode) and, formerly, our bridge's exit unwinding. Any real
 * setjmp turns emscripten's SUPPORT_LONGJMP into wasm EXCEPTION-HANDLING
 * opcodes, which wasmi (typst's interpreter) refuses to load ("exceptions
 * proposal not enabled") - killing the WHOLE plantuml.wasm. So: setjmp
 * always "returns 0" and longjmp aborts (loud trap if ever reached). */
#include <setjmp.h>
#include <stdlib.h>
#undef setjmp
#define setjmp(env) (0)
#undef longjmp
#define longjmp(env, val) abort()

/* web2c declares uexit() WEB2C_NORETURN (= __attribute__((__noreturn__)),
 * w2c/config.h:131-139), so clang emits `unreachable` right after the
 * uexit(0) that ends mainbody. The bridge makes THAT uexit(0) return (the
 * only way back to tex_measure without unwinding), which would then trap.
 * Neutralise the GNU spelling of the attribute for the whole web2c build;
 * C11 _Noreturn (musl's exit/abort) is a keyword and stays untouched. */
#define __noreturn__ __unused__

/* The bridge's exit()/uexit() RETURN in measure mode (no unwinding without
 * wasm-EH): the GNU spelling is neutralised above, but musl declares exit()
 * with the C11 _Noreturn KEYWORD, which would still plant `unreachable`
 * after every call site in web2c code. Neutralise it too (legal: _Noreturn
 * is not protected from macro definition; abort() merely loses call-site
 * DCE and still traps inside). */
#define _Noreturn
