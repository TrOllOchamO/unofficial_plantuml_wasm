// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/font/FontUtilities.java sha256:94bfdaf862f5c1fe [nodiff: parts ported]
// PROVENANCE: linking shim (OpenJDK21 sun.font signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for sun.font.FontUtilities.
 *
 * FontDesignMetrics / FontLineMetrics call:
 *   - getFont2D(Font) : returns the Font2D for a Font
 *   - isComplexText(char[], int, int) : controls whether Font.getStringBounds
 *     goes through the fast FontDesignMetrics path or falls back to TextLayout
 *   - isNonSimpleChar(char) : per-char variant
 *
 * On our path the font is always DejaVu Sans ASCII-only, so both complexity
 * predicates return false and the fast path runs. FontAccess is set up
 * once at class-init so getFont2D can resolve a Font instance to a Font2D.
 */
/*
 * Copyright (c) 2008, 2025, Oracle and/or its affiliates. All rights reserved.
 * Modifications Copyright (c) 2025, 2026, the plantuml-wasm contributors.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */
package org.plantumlwasm.shim.sun_font;

import org.plantumlwasm.shim.java_awt.Font;

public final class FontUtilities {

    private FontUtilities() {}

    /** Package-private to tie the class-init to when Font is first loaded.
     *  Set by FontAccess.setFontAccess(...). Populated by our SfntlyFont2D
     *  static initializer so getFont2D returns a real Font2D instance. */
    static FontAccess fontAccess;

    /** Eagerly touch SfntlyFont2D.INSTANCE so the class-init registers a
     *  FontAccess on the first Font.getStringBounds call (or earlier, if
     *  FontUtilities is referenced first - which is the typical render
     *  path). Direct reference rather than Class.forName, which TeaVM
     *  WASI can't invoke (Class.initializeImpl is a native stub). */
    private static final Object SFNTLY_KEEPALIVE =
            org.plantumlwasm.shim.sun_font.SfntlyFont2D.INSTANCE;

    public static Font2D getFont2D(Font font) {
        // TeaVM DCE appears to erase the static-initializer side-effects in
        // SfntlyFont2D, so we skip the FontAccess indirection entirely and
        // return the singleton directly. The original OpenJDK pattern only
        // exists to let the font manager be swapped out for different
        // platforms - under wasm there's exactly one Font2D, so the
        // indirection buys nothing.
        return org.plantumlwasm.shim.sun_font.SfntlyFont2D.INSTANCE;
    }

    public static final int MIN_LAYOUT_CHARCODE = 0x0300;
    public static final int MAX_LAYOUT_CHARCODE = 0x206F;

    /** VERBATIM sun.font.FontUtilities.isComplexText (openjdk/jdk25u@
     *  jdk-25.0.5-ga). The old shadow approximated the ranges and started at
     *  0x0590, silently missing the combining diacriticals 0x0300-0x036F
     *  (NFD text measured/drawn per char instead of laid out). */
    public static boolean isComplexText(char[] chs, int start, int limit) {
        for (int i = start; i < limit; i++) {
            if (chs[i] < MIN_LAYOUT_CHARCODE) {
                continue;
            }
            else if (isNonSimpleChar(chs[i])) {
                return true;
            }
        }
        return false;
    }

    /** VERBATIM upstream isNonSimpleChar (complex code OR surrogate). */
    public static boolean isNonSimpleChar(char ch) {
        return isComplexCharCode(ch)
            || (ch >= 0xD800 && ch <= 0xDFFF);
    }

    /** VERBATIM sun.font.FontUtilities.isComplexCharCode (openjdk/jdk25u@
     *  jdk-25.0.5-ga), comments included. */
    public static boolean isComplexCharCode(int code) {

        if (code < MIN_LAYOUT_CHARCODE || code > MAX_LAYOUT_CHARCODE) {
            return false;
        }
        else if (code <= 0x036f) {
            // Trigger layout for combining diacriticals 0x0300->0x036f
            return true;
        }
        else if (code < 0x0590) {
            // No automatic layout for Greek, Cyrillic, Armenian.
             return false;
        }
        else if (code <= 0x06ff) {
            // Hebrew 0590 - 05ff
            // Arabic 0600 - 06ff
            return true;
        }
        else if (code < 0x0900) {
            return false; // Syriac and Thaana
        }
        else if (code <= 0x0e7f) {
            // if Indic, assume shaping for conjuncts, reordering:
            // 0900 - 097F Devanagari
            // 0980 - 09FF Bengali
            // 0A00 - 0A7F Gurmukhi
            // 0A80 - 0AFF Gujarati
            // 0B00 - 0B7F Oriya
            // 0B80 - 0BFF Tamil
            // 0C00 - 0C7F Telugu
            // 0C80 - 0CFF Kannada
            // 0D00 - 0D7F Malayalam
            // 0D80 - 0DFF Sinhala
            // 0E00 - 0E7F if Thai, assume shaping for vowel, tone marks
            return true;
        }
        else if (code <  0x0f00) {
            return false;
        }
        else if (code <= 0x0fff) { // U+0F00 - U+0FFF Tibetan
            return true;
        }
        else if (code < 0x10A0) {  // U+1000 - U+109F Myanmar
            return true;
        }
        else if (code < 0x1100) {
            return false;
        }
        else if (code < 0x11ff) { // U+1100 - U+11FF Old Hangul
            return true;
        }
        else if (code < 0x1780) {
            return false;
        }
        else if (code <= 0x17ff) { // 1780 - 17FF Khmer
            return true;
        }
        else if (code < 0x200c) {
            return false;
        }
        else if (code <= 0x200d) { //  zwj or zwnj
            return true;
        }
        else if (code >= 0x202a && code <= 0x202e) { // directional control
            return true;
        }
        else if (code >= 0x206a && code <= 0x206f) { // directional control
            return true;
        }
        return false;
    }

    public static boolean textLayoutIsCompatible(Font f) { return true; }

    public static boolean isLogicalFont(Font f) { return false; }

    /** Upstream uses these to avoid allocating a TextLayout for simple ASCII
     *  + latin-1 strings; we short-circuit to true always on our path. */
    public static boolean isSimpleString(Font f, String s) {
        return !isComplexText(s.toCharArray(), 0, s.length());
    }
}
