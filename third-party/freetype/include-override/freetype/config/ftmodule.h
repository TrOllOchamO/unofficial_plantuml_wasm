/* PROVENANCE: our own code (emcc bridge/shim for the vendored library). Category: GLUE. */
/*
 * Minimal FreeType module list - overrides include/freetype/config/ftmodule.h
 * via -I before the upstream include path. For our use case we only need :
 *
 *   tt_driver_class      : TrueType driver (ttinterp.c bytecode hinting +
 *                           glyph loading)
 *   sfnt_module_class    : SFNT parser (head, hhea, hmtx, cmap, glyf, kern)
 *   psnames_module_class : PostScript / Adobe Glyph List name resolution.
 *                           Required by sfnt's `tt_face_build_cmaps` to
 *                           tag charmap subtables with FT_ENCODING_*.
 *                           Without it cmap subtables get encoding=0 and
 *                           FT_Get_Char_Index returns 0 for every codepoint.
 *                           (Not documented in any upstream module README -
 *                           caught empirically on 2026-05-03 when a minimal
 *                           sfnt+tt-only build returned gid=0 for every
 *                           codepoint of every string.)
 *
 * Everything else (autofit, raster, smooth, cff, type1, bdf, pcf, sdf,
 * svg, gxvalid, otvalid, cid, pfr, type42, winfonts, cache, gzip, lzw,
 * bzip2) is dead weight for our use case (we never rasterize, we never
 * load non-TTF formats).
 */

FT_USE_MODULE( FT_Module_Class,     psnames_module_class )
FT_USE_MODULE( FT_Module_Class,     sfnt_module_class )
FT_USE_MODULE( FT_Driver_ClassRec,  tt_driver_class )
/* OTF/CFF (task otf-parity, 2026-07-28) : the JDK routes OpenType-CFF user
 * fonts through its bundled FreeType cff driver (+ psaux charstrings +
 * pshinter). Same three modules here so OTTO faces load through the SAME
 * pipeline as TTF ones (metrics AND raster). */
FT_USE_MODULE( FT_Driver_ClassRec,  cff_driver_class )
FT_USE_MODULE( FT_Module_Class,     psaux_module_class )
FT_USE_MODULE( FT_Module_Class,     pshinter_module_class )
FT_USE_MODULE( FT_Renderer_Class,   ft_smooth_renderer_class )
FT_USE_MODULE( FT_Renderer_Class,   ft_raster1_renderer_class )
/* Auto-hinter (task math-inline, 2026-08-25) : the jlatexmath TeX TTFs
 * (FontForge-generated) carry NO TrueType instructions (no fpgm/prep/cvt).
 * On such fonts FT_LOAD_DEFAULT falls back to the AUTOHINTER in the JDK's
 * bundled FreeType - without this module our hinted path silently rendered
 * them UNhinted (fuzzy bottom row on every glyph vs the CLI refs). Fonts
 * WITH native instructions (DejaVu corpus) never reach autofit. */
FT_USE_MODULE( FT_Module_Class,     autofit_module_class )
