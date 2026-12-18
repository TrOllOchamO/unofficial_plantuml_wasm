/* PROVENANCE: our own code (emcc bridge/shim for the vendored library). Category: GLUE. */
/*
 * Custom ftstdlib.h - wraps the upstream config and replaces ft_setjmp /
 * ft_longjmp with no-ops under our standalone-wasm build.
 *
 * Why : emscripten with -sSTANDALONE_WASM=1 lowers C setjmp/longjmp to a
 * JS-side callback pair (env.invoke_vii + env._emscripten_throw_longjmp).
 * Our compile.sh pipeline strips all non-typst imports, replacing both
 * with no-ops in the final wasm. Net effect : setjmp always returns 0,
 * longjmp is a no-op that falls through.
 *
 * FreeType's sfnt/ttcmap.c uses setjmp/longjmp ONLY for cmap subtable
 * validation. When longjmp is a no-op, FT_INVALID_* sets valid->error
 * and tries to longjmp out, but execution continues into the rest of
 * the validate function, which may then read invalid bytes and corrupt
 * state. Worse, the post-validate check `if (!valid.validator.error)`
 * skips the cmap if any error was set, dropping perfectly valid cmaps
 * (we observed cmsy10 / cmex10 ending up with num_charmaps=1 instead
 * of 3 - Mac Roman cmap entirely missing).
 *
 * Workaround : make ft_setjmp return a non-zero value on the first
 * call, which makes FT_CMap_New skip the validation step entirely.
 * The cmap is then constructed unconditionally. Safe for our well-
 * formed JLM TTFs (we control the input set) and the DejaVu / Noto
 * builtins we ship. Untrusted user fonts would benefit from real
 * validation, but the user-fonts path in FontMetricsEmbed.applyUserFonts
 * runs through FT_New_Memory_Face anyway and FT will reject malformed
 * headers earlier.
 *
 * The skip is implemented via two macros that override the existing
 * #define ft_setjmp / ft_longjmp in upstream ftstdlib.h (we include
 * the upstream copy first, then undef + redef).
 */

#include_next <freetype/config/ftstdlib.h>

#undef  ft_setjmp
#undef  ft_longjmp

/*
 * Two consumers of ft_setjmp/ft_longjmp exist in our module set :
 *
 *   (a) sfnt/ttcmap.c - cmap subtable VALIDATION. Pattern :
 *         if ( ft_setjmp(...) == 0 ) validate(...) ;
 *       On a malformed subtable FT_INVALID_* sets valid->error and longjmps
 *       out. Under -sSTANDALONE_WASM the JS-side longjmp callback is stripped
 *       to a no-op (it would fall through and corrupt state - we observed
 *       cmsy10/cmex10 losing their Mac-Roman cmap). For (a) we therefore make
 *       ft_setjmp return NON-ZERO so the validate() branch is SKIPPED and
 *       FT_CMap_New runs unconditionally (safe for the well-formed TTFs we
 *       ship). Gated by FT_HACK_CMAP_SKIP_VALIDATE, set ONLY when compiling
 *       sfnt.c (see build-emcc.sh).
 *
 *   (b) smooth/ftgrays.c - the 8-bpp GREYSCALE rasterizer (PNG glyph gray).
 *       Pattern :  if ( ft_setjmp(ras.jump_buffer) == 0 ) render ; else
 *       error = Raster_Overflow ;  i.e. the setjmp==0 path is the NORMAL
 *       render, and the one longjmp (gray_find_cell) fires when the cell
 *       pool on the stack is full: upstream then renders the band again in
 *       halves. A large or complex glyph fills the pool (DejaVu Sans '@'
 *       from about 110 px). Without a real longjmp, execution would carry on
 *       past the pool and corrupt the cell lists (an endless render). So in
 *       that translation unit only (FT_GRAY_CELLS_ON_HEAP, set when
 *       compiling smooth.c, see build-emcc.sh) the overflow takes its new
 *       cell from the heap (ft_gray_extra_cell, shim-emcc.c) and the render
 *       goes on: the pool has no limit, and the coverage is the same as
 *       upstream's, since splitting a band does not change the cells. For
 *       (b) ft_setjmp MUST return ZERO, otherwise EVERY gray render returns
 *       Raster_Overflow (NORMAL render failing 0x62 while MONO worked).
 *
 * So the default is the CORRECT setjmp==0 semantics with a no-op longjmp,
 * sfnt.c gets the skip-validation override and smooth.c the heap cells.
 */
#ifdef FT_HACK_CMAP_SKIP_VALIDATE
#define ft_setjmp( buf )      (1)
#else
#define ft_setjmp( buf )      (0)
#endif

#ifdef FT_GRAY_CELLS_ON_HEAP
/* Expands inside gray_find_cell, where `cell` is the cell being added. */
void*  ft_gray_extra_cell( unsigned long  size );
#define ft_longjmp( buf, v )  \
          ((void) (buf), (void) (v), cell = (PCell) ft_gray_extra_cell( sizeof ( *cell ) ))
#else
#define ft_longjmp( buf, v )  ((void) (buf), (void) (v))
#endif
