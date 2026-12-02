// PROVENANCE: OpenJDK port. Category: PORT.
// UPSTREAM: openjdk/jdk25u@jdk-25.0.2-ga src/java.desktop/share/native/libfontmanager/scriptMapping.c sha256: [nodiff: C-to-Java transposition]
/*
 * The JDK's Java-level script codes (sun.font.Script, ICU-layout indexes)
 * mapped to the equivalent HarfBuzz script tags, exactly the
 * ICU_to_Harfbuzz_ScriptCode[] table + getHBScriptCode() of
 * scriptMapping.c (HB_SCRIPT_* constants are their ISO 15924 tags).
 * HB_SCRIPT_INVALID = HB_TAG_NONE = 0.
 */
package org.plantumlwasm.shim.font;

public final class ScriptMapping {
    private ScriptMapping() {}

    private static int tag(String s) {
        return (s.charAt(0) << 24) | (s.charAt(1) << 16) | (s.charAt(2) << 8) | s.charAt(3);
    }

    private static final int[] ICU_TO_HARFBUZZ = {
        tag("Zyyy"),   /* 0  COMMON */
        tag("Zinh"),   /* 1  INHERITED */
        tag("Arab"),   /* 2  ARABIC */
        tag("Armn"),   /* 3  ARMENIAN */
        tag("Beng"),   /* 4  BENGALI */
        tag("Bopo"),   /* 5  BOPOMOFO */
        tag("Cher"),   /* 6  CHEROKEE */
        tag("Copt"),   /* 7  COPTIC */
        tag("Cyrl"),   /* 8  CYRILLIC */
        tag("Dsrt"),   /* 9  DESERET */
        tag("Deva"),   /* 10 DEVANAGARI */
        tag("Ethi"),   /* 11 ETHIOPIC */
        tag("Geor"),   /* 12 GEORGIAN */
        tag("Goth"),   /* 13 GOTHIC */
        tag("Grek"),   /* 14 GREEK */
        tag("Gujr"),   /* 15 GUJARATI */
        tag("Guru"),   /* 16 GURMUKHI */
        tag("Hani"),   /* 17 HAN */
        tag("Hang"),   /* 18 HANGUL */
        tag("Hebr"),   /* 19 HEBREW */
        tag("Hira"),   /* 20 HIRAGANA */
        tag("Knda"),   /* 21 KANNADA */
        tag("Kana"),   /* 22 KATAKANA */
        tag("Khmr"),   /* 23 KHMER */
        tag("Laoo"),   /* 24 LAO */
        tag("Latn"),   /* 25 LATIN */
        tag("Mlym"),   /* 26 MALAYALAM */
        tag("Mong"),   /* 27 MONGOLIAN */
        tag("Mymr"),   /* 28 MYANMAR */
        tag("Ogam"),   /* 29 OGHAM */
        tag("Ital"),   /* 30 OLD_ITALIC */
        tag("Orya"),   /* 31 ORIYA */
        tag("Runr"),   /* 32 RUNIC */
        tag("Sinh"),   /* 33 SINHALA */
        tag("Syrc"),   /* 34 SYRIAC */
        tag("Taml"),   /* 35 TAMIL */
        tag("Telu"),   /* 36 TELUGU */
        tag("Thaa"),   /* 37 THAANA */
        tag("Thai"),   /* 38 THAI */
        tag("Tibt"),   /* 39 TIBETAN */
        tag("Cans"),   /* 40 CANADIAN_SYLLABICS */
        tag("Yiii"),   /* 41 YI */
        tag("Tglg"),   /* 42 TAGALOG */
        tag("Hano"),   /* 43 HANUNOO */
        tag("Buhd"),   /* 44 BUHID */
        tag("Tagb"),   /* 45 TAGBANWA */
    };

    /** getHBScriptCode verbatim: out-of-range -> HB_SCRIPT_INVALID (0). */
    public static int hbScriptTag(int code) {
        if (code < 0 || code >= ICU_TO_HARFBUZZ.length) return 0;
        return ICU_TO_HARFBUZZ[code];
    }
}
