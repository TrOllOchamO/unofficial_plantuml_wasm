/* PROVENANCE: our own code (build shim). Category: GLUE (build).
 * Minimal fontconfig API surface for XeTeXFontMgr_FC.cpp (the ONLY user):
 * the embedded engine has no system font database, so the name-based font
 * lookup ("Latin Modern Roman") sees an EMPTY font list and XeTeX reports
 * "font not found" loudly. File-based lookups ("[lmroman10-regular]"), the
 * ones LaTeX's TU encoding uses, go through kpathsea and never touch this. */
#ifndef PLANTUML_WASM_FCSTUB_H
#define PLANTUML_WASM_FCSTUB_H
#ifdef __cplusplus
extern "C" {
#endif
#define FC_MAJOR 2
#define FC_MINOR 15
#define FC_REVISION 0
#define FC_VERSION ((FC_MAJOR * 10000) + (FC_MINOR * 100) + FC_REVISION)
typedef unsigned char FcChar8;
typedef int FcBool;
#define FcTrue 1
#define FcFalse 0
#define FC_FAMILY     "family"
#define FC_STYLE      "style"
#define FC_SLANT      "slant"
#define FC_WEIGHT     "weight"
#define FC_WIDTH      "width"
#define FC_FILE       "file"
#define FC_INDEX      "index"
#define FC_FULLNAME   "fullname"
#define FC_FONTFORMAT "fontformat"
typedef enum { FcResultMatch, FcResultNoMatch, FcResultTypeMismatch, FcResultNoId, FcResultOutOfMemory } FcResult;
typedef struct _FcConfig FcConfig;
typedef struct _FcPattern FcPattern;
typedef struct _FcObjectSet FcObjectSet;
typedef struct _FcFontSet { int nfont; int sfont; FcPattern **fonts; } FcFontSet;
int FcGetVersion(void);
FcBool FcInit(void);
FcConfig *FcConfigGetCurrent(void);
FcPattern *FcNameParse(const FcChar8 *name);
FcObjectSet *FcObjectSetBuild(const char *first, ...);
void FcObjectSetDestroy(FcObjectSet *os);
void FcPatternDestroy(FcPattern *p);
FcResult FcPatternGetInteger(const FcPattern *p, const char *object, int n, int *i);
FcResult FcPatternGetString(const FcPattern *p, const char *object, int n, FcChar8 **s);
FcFontSet *FcFontList(FcConfig *config, FcPattern *p, FcObjectSet *os);
void FcFontSetDestroy(FcFontSet *s);
#ifdef __cplusplus
}
#endif
#endif
