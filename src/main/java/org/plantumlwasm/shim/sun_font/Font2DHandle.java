// PROVENANCE: linking shim (OpenJDK21 sun.font signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for sun.font.Font2DHandle.
 *
 * OpenJDK's Font2DHandle is a tiny wrapper used by Font to survive a
 * cache eviction; Font holds a Font2DHandle rather than a direct Font2D
 * reference so the underlying Font2D can be GCed and re-created from
 * FontManager. We never evict strikes in the wasm build, so this is just
 * a link-compatible stub.
 */
package org.plantumlwasm.shim.sun_font;

public class Font2DHandle {
    public Font2D font2D;
    public Font2DHandle(Font2D font2D) { this.font2D = font2D; }
}
