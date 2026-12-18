// PROVENANCE: our code (home-grown driver). Category: GLUE (PDF port).
//
// Upstream UGraphicPdf (net.sourceforge.plantuml.openpdf) registers NO
// driver for UPixel: any diagram containing pixel art (salt <<...>>) throws
// UnsupportedOperationException in AbstractUGraphic.draw and produces a
// CRASH REPORT instead of the render (a real upstream limitation, see
// UGraphicPdf's registration: neither UPixel nor DriverPixel). This driver
// fills the gap to make a functional PDF module.
//
// Rendering MODELED on upstream DriverPixelSvg: a 0.5 x 0.5 square in the
// param.getColor() color (0.5 stroke). Registered via PatchPdfPixelDriver
// (ASM pass) on BOTH SIDES (wasm jar in-place + cli-overlay), hence
// byte-identical by construction (same code, same input).
package org.plantumlwasm.pdf;

import java.awt.Color;

import net.sourceforge.plantuml.klimt.ClipContainer;
import net.sourceforge.plantuml.klimt.UParam;
import net.sourceforge.plantuml.klimt.color.ColorMapper;
import net.sourceforge.plantuml.klimt.color.HColor;
import net.sourceforge.plantuml.klimt.drawing.UDriver;
import net.sourceforge.plantuml.klimt.shape.UPixel;
import net.sourceforge.plantuml.openpdf.PdfGraphics;

public class DriverPixelPdf implements UDriver<UPixel, PdfGraphics> {

    public DriverPixelPdf(ClipContainer clipContainer) {
    }

    public void draw(UPixel pixel, double x, double y, ColorMapper mapper, UParam param, PdfGraphics pdf) {
        final HColor hcolor = param.getColor();
        final Color color = hcolor.toColor(mapper).toAwtColor();
        pdf.setFillColor(color, hcolor.transparentFillBehavior());
        pdf.setStrokeColor(color);
        pdf.setStrokeWidth(0.5, null);
        pdf.pdfRectangle(x, y, 0.5, 0.5, 0, 0);
    }
}
