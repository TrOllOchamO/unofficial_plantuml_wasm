// PROVENANCE: our own build tool. Category: GLUE (test).
// Source-launch: `java MakeJpegSeeds.java <OUT_DIR>`.
//
// Emits deterministic JPEG seeds through the host JDK's ImageIO (the same
// Temurin family as the reference CLI, whose native encoder is the same
// libjavajpeg tree we vendor): baseline color at two qualities, grayscale,
// progressive, 1x1, and a larger noisy photo-like image. Consumed by
// vectors-main.c as accepted-and-decodable ground truth.

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

public final class MakeJpegSeeds {

    static BufferedImage image(int w, int h, int type, long mix) {
        BufferedImage img = new BufferedImage(w, h, type);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                long v = (x * 2654435761L + y * 40503L + mix) & 0xFFFFFF;
                img.setRGB(x, y, (int) v);
            }
        return img;
    }

    static void write(File out, BufferedImage img, Float quality, boolean progressive)
            throws Exception {
        Iterator<ImageWriter> it = ImageIO.getImageWritersByFormatName("jpg");
        ImageWriter w = it.next();
        ImageWriteParam p = w.getDefaultWriteParam();
        if (quality != null) {
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(quality);
        }
        if (progressive) p.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
        try (ImageOutputStream os = ImageIO.createImageOutputStream(out)) {
            w.setOutput(os);
            w.write(null, new IIOImage(img, null, null), p);
        }
        w.dispose();
        System.out.println("wrote " + out + " (" + out.length() + " o)");
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        dir.mkdirs();
        BufferedImage rgb = image(97, 61, BufferedImage.TYPE_INT_RGB, 7);
        BufferedImage gray = image(64, 48, BufferedImage.TYPE_BYTE_GRAY, 13);
        BufferedImage big = image(640, 400, BufferedImage.TYPE_INT_RGB, 42);
        BufferedImage one = image(1, 1, BufferedImage.TYPE_INT_RGB, 3);
        write(new File(dir, "seed-00.jpg"), rgb, 0.75f, false);
        write(new File(dir, "seed-01.jpg"), rgb, 0.98f, false);
        write(new File(dir, "seed-02.jpg"), gray, 0.80f, false);
        write(new File(dir, "seed-03.jpg"), rgb, 0.75f, true);
        write(new File(dir, "seed-04.jpg"), big, 0.60f, false);
        write(new File(dir, "seed-05.jpg"), one, null, false);
        write(new File(dir, "seed-06.jpg"), big, 0.60f, true);
        write(new File(dir, "seed-07.jpg"), gray, 0.80f, true);
    }
}
