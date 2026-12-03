package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Chess960;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.concurrent.ThreadLocalRandom;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;

/** Asks for the start position of a new Chess960 game: one of the 960, by its number or drawn at random. */
final class Chess960Dialog {
    private Chess960Dialog() {}

    /** @return the number of the start position, or null if the user gave up */
    static Integer ask(Component parent) {
        JSpinner number = new JSpinner(new SpinnerNumberModel(random(), 0, Chess960.POSITIONS - 1, 1));
        FirstRank rank = new FirstRank();
        rank.show((Integer) number.getValue());
        number.addChangeListener(e -> rank.show((Integer) number.getValue()));
        JButton draw = new JButton(t("chess960.random"));
        draw.addActionListener(e -> number.setValue(random()));
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        top.add(new JLabel(t("chess960.number")));
        top.add(number);
        top.add(draw);
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.add(top, BorderLayout.NORTH);
        p.add(rank, BorderLayout.CENTER);
        Object[] options = {t("newGame.start"), t("swing.cancel")};
        int answer = JOptionPane.showOptionDialog(parent, p, t("chess960.title"), JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        return answer == 0 ? (Integer) number.getValue() : null;
    }

    private static int random() {
        return ThreadLocalRandom.current().nextInt(Chess960.POSITIONS);
    }

    /** White's first rank of a start position, drawn as on the board. */
    static final class FirstRank extends JPanel {
        private static final int SQUARE = 44;
        private final PieceRenderer pieces = new PieceRenderer();
        private String rank = Chess960.firstRank(Chess960.STANDARD);

        FirstRank() {
            setPreferredSize(new Dimension(8 * SQUARE, SQUARE));
        }

        void show(int number) {
            rank = Chess960.firstRank(number);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            int left = (getWidth() - 8 * SQUARE) / 2;
            for (int f = 0; f < 8; f++) {
                g.setColor(f % 2 == 0 ? new Color(0xB58863) : new Color(0xF0D9B5)); // a1 is dark
                g.fillRect(left + f * SQUARE, 0, SQUARE, SQUARE);
                pieces.paint((Graphics2D) g, "PNBRQK".indexOf(rank.charAt(f)) + 1, left + f * SQUARE, 0, SQUARE);
            }
        }
    }
}
