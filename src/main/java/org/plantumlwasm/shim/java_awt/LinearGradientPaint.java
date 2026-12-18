// PROVENANCE: home-grown shim (java.awt.LinearGradientPaint API, minimal
// surface). Category: GLUE. 1.2026.6: DriverRectangleG2d.createLinearGradientPaint
// builds `new LinearGradientPaint(start, end, fractions, colors, cycleMethod)`
// for HColorLinearGradient (multi-stop gradient). Plain data carrier: the
// byte-exact raster rendering is only ported if the PNG corpus exercises it
// (RasterGraphics2D ignores unhandled Paints to date).
package org.plantumlwasm.shim.java_awt;

import org.plantumlwasm.shim.java_awt_geom.Point2D;

public final class LinearGradientPaint extends MultipleGradientPaint {

    private final float startX, startY, endX, endY;

    public LinearGradientPaint(Point2D start, Point2D end, float[] fractions, java.awt.Color[] colors) {
        this(start, end, fractions, colors, CycleMethod.NO_CYCLE);
    }

    public LinearGradientPaint(Point2D start, Point2D end, float[] fractions, java.awt.Color[] colors,
            CycleMethod cycleMethod) {
        super(fractions, colors, cycleMethod);
        this.startX = (float) start.getX(); this.startY = (float) start.getY();
        this.endX = (float) end.getX();     this.endY = (float) end.getY();
    }

    public Point2D getStartPoint() { return new Point2D.Float(startX, startY); }
    public Point2D getEndPoint()   { return new Point2D.Float(endX, endY); }
}
