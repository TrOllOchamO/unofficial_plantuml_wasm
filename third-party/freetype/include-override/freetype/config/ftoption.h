/* PROVENANCE: our own code (emcc bridge/shim for the vendored library). Category: GLUE. */
/*
 * Custom ftoption.h - wraps the upstream config and disables a handful of
 * features we don't need, eliminating the corresponding undefined-symbol
 * link errors against modules we excluded from ftmodule.h:
 *
 *   - TT_CONFIG_OPTION_GX_VAR_SUPPORT : OpenType / TrueType variations
 *     (named instances). DejaVu / Noto Emoji are static fonts ; nobody in
 *     plantuml uses variations. Disabling drops the FT_Set_Named_Instance
 *     dep from ttobjs.c.
 *
 *   - FT_CONFIG_OPTION_USE_ZLIB : the bundled gzip module (`src/gzip/`)
 *     used for WOFF1 compressed glyph data and embedded SVG. We only
 *     load raw .ttf, never WOFF or SVG-in-OT, so the FT_Gzip_Uncompress
 *     references in sfwoff.c / ttsvg.c become dead code we can drop.
 *
 *   - TT_CONFIG_OPTION_BDF : disables BDF charset name reading (only used
 *     by FT_Get_BDF_Charset_ID, which our shim doesn't expose).
 *
 * Other defines flow through unchanged - TT_USE_BYTECODE_INTERPRETER stays
 * on (default since FT 2.7), TT_INTERPRETER_VERSION stays at v40 (which
 * matches the libfreetype.so JDK 8+ on Debian/Ubuntu links against).
 */

#include_next <freetype/config/ftoption.h>

#undef TT_CONFIG_OPTION_GX_VAR_SUPPORT
#undef FT_CONFIG_OPTION_USE_ZLIB
#undef TT_CONFIG_OPTION_BDF
