package cz.technecium.openchessdb.ui;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * The application's icon: a pawn on its rank of the board. It is drawn rather than shipped as images,
 * so it is sharp at every size and needs neither files nor fonts.
 */
public final class AppIcon {
    static final Color GREEN_TOP = new Color(0x2E7361), GREEN_BOTTOM = new Color(0x153A30);
    static final Color CREAM = new Color(0xFAF3E3);
    static final Color WOOD_LIGHT = new Color(0xF0D9B5), WOOD_DARK = new Color(0xB58863);

    private static final int[] SIZES = {16, 20, 24, 32, 40, 48, 64, 128, 256};
    private static final Shape PAWN = pawn();

    private AppIcon() {}

    /** The icon in the sizes window systems ask for (title bar, task switcher, ...). */
    public static List<Image> images() {
        List<Image> images = new ArrayList<>();
        for (int size : SIZES) {
            images.add(image(size));
        }
        return images;
    }

    public static BufferedImage image(int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        paint(g, 0, 0, size);
        g.dispose();
        return image;
    }

    /** Paints the icon into the square of the given size at (x, y). */
    public static void paint(Graphics2D g0, double x, double y, double size) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.translate(x, y);
        g.scale(size, size); // from here on the icon is the unit square

        Shape tile = new RoundRectangle2D.Double(0, 0, 1, 1, 0.44, 0.44);
        g.setPaint(new GradientPaint(0, 0, GREEN_TOP, 0, 1, GREEN_BOTTOM));
        g.fill(tile);

        // the rank the pawn stands on: four squares of the board along the bottom edge
        Shape before = g.getClip();
        g.clip(tile);
        double top = 0.75;
        for (int i = 0; i < 4; i++) {
            g.setColor(i % 2 == 0 ? WOOD_DARK : WOOD_LIGHT);
            g.fill(new Rectangle2D.Double(i * 0.25, top, 0.25, 1 - top));
        }
        g.setPaint(new GradientPaint(0, (float) top, new Color(0, 0, 0, 70), 0, (float) top + 0.07f, new Color(0, 0, 0, 0)));
        g.fill(new Rectangle2D.Double(0, top, 1, 0.07));
        g.setClip(before);

        // the pawn, with a soft shadow so that it stands out from the board even at 16 pixels
        AffineTransform place = AffineTransform.getTranslateInstance(0, -0.045);
        Shape pawn = place.createTransformedShape(PAWN);
        g.setColor(new Color(0, 0, 0, 55));
        g.fill(AffineTransform.getTranslateInstance(0.012, 0.022).createTransformedShape(pawn));
        g.setColor(CREAM);
        g.fill(pawn);
        g.dispose();
    }

    /** A pawn's silhouette in the unit square, standing on y = 0.84. */
    private static Shape pawn() {
        Area pawn = new Area(new Ellipse2D.Double(0.365, 0.155, 0.27, 0.27)); // head
        pawn.add(new Area(new Ellipse2D.Double(0.325, 0.405, 0.35, 0.085))); // collar
        Path2D body = new Path2D.Double();
        body.moveTo(0.435, 0.44);
        body.curveTo(0.435, 0.58, 0.36, 0.66, 0.295, 0.75);
        body.lineTo(0.705, 0.75);
        body.curveTo(0.64, 0.66, 0.565, 0.58, 0.565, 0.44);
        body.closePath();
        pawn.add(new Area(body));
        pawn.add(new Area(new RoundRectangle2D.Double(0.225, 0.735, 0.55, 0.105, 0.09, 0.09))); // foot
        return pawn;
    }
}
