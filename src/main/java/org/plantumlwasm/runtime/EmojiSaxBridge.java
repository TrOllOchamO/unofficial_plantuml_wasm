// PROVENANCE: home-grown glue. Category: GLUE (wasm runtime, feature.emoji.parser axis).
//
// Builds the SAX parser for rendering the embedded EMOJIS, in place of the
// nano-parser (the Emoji overlay branches onto it when BuildConfig.
// EMOJI_PARSER_SAX is true - a flag resolved at build time: gradient set or
// feature.emoji.parser=sax). Needed for GRADIENT sets (Noto): the
// nano-parser ignores gradients (shapes rendered white), SvgSaxParser
// resolves them (radials FLATTENED to the 1st stop's color like the CLI,
// linears as real SVG gradients).
//
// The embedded emoji data are 36-system FRAGMENTS
// (FetchEmojiSet/EmojiDataGenerator contract, no <svg> tag): SvgSaxParser
// requires a well-formed document, so we wrap in <svg viewBox="0 0 36 36">
// - the same geometry as the nano-parser's "scale 36" assumption.
package org.plantumlwasm.runtime;

import java.util.List;

import net.sourceforge.plantuml.svg.parser.ISvgSpriteParser;
import net.sourceforge.plantuml.svg.parser.SvgSaxParser;

public final class EmojiSaxBridge {
    private EmojiSaxBridge() {}

    public static ISvgSpriteParser create(List<String> lines) {
        StringBuilder sb = new StringBuilder(
                "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 36 36\">");
        for (String line : lines)
            sb.append(line).append('\n');
        sb.append("</svg>");
        return new SvgSaxParser(sb.toString());
    }
}
