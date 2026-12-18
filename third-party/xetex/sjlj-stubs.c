/* PROVENANCE: our own code (emcc build shim). Category: GLUE (build).
 * Symbol-form setjmp/longjmp for the no-EH xetex module: nosjlj.h turns the
 * CALL forms into macros, but libpng's png_jmpbuf() passes `longjmp` as a
 * FUNCTION POINTER (png_set_longjmp_fn), which otherwise becomes an unresolved
 * `env::longjmp` import. Both are dead in DVI mode; reaching them traps. */
#include <setjmp.h>
#include <stdlib.h>
#undef setjmp
#undef longjmp
int setjmp(jmp_buf env) { (void)env; return 0; }
_Noreturn void longjmp(jmp_buf env, int val) { (void)env; (void)val; abort(); }
