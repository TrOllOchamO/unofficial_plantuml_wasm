// PROVENANCE: in-house harness (verification vs the host JDK). Category: GLUE (test).
// HARNESS: checks that the IN-HOUSE non-AA scan fill (same algo as
// RasterGraphics2D.rasterizeStrokeNoAA) == the JDK's g.draw(AA OFF), without
// depending on Path2D.contains.
import org.plantumlwasm.shim.sun_java2d.marlin.MarlinStroke;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

public class verify_dash_noaa {
    static int W = 260, H = 360;

    static int[] realDrawNoAA(Shape s, BasicStroke bs) {
        BufferedImage bi = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = bi.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_NORMALIZE);
        g.setColor(new Color(255,255,255,255));
        g.setStroke(bs);
        g.draw(s);
        g.dispose();
        int[] m = new int[W*H];
        for (int y=0;y<H;y++) for (int x=0;x<W;x++) m[y*W+x]=(bi.getRGB(x,y)>>>24)&0xff;
        return m;
    }

    static int[] mineNoAA(Shape s, BasicStroke bs) {
        Path2D.Double contour = MarlinStroke.stroke(s, null, bs.getLineWidth(),
            bs.getEndCap(), bs.getLineJoin(), bs.getMiterLimit(),
            bs.getDashArray(), bs.getDashPhase(), true);
        PathIterator pi = contour.getPathIterator(null, 0.1);
        double[] ex0=new double[64],ey0=new double[64],ex1=new double[64],ey1=new double[64]; int nE=0;
        double[] c=new double[6]; double sx=0,sy=0,px=0,py=0;
        double minX=1e18,minY=1e18,maxX=-1e18,maxY=-1e18;
        for(;!pi.isDone();pi.next()){
            int t=pi.currentSegment(c); double nx,ny;
            if(t==PathIterator.SEG_MOVETO){sx=px=c[0];sy=py=c[1];continue;}
            else if(t==PathIterator.SEG_LINETO){nx=c[0];ny=c[1];}
            else if(t==PathIterator.SEG_CLOSE){nx=sx;ny=sy;}
            else continue;
            if(nE==ex0.length){int n=nE*2;ex0=java.util.Arrays.copyOf(ex0,n);ey0=java.util.Arrays.copyOf(ey0,n);ex1=java.util.Arrays.copyOf(ex1,n);ey1=java.util.Arrays.copyOf(ey1,n);}
            ex0[nE]=px;ey0[nE]=py;ex1[nE]=nx;ey1[nE]=ny;nE++;
            minX=Math.min(minX,Math.min(px,nx));maxX=Math.max(maxX,Math.max(px,nx));
            minY=Math.min(minY,Math.min(py,ny));maxY=Math.max(maxY,Math.max(py,ny));
            px=nx;py=ny;
        }
        int[] m=new int[W*H];
        if(nE==0) return m;
        int bx0=Math.max(0,(int)Math.floor(minX)-1),bx1=Math.min(W,(int)Math.ceil(maxX)+1);
        int by0=Math.max(0,(int)Math.floor(minY)-1),by1=Math.min(H,(int)Math.ceil(maxY)+1);
        for(int y=by0;y<by1;y++){double sampY=y+0.25;
          for(int x=bx0;x<bx1;x++){double sampX=x+0.25; int wind=0;
            for(int i=0;i<nE;i++){double y0=ey0[i],y1=ey1[i]; if(y0==y1)continue;
              if((y0<=sampY)==(y1<=sampY))continue;
              double xx=ex0[i]+(sampY-y0)/(y1-y0)*(ex1[i]-ex0[i]);
              if(xx>sampX) wind+=(y1>y0)?1:-1;}
            if(wind!=0) m[y*W+x]=255;}}
        return m;
    }

    static int run(String label, double x, double y1, double y2){
        Line2D life = new Line2D.Double(x, y1, x, y2);
        BasicStroke dash = new BasicStroke(0.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{1f,4f}, 0f);
        int[] real = realDrawNoAA(life, dash), mine = mineNoAA(life, dash);
        int diff=0; String first="";
        for (int i=0;i<real.length;i++) if (real[i]!=mine[i]){ if(diff<5) first+=String.format(" (%d,%d r=%d m=%d)",i%W,i/W,real[i],mine[i]); diff++; }
        System.out.printf("%-30s diff=%d%s%n", label, diff, first);
        return diff;
    }

    public static void main(String[] a){
        int t=0;
        t+=run("076 x=25",       25.0,      75.4297, 103.4297);
        t+=run("076 x=80.1094",  80.1094,   75.4297, 103.4297);
        t+=run("088 x=83.7197",  83.7197,   75.4297, 103.4297);
        t+=run("039 x=214.8877", 214.8877,  75.4297, 103.4297);
        t+=run("053 x=28 y74.3", 28.0,      74.2969, 102.2969);
        t+=run("039 x=28 long",  28.0,      132.5625,173.3672);
        System.out.println(t==0? "RESULT: 0 diffs, in-house non-AA == g.draw(AA OFF)" : "RESULT: "+t+" diffs");
    }
}
