package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import javax.swing.JComponent;
import javax.swing.JWindow;

/** The window shown while the application starts. A click closes it. */
public final class Splash {
    public static final int WIDTH = 620, HEIGHT = 360;

    private final JWindow window = new JWindow();

    private Splash(String status, String version) {
        JComponent picture = new JComponent() {
            @Override
            protected void paintComponent(Graphics g) {
                Splash.paint((Graphics2D) g, status, version);
            }
        };
        picture.setPreferredSize(new Dimension(WIDTH, HEIGHT));
        picture.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                close();
            }
        });
        window.setContentPane(picture);
        window.setIconImages(AppIcon.images());
        window.pack();
        window.setLocationRelativeTo(null);
        window.setVisible(true);
        picture.paintImmediately(0, 0, WIDTH, HEIGHT); // the start-up that follows keeps the event thread busy
    }

    /**
     * Shows the splash screen.
     *
     * @param status what is going on, shown in the corner
     * @param version the application's version, or null when unknown
     */
    public static Splash show(String status, String version) {
        return new Splash(status, version);
    }

    public void close() {
        window.dispose();
    }

    /** Paints the splash screen in its fixed size at the origin. */
    public static void paint(Graphics2D g0, String status, String version) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);

        g.setPaint(new GradientPaint(0, 0, new Color(0x235A4C), WIDTH, HEIGHT, new Color(0x0E2620)));
        g.fillRect(0, 0, WIDTH, HEIGHT);

        // a board that fades in from the left, as if the position were only just taking shape
        double square = HEIGHT / 8.0;
        int files = (int) Math.ceil(WIDTH / square);
        for (int file = 0; file < files; file++) {
            float strength = Math.max(0, (file - files * 0.35f) / (files * 0.65f));
            for (int rank = 0; rank < 8; rank++) {
                if ((file + rank) % 2 == 0) {
                    g.setColor(new Color(1f, 1f, 1f, 0.11f * strength));
                    g.fill(new Rectangle2D.Double(WIDTH - (files - file) * square, rank * square, square, square));
                }
            }
        }

        int icon = 132, left = 52, top = 78;
        AppIcon.paint(g, left, top, icon);

        int textLeft = left + icon + 34;
        g.setColor(AppIcon.CREAM);
        // as large as fits between the icon and the right edge
        String name = "OpenChessDB";
        float size = 68;
        Font nameFont = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(size);
        try {
            double available = WIDTH - textLeft - 40;
            double width = nameFont.getStringBounds(name, g.getFontRenderContext()).getWidth();
            if (width > available) {
                nameFont = nameFont.deriveFont((float) (size * available / width));
            }
        } catch (RuntimeException | Error e) {
            // no fonts to measure with: the size as it is
        }
        g.setFont(nameFont);
        g.drawString(name, textLeft, top + 76);
        g.setColor(new Color(0xF0, 0xD9, 0xB5, 220));
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 20));
        g.drawString(t("splash.tagline"), textLeft + 3, top + 112);

        // the rank from the icon again, as the bottom edge
        int strip = 6;
        double step = WIDTH / 16.0;
        for (int i = 0; i < 16; i++) {
            g.setColor(i % 2 == 0 ? AppIcon.WOOD_DARK : AppIcon.WOOD_LIGHT);
            g.fill(new Rectangle2D.Double(i * step, HEIGHT - strip, step, strip));
        }

        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        g.setColor(new Color(255, 255, 255, 170));
        FontMetrics metrics = g.getFontMetrics();
        int baseline = HEIGHT - strip - 16;
        if (status != null) {
            g.drawString(status, left, baseline);
        }
        if (version != null) {
            String text = t("splash.version", version);
            g.drawString(text, WIDTH - left - metrics.stringWidth(text), baseline);
        }
        g.setColor(new Color(0, 0, 0, 90));
        g.drawRect(0, 0, WIDTH - 1, HEIGHT - 1);
        g.dispose();
    }
}
