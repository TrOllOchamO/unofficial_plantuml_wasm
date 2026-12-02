// PROVENANCE: linking shim (java.awt.geom OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for java.awt.geom.Point2D.
 *
 * FontDesignMetrics / Font.defaultLineMetrics / StrikeMetrics only need
 * Point2D.Float (and Point2D.Double for a couple of branches that never
 * fire on our baseline-text path). Point2D is used to hold a baseline
 * offset or strikethrough-offset vector - never transformed, just read.
 * Upstream OpenJDK's Point2D is ~430 LOC; this stub covers the shape
 * those classes use.
 */
package org.plantumlwasm.shim.java_awt_geom;

public abstract class Point2D {
    public abstract double getX();
    public abstract double getY();
    public abstract void setLocation(double x, double y);

    public void setLocation(Point2D p) {
        setLocation(p.getX(), p.getY());
    }

    public static double distance(double x1, double y1, double x2, double y2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        return Math.sqrt(dx * dx + dy * dy);
    }

    public double distance(Point2D p) {
        return distance(getX(), getY(), p.getX(), p.getY());
    }

    /** VERBATIM java.awt.geom.Point2D (jdk21): equals by VALUE (getX/getY).
     *  Without this override, ShapePoint (ditaa, extends Point2D.Float) fell
     *  back to Object.equals IDENTITY -> the `endPoint.equals(startPoint)`
     *  corner case of ShapeEdge.touchesWith never filtered ADJACENT
     *  collinear edges -> separateCommonEdges moved the whole OUTLINE inward
     *  by 2 px (case ditaa-008, stuck grid). The instanceof on the shim type
     *  is safe HERE: this class is served via mapPackageHierarchy,
     *  ClassRefsRenamer remaps its internal constants (unlike
     *  org.plantumlwasm.* code outside the shim, see the cross-worlds
     *  pitfall). */
    @Override
    public boolean equals(Object obj) {
        if (obj instanceof Point2D) {
            Point2D p2d = (Point2D) obj;
            return (getX() == p2d.getX()) && (getY() == p2d.getY());
        }
        return super.equals(obj);
    }

    /** VERBATIM java.awt.geom.Point2D.hashCode (jdk21) - consistent with equals. */
    @Override
    public int hashCode() {
        long bits = java.lang.Double.doubleToLongBits(getX());
        bits ^= java.lang.Double.doubleToLongBits(getY()) * 31;
        return (((int) bits) ^ ((int) (bits >> 32)));
    }

    protected Point2D() {}

    public static class Float extends Point2D implements java.io.Serializable {
        private static final long serialVersionUID = -2870572449815403710L;
        public float x;
        public float y;

        public Float() {}
        public Float(float x, float y) { this.x = x; this.y = y; }

        @Override public double getX() { return x; }
        @Override public double getY() { return y; }

        @Override
        public void setLocation(double x, double y) {
            this.x = (float) x;
            this.y = (float) y;
        }

        public void setLocation(float x, float y) {
            this.x = x;
            this.y = y;
        }
    }

    public static class Double extends Point2D implements java.io.Serializable {
        private static final long serialVersionUID = 6150783262733311327L;
        public double x;
        public double y;

        public Double() {}
        public Double(double x, double y) { this.x = x; this.y = y; }

        @Override public double getX() { return x; }
        @Override public double getY() { return y; }

        @Override
        public void setLocation(double x, double y) {
            this.x = x;
            this.y = y;
        }
    }
}
