/* PROVENANCE: our own code (build shim). Category: GLUE (build). See fontconfig.h.
 *
 * The pattern list carries ONLY FC_FILE + FC_INDEX for every font of the
 * embedded pack (see fontconfig.h): with no name strings on the patterns,
 * XeTeXFontMgr_FC's first pass matches nothing and its own "last resort"
 * (cachedAll) runs readNames() - FreeType + the ICU macintosh converter, the
 * SAME code that names fonts on the reference - over every listed font. The
 * name maps therefore hold the reference's own SFNT names and by-name font
 * lookups resolve identically. The pack mirrors the reference container's
 * fontconfig universe (fc-list: DejaVu core + Latin Modern + LM Math).
 * The native build has no pack (weak hooks absent): empty list, as before. */
#include <stdlib.h>
#include <string.h>
#include "fontconfig/fontconfig.h"

__attribute__((__weak__)) unsigned texpack_count(void);
__attribute__((__weak__)) const char *texpack_name(unsigned i);

typedef struct { const char *file; } PatternReal;

static FcFontSet g_set;
static PatternReal *g_pats;

static int is_font(const char *n) {
    size_t l = strlen(n);
    return l > 4 && (strcmp(n + l - 4, ".otf") == 0 || strcmp(n + l - 4, ".ttf") == 0);
}

int FcGetVersion(void) { return FC_VERSION; }

FcBool FcInit(void) {
    if (g_set.fonts || !texpack_count) return FcTrue;
    unsigned n = texpack_count(), fonts = 0;
    for (unsigned i = 0; i < n; i++) if (is_font(texpack_name(i))) fonts++;
    g_pats = calloc(fonts ? fonts : 1, sizeof *g_pats);
    g_set.fonts = calloc(fonts ? fonts : 1, sizeof *g_set.fonts);
    for (unsigned i = 0; i < n; i++)
        if (is_font(texpack_name(i))) {
            g_pats[g_set.nfont].file = texpack_name(i);
            g_set.fonts[g_set.nfont] = (FcPattern *)&g_pats[g_set.nfont];
            g_set.nfont++;
        }
    g_set.sfont = g_set.nfont;
    return FcTrue;
}

FcConfig *FcConfigGetCurrent(void) { return (FcConfig *)&g_set; }
FcPattern *FcNameParse(const FcChar8 *name) { (void)name; return (FcPattern *)&g_set; }
FcObjectSet *FcObjectSetBuild(const char *first, ...) { (void)first; return (FcObjectSet *)&g_set; }
void FcObjectSetDestroy(FcObjectSet *os) { (void)os; }
void FcPatternDestroy(FcPattern *p) { (void)p; }

FcResult FcPatternGetInteger(const FcPattern *p, const char *o, int n, int *i) {
    if (p != (const FcPattern *)&g_set && strcmp(o, FC_INDEX) == 0 && n == 0) {
        *i = 0;   /* single-face OTF/TTF only in the pack (no collections) */
        return FcResultMatch;
    }
    return FcResultNoMatch;
}

FcResult FcPatternGetString(const FcPattern *p, const char *o, int n, FcChar8 **s) {
    if (p != (const FcPattern *)&g_set && strcmp(o, FC_FILE) == 0 && n == 0) {
        *s = (FcChar8 *)((const PatternReal *)p)->file;
        return FcResultMatch;
    }
    return FcResultNoMatch;   /* no name strings: forces the readNames last resort */
}

FcFontSet *FcFontList(FcConfig *c, FcPattern *p, FcObjectSet *os) {
    (void)c; (void)p; (void)os;
    FcInit();
    return &g_set;
}

void FcFontSetDestroy(FcFontSet *s) { (void)s; }
