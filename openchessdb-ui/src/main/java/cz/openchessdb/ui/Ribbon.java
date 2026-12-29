package cz.openchessdb.ui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.JTabbedPane;
import javax.swing.SwingConstants;
import javax.swing.UIManager;

/**
 * A ribbon: tabs, each holding captioned groups of large buttons with an icon above the text.
 *
 * <pre>
 * Ribbon ribbon = new Ribbon();
 * ribbon.tab("Home").group("Game")
 *         .button("Save", Ribbon.Glyph.SAVE, "Save the game (Ctrl+S)", this::save);
 * </pre>
 */
final class Ribbon extends JTabbedPane {
    /** The pictures the buttons can carry; drawn as line art so that no image files are needed. */
    enum Glyph {
        DATABASE_NEW, DATABASE_OPEN, IMPORT, GAME_NEW, SAVE, GAME_DATA, DELETE, SEARCH, COMMENT, PROMOTE, CUT, ENGINE, FLIP, LANGUAGE, FIGURINES, DATABASE_CLOSE, COPY, PASTE, START_STOP, ENGINES, ABOUT, THEME, FONT, ANNOTATE, UNCOMMENT, PROFILE, EXPORT, LOG, FILTER, PRINT, DIAGRAM, SOURCES, UPDATE, DUPLICATES, RESTORE, COMPACT, BROADCAST, SOUND, CLEAN, PLAY, MATCH, LESSON
    }

    Ribbon() {
        setFocusable(false);
    }

    Tab tab(String title) {
        Tab tab = new Tab();
        addTab(title, tab);
        return tab;
    }

    static final class Tab extends JPanel {
        private Tab() {
            super(new FlowLayout(FlowLayout.LEFT, 0, 0));
            setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        }

        Group group(String caption) {
            if (getComponentCount() > 0) {
                JSeparator line = new JSeparator(SwingConstants.VERTICAL);
                line.setPreferredSize(new java.awt.Dimension(9, 78));
                add(line);
            }
            Group group = new Group(caption);
            add(group);
            return group;
        }
    }

    static final class Group extends JPanel {
        private final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));

        private Group(String caption) {
            super(new BorderLayout(0, 0));
            // faded, in whatever that means in the theme of the moment
            JLabel label = cz.openchessdb.Theme.label(caption, () -> UIManager.getColor("Label.disabledForeground"));
            label.setHorizontalAlignment(SwingConstants.CENTER);
            label.setFont(label.getFont().deriveFont(label.getFont().getSize2D() - 1.5f));
            add(buttons, BorderLayout.CENTER);
            add(label, BorderLayout.SOUTH);
        }

        Group button(String text, Glyph glyph, String tip, Runnable action) {
            return add(text, new GlyphIcon(glyph, null), tip, action);
        }

        /** A button whose picture is a short text, e.g. an annotation symbol. */
        Group button(String text, String symbol, String tip, Runnable action) {
            return add(text, new GlyphIcon(null, symbol), tip, action);
        }

        /** A button that opens a menu under itself. */
        Group menuButton(String text, Glyph glyph, String tip, java.util.function.Supplier<javax.swing.JPopupMenu> menu) {
            add(text, new GlyphIcon(glyph, null), tip, () -> {});
            JButton b = (JButton) buttons.getComponent(buttons.getComponentCount() - 1);
            b.addActionListener(e -> menu.get().show(b, 0, b.getHeight()));
            return this;
        }

        /** A button with a symbol for a picture that opens a menu below itself. */
        Group menuButton(String text, String symbol, String tip, java.util.function.Supplier<javax.swing.JPopupMenu> menu) {
            add(text, new GlyphIcon(null, symbol), tip, () -> {});
            JButton b = (JButton) buttons.getComponent(buttons.getComponentCount() - 1);
            b.addActionListener(e -> menu.get().show(b, 0, b.getHeight()));
            return this;
        }

        private Group add(String text, Icon icon, String tip, Runnable action) {
            JButton b = new JButton(text, icon);
            b.setVerticalTextPosition(SwingConstants.BOTTOM);
            b.setHorizontalTextPosition(SwingConstants.CENTER);
            b.setToolTipText(tip);
            b.setFocusable(false);
            b.setMargin(new Insets(4, 6, 3, 6));
            b.putClientProperty("JButton.buttonType", "toolBarButton"); // FlatLaf: flat until hovered
            b.addActionListener(e -> action.run());
            buttons.add(b);
            return this;
        }
    }

    private static final class GlyphIcon implements Icon {
        private static final int SIZE = 28;
        private final Glyph glyph;
        private final String symbol;

        GlyphIcon(Glyph glyph, String symbol) {
            this.glyph = glyph;
            this.symbol = symbol;
        }

        @Override
        public int getIconWidth() {
            return SIZE;
        }

        @Override
        public int getIconHeight() {
            return SIZE;
        }

        @Override
        public void paintIcon(Component c, Graphics graphics, int x, int y) {
            // asked for at every paint, so the pictures follow a change of theme
            final Color INK = cz.openchessdb.Theme.ink(), ACCENT = cz.openchessdb.Theme.accent(),
                    WARN = cz.openchessdb.Theme.warning();
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.translate(x, y);
            if (symbol != null) {
                try {
                    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    g.setFont(c.getFont().deriveFont(Font.BOLD, 19f));
                    g.setColor(INK);
                    int w = g.getFontMetrics().stringWidth(symbol);
                    g.drawString(symbol, (SIZE - w) / 2f, 21f);
                } catch (RuntimeException | Error e) {
                    // no fonts: an empty picture
                }
                g.dispose();
                return;
            }
            g.scale(SIZE / 24.0, SIZE / 24.0); // the pictures are drawn in a 24 x 24 box
            g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(INK);
            switch (glyph) {
                case DATABASE_NEW -> {
                    cylinder(g);
                    plus(g, 18, 18);
                }
                case DATABASE_OPEN -> g.draw(path(3, 6, 9, 6, 11, 9, 21, 9, 21, 19, 3, 19, 3, 6));
                case IMPORT -> {
                    g.draw(path(4, 14, 4, 20, 20, 20, 20, 14));
                    g.setColor(ACCENT);
                    g.draw(new Line2D.Double(12, 3, 12, 14));
                    g.draw(path(8, 10, 12, 14, 16, 10));
                }
                case LOG -> { // a page of lines
                    page(g);
                    for (double line : new double[] {11, 14, 17}) {
                        g.draw(new Line2D.Double(9, line, 16, line));
                    }
                }
                case FILTER -> g.draw(path(3, 5, 21, 5, 14, 13, 14, 20, 10, 18, 10, 13, 3, 5)); // a funnel
                case SOURCES -> { // a cloud with an arrow coming down from it
                    g.draw(new java.awt.geom.Arc2D.Double(3, 8, 8, 8, 90, 180, java.awt.geom.Arc2D.OPEN));
                    g.draw(new java.awt.geom.Arc2D.Double(6, 3, 10, 10, 20, 160, java.awt.geom.Arc2D.OPEN));
                    g.draw(new java.awt.geom.Arc2D.Double(13, 7, 8, 9, -90, 180, java.awt.geom.Arc2D.OPEN));
                    g.setColor(ACCENT);
                    g.draw(new Line2D.Double(12, 11, 12, 21));
                    g.draw(path(8.5, 17.5, 12, 21, 15.5, 17.5));
                }
                case PRINT -> {
                    g.draw(path(7, 9, 7, 4, 17, 4, 17, 9));
                    g.draw(new RoundRectangle2D.Double(3, 9, 18, 8, 3, 3));
                    g.setColor(ACCENT);
                    g.draw(path(7, 14, 17, 14, 17, 20, 7, 20, 7, 14));
                }
                case DIAGRAM -> {
                    g.draw(new java.awt.geom.Rectangle2D.Double(4, 4, 16, 16));
                    g.setColor(ACCENT);
                    for (int i = 0; i < 16; i++) {
                        if ((i / 4 + i % 4) % 2 == 1) {
                            g.fill(new java.awt.geom.Rectangle2D.Double(4 + i % 4 * 4, 4 + i / 4 * 4, 4, 4));
                        }
                    }
                }
                case EXPORT -> {
                    g.draw(path(4, 14, 4, 20, 20, 20, 20, 14));
                    g.setColor(ACCENT);
                    g.draw(new Line2D.Double(12, 15, 12, 4));
                    g.draw(path(8, 8, 12, 4, 16, 8));
                }
                case GAME_NEW -> {
                    page(g);
                    plus(g, 12, 14);
                }
                case SAVE -> {
                    g.draw(path(4, 4, 17, 4, 20, 7, 20, 20, 4, 20, 4, 4));
                    g.draw(path(8, 20, 8, 13, 16, 13, 16, 20));
                    g.draw(path(8, 4, 8, 8, 14, 8, 14, 4));
                }
                case GAME_DATA -> {
                    page(g);
                    for (int y2 = 11; y2 <= 17; y2 += 3) {
                        g.draw(new Line2D.Double(9, y2, 16, y2));
                    }
                }
                case DELETE -> {
                    g.setColor(WARN);
                    g.draw(new Line2D.Double(5, 7, 19, 7));
                    g.draw(path(10, 7, 10, 4, 14, 4, 14, 7));
                    g.draw(path(7, 7, 8, 20, 16, 20, 17, 7));
                    g.draw(new Line2D.Double(10.5, 10, 10.5, 17));
                    g.draw(new Line2D.Double(13.5, 10, 13.5, 17));
                }
                case SEARCH -> {
                    g.draw(new Ellipse2D.Double(4, 4, 11, 11));
                    g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(new Line2D.Double(14, 14, 20, 20));
                }
                case COMMENT -> {
                    g.draw(new RoundRectangle2D.Double(3, 4, 18, 12, 4, 4));
                    g.draw(path(8, 16, 8, 20, 12, 16));
                    g.draw(new Line2D.Double(7, 8.5, 17, 8.5));
                    g.draw(new Line2D.Double(7, 11.5, 14, 11.5));
                }
                case ANNOTATE -> { // a comment that says "!"
                    g.draw(new RoundRectangle2D.Double(3, 4, 18, 12, 4, 4));
                    g.draw(path(8, 16, 8, 20, 12, 16));
                    g.setColor(ACCENT);
                    g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(new Line2D.Double(12, 6.8, 12, 10.4));
                    g.draw(new Line2D.Double(12, 13.3, 12, 13.4));
                }
                case PROFILE -> { // a person, and bars that say how they do
                    g.draw(new java.awt.geom.Ellipse2D.Double(5, 4, 7, 7));
                    g.draw(path(2.5, 20, 3.5, 15.5, 8.5, 14, 13.5, 15.5, 14.5, 20));
                    g.setColor(ACCENT);
                    g.draw(new Line2D.Double(18, 20, 18, 14));
                    g.draw(new Line2D.Double(21.5, 20, 21.5, 8));
                }
                case UNCOMMENT -> { // a comment crossed out
                    g.draw(new RoundRectangle2D.Double(3, 4, 18, 12, 4, 4));
                    g.draw(path(8, 16, 8, 20, 12, 16));
                    g.setColor(WARN);
                    g.draw(new Line2D.Double(9, 7, 15, 13));
                    g.draw(new Line2D.Double(15, 7, 9, 13));
                }
                case PROMOTE -> {
                    g.setColor(ACCENT);
                    g.draw(new Line2D.Double(12, 20, 12, 5));
                    g.draw(path(7, 10, 12, 5, 17, 10));
                }
                case ENGINE -> {
                    g.draw(new RoundRectangle2D.Double(7, 7, 10, 10, 2, 2));
                    for (double k : new double[] {10, 14}) { // the pins of a chip
                        g.draw(new Line2D.Double(k, 3.5, k, 7));
                        g.draw(new Line2D.Double(k, 17, k, 20.5));
                        g.draw(new Line2D.Double(3.5, k, 7, k));
                        g.draw(new Line2D.Double(17, k, 20.5, k));
                    }
                }
                case PLAY -> { // the triangle of a player, and the bar of its pause
                    g.setColor(ACCENT);
                    g.draw(path(5, 5, 14, 12, 5, 19, 5, 5));
                    g.draw(new Line2D.Double(18.5, 6, 18.5, 18));
                }
                case MATCH -> { // two that face each other
                    g.draw(path(3, 6, 10, 12, 3, 18, 3, 6));
                    g.setColor(ACCENT);
                    g.draw(path(21, 6, 14, 12, 21, 18, 21, 6));
                }
                case FLIP -> { // one arrow up, one down: the board turned around
                    g.draw(new Line2D.Double(8, 19, 8, 5));
                    g.draw(path(4.5, 8.5, 8, 5, 11.5, 8.5));
                    g.draw(new Line2D.Double(16, 5, 16, 19));
                    g.draw(path(12.5, 15.5, 16, 19, 19.5, 15.5));
                }
                case RESTORE -> { // a sheet, and an arrow that turns back
                    g.draw(path(13, 20, 5, 20, 5, 4, 15, 4, 15, 9));
                    g.setColor(ACCENT);
                    g.draw(new java.awt.geom.Arc2D.Double(10, 11, 9, 9, -120, 250, java.awt.geom.Arc2D.OPEN));
                    g.draw(path(9.5, 11, 10.5, 15, 14.5, 14));
                }
                case BROADCAST -> { // a mast that sends: waves to both sides of its top
                    g.draw(path(8, 21, 12, 10, 16, 21));
                    g.draw(new Line2D.Double(9.5, 17, 14.5, 17));
                    g.setColor(ACCENT);
                    g.fill(new java.awt.geom.Ellipse2D.Double(10.5, 6.5, 3, 3));
                    g.draw(new java.awt.geom.Arc2D.Double(7, 3, 10, 10, 125, 110, java.awt.geom.Arc2D.OPEN));
                    g.draw(new java.awt.geom.Arc2D.Double(7, 3, 10, 10, -55, 110, java.awt.geom.Arc2D.OPEN));
                    g.draw(new java.awt.geom.Arc2D.Double(3, -1, 18, 18, 135, 90, java.awt.geom.Arc2D.OPEN));
                    g.draw(new java.awt.geom.Arc2D.Double(3, -1, 18, 18, -45, 90, java.awt.geom.Arc2D.OPEN));
                }
                case LESSON -> { // the square cap of a graduate, its tassel hanging at the side
                    g.draw(path(2.5, 9, 12, 4.5, 21.5, 9, 12, 13.5, 2.5, 9));
                    g.draw(path(6.5, 11.2, 6.5, 16, 12, 19, 17.5, 16, 17.5, 11.2));
                    g.setColor(ACCENT);
                    g.draw(new Line2D.Double(21.5, 9, 21.5, 15));
                    g.fill(new java.awt.geom.Ellipse2D.Double(20.2, 15, 2.6, 3.4));
                }
                case CLEAN -> { // a broom
                    g.draw(new Line2D.Double(19, 3, 11.5, 10.5));
                    g.draw(path(8.5, 9.5, 14.5, 15.5, 12.5, 17.5, 6.5, 11.5, 8.5, 9.5));
                    g.setColor(ACCENT);
                    g.draw(new Line2D.Double(6.5, 13.5, 3.5, 17));
                    g.draw(new Line2D.Double(8.5, 15.5, 5.5, 19.5));
                    g.draw(new Line2D.Double(10.5, 17.5, 8, 21));
                }
                case COMPACT -> { // two arrows pressing a bar together
                    g.draw(new RoundRectangle2D.Double(4, 10, 16, 4, 2, 2));
                    g.setColor(ACCENT);
                    g.draw(new Line2D.Double(12, 2, 12, 7.5));
                    g.draw(path(9.5, 5, 12, 7.5, 14.5, 5));
                    g.draw(new Line2D.Double(12, 22, 12, 16.5));
                    g.draw(path(9.5, 19, 12, 16.5, 14.5, 19));
                }
                case DUPLICATES -> { // two sheets, one behind the other, and a tick: the copies seen to
                    g.draw(path(8, 7, 8, 3, 19, 3, 19, 15, 15, 15));
                    g.draw(path(4, 7, 15, 7, 15, 20, 4, 20, 4, 7));
                    g.setColor(ACCENT);
                    g.draw(path(6.5, 13.5, 9, 16, 12.5, 11));
                }
                case UPDATE -> { // an arrow going round, and where it leads: up
                    g.draw(new java.awt.geom.Arc2D.Double(4, 4, 16, 16, 20, 300, java.awt.geom.Arc2D.OPEN));
                    g.draw(path(15, 9.3, 19.5, 9.3, 19.5, 4.8));
                    g.setColor(ACCENT);
                    g.draw(new Line2D.Double(12, 16, 12, 9));
                    g.draw(path(9, 11.5, 12, 8.5, 15, 11.5));
                }
                case FONT -> { // a small letter A and a large one
                    g.draw(path(3, 20, 6.5, 11, 10, 20));
                    g.draw(new Line2D.Double(4.4, 16.5, 8.6, 16.5));
                    g.draw(path(10.5, 20, 15.5, 4.5, 20.5, 20));
                    g.draw(new Line2D.Double(12.3, 14.5, 18.7, 14.5));
                }
                case LANGUAGE -> { // a globe
                    g.draw(new Ellipse2D.Double(4, 4, 16, 16));
                    g.draw(new Ellipse2D.Double(8.5, 4, 7, 16));
                    g.draw(new Line2D.Double(4, 12, 20, 12));
                }
                case SOUND -> { // a loudspeaker with two waves
                    g.draw(path(4, 9.5, 8, 9.5, 12.5, 5.5, 12.5, 18.5, 8, 14.5, 4, 14.5, 4, 9.5));
                    g.draw(new java.awt.geom.Arc2D.Double(11, 8.5, 6, 7, -50, 100, java.awt.geom.Arc2D.OPEN));
                    g.draw(new java.awt.geom.Arc2D.Double(11, 5, 10, 14, -50, 100, java.awt.geom.Arc2D.OPEN));
                }
                case FIGURINES -> { // a pawn
                    g.draw(new Ellipse2D.Double(9, 3.5, 6, 6));
                    g.draw(path(10.3, 9.6, 7.5, 17.5, 16.5, 17.5, 13.7, 9.6));
                    g.draw(new Line2D.Double(5.5, 20.5, 18.5, 20.5));
                }
                case DATABASE_CLOSE -> {
                    cylinder(g);
                    g.setColor(WARN);
                    g.draw(new Line2D.Double(15.5, 15.5, 20.5, 20.5));
                    g.draw(new Line2D.Double(20.5, 15.5, 15.5, 20.5));
                }
                case COPY -> { // two sheets, one behind the other
                    g.draw(new RoundRectangle2D.Double(9, 8, 11, 13, 2, 2));
                    g.draw(path(15, 4.5, 15, 3, 4, 3, 4, 17, 6, 17));
                }
                case PASTE -> { // a clipboard with a sheet coming onto it
                    g.draw(path(8, 5, 5, 5, 5, 21, 19, 21, 19, 5, 16, 5));
                    g.draw(new RoundRectangle2D.Double(8, 3, 8, 4, 1.5, 1.5));
                    g.setColor(ACCENT);
                    g.draw(new Line2D.Double(12, 10, 12, 17));
                    g.draw(path(9, 14, 12, 17, 15, 14));
                }
                case START_STOP -> { // "play" and "pause"
                    g.draw(path(4, 6, 12, 12, 4, 18, 4, 6));
                    g.draw(new Line2D.Double(16, 6.5, 16, 17.5));
                    g.draw(new Line2D.Double(20, 6.5, 20, 17.5));
                }
                case ENGINES -> { // three sliders
                    double[] knob = {15, 8, 13};
                    for (int i = 0; i < 3; i++) {
                        double at = 6 + i * 6;
                        g.draw(new Line2D.Double(4, at, 20, at));
                        g.setColor(ACCENT);
                        g.fill(new Ellipse2D.Double(knob[i] - 2.2, at - 2.2, 4.4, 4.4));
                        g.setColor(INK);
                    }
                }
                case ABOUT -> { // an "i" in a circle
                    g.draw(new Ellipse2D.Double(3.5, 3.5, 17, 17));
                    g.draw(new Line2D.Double(12, 11, 12, 16.5));
                    g.fill(new Ellipse2D.Double(11, 6.8, 2, 2));
                }
                case THEME -> { // a crescent moon
                    java.awt.geom.Area moon = new java.awt.geom.Area(new Ellipse2D.Double(4, 4, 16, 16));
                    moon.subtract(new java.awt.geom.Area(new Ellipse2D.Double(9.5, 2, 14, 14)));
                    g.draw(moon);
                }
                case CUT -> {
                    g.setColor(WARN);
                    g.draw(new Line2D.Double(6, 6, 18, 18));
                    g.draw(new Line2D.Double(18, 6, 6, 18));
                }
            }
            g.dispose();
        }

        private static Path2D path(double... xy) {
            Path2D p = new Path2D.Double();
            p.moveTo(xy[0], xy[1]);
            for (int i = 2; i < xy.length; i += 2) {
                p.lineTo(xy[i], xy[i + 1]);
            }
            return p;
        }

        private static void page(Graphics2D g) {
            g.draw(path(6, 3, 15, 3, 19, 7, 19, 21, 6, 21, 6, 3));
            g.draw(path(15, 3, 15, 7, 19, 7));
        }

        private static void cylinder(Graphics2D g) {
            g.draw(new Ellipse2D.Double(4, 3, 14, 5));
            g.draw(new Line2D.Double(4, 5.5, 4, 16));
            g.draw(new Line2D.Double(18, 5.5, 18, 12));
            g.draw(new Arc2D.Double(4, 13.5, 14, 5, 180, 100, Arc2D.OPEN));
            g.draw(new Arc2D.Double(4, 8, 14, 5, 180, 180, Arc2D.OPEN));
        }

        private static void plus(Graphics2D g, double cx, double cy) {
            Color before = g.getColor();
            g.setColor(cz.openchessdb.Theme.accent());
            g.draw(new Line2D.Double(cx - 3, cy, cx + 3, cy));
            g.draw(new Line2D.Double(cx, cy - 3, cx, cy + 3));
            g.setColor(before);
        }
    }
}
