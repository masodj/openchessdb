package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.db.chess.Board;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import javax.swing.JToggleButton;

/**
 * Sets up a position: a board to place pieces on, a palette of pieces, and the rest of what makes
 * a position - side to move, castling rights, en passant. The position can also be taken over
 * from elsewhere ({@link #setPosition}) or typed in as FEN.
 *
 * <p>On the board: click a square to put the selected piece there (again to take it off),
 * right-click to put the same piece of the other colour there, drag a piece to move it, drag it
 * off the board to remove it.
 */
final class PositionEditor extends JPanel {
    private static final Color LIGHT = new Color(0xF0D9B5), DARK = new Color(0xB58863);
    private static final int ERASE = 0;
    /** How many of the last positions are kept. */
    private static final int RECENT = 3;
    private final String[] epFiles = {t("pos.none"), "a", "b", "c", "d", "e", "f", "g", "h"};

    private final PieceRenderer renderer = new PieceRenderer();
    private final int[] pieces = new int[64];
    private int tool = Board.PAWN;
    private final SetupBoard board = new SetupBoard();
    private final JRadioButton whiteToMove = new JRadioButton(t("pos.white"), true), blackToMove = new JRadioButton(t("pos.black"));
    private final JCheckBox whiteShort = new JCheckBox(t("pos.castle.whiteShort")), whiteLong = new JCheckBox(t("pos.castle.whiteLong"));
    private final JCheckBox chess960 = new JCheckBox(t("pos.castle.chess960"));
    /** The rooks the castling rights of the position shown first belonged to (Chess960), -1 for none. */
    private final int[] castlingRook = {-1, -1, -1, -1};
    private final JCheckBox blackShort = new JCheckBox(t("pos.castle.blackShort")), blackLong = new JCheckBox(t("pos.castle.blackLong"));
    private final JComboBox<String> enPassant = new JComboBox<>(epFiles);
    private final JTextField fenField = new JTextField(34);
    private final JLabel message = cz.technecium.openchessdb.Theme.label(" ", cz.technecium.openchessdb.Theme::warning);
    private final JButton lastButton;
    /** The positions taken from this dialog before, the latest first, and which of them the button shows next. */
    private List<String> recent = List.of();
    private int nextRecent;
    /** The pieces moved over the edge of the board, each as file, rank and piece: where they would be on a larger board. */
    private List<int[]> pushedOff = List.of();
    /** How far the pieces were moved as a whole since they were last set otherwise, in files and ranks. */
    private int shiftedFiles, shiftedRanks;
    /**
     * The castling boxes, the rooks of the rights and the en passant choice from before the pieces
     * were moved as a whole, to come back with them; null if there is nothing to bring back.
     */
    private boolean[] rightsBefore;
    private int[] rooksBefore;
    private int enPassantBefore;
    /** True while the controls are being filled from a position, so that they do not react to it. */
    private boolean loading;

    /**
     * @param mainPosition the position on the main board, offered by the "Main board" button and shown first
     */
    PositionEditor(Board mainPosition) {
        super(new BorderLayout(14, 8));

        JPanel palette = new JPanel(new GridLayout(2, 7, 2, 2));
        ButtonGroup tools = new ButtonGroup();
        for (int colour = 0; colour <= Board.BLACK; colour += Board.BLACK) {
            for (int type : new int[] {Board.KING, Board.QUEEN, Board.ROOK, Board.BISHOP, Board.KNIGHT, Board.PAWN}) {
                int piece = type | colour;
                JToggleButton b = new JToggleButton(new PieceIcon(piece), piece == tool);
                b.addActionListener(e -> tool = piece);
                b.setToolTipText(t("pos.piece.tip"));
                b.setFocusable(false);
                tools.add(b);
                palette.add(b);
            }
            if (colour == 0) {
                JToggleButton erase = new JToggleButton(t("pos.erase"));
                erase.setToolTipText(t("pos.erase.tip"));
                erase.addActionListener(e -> tool = ERASE);
                erase.setFocusable(false);
                tools.add(erase);
                palette.add(erase);
            } else {
                palette.add(new JLabel());
            }
        }

        JPanel fill = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        fill.add(button(t("pos.main"), t("pos.main.tip"), () -> setPosition(mainPosition)));
        fill.add(button(t("pos.start"), t("pos.start.tip"), () -> setPosition(Board.start())));
        fill.add(button(t("pos.clear"), t("pos.clear.tip"), this::clear));

        // a position like the one before: the same from the other side, on the other wing, a file or a rank further
        JPanel change = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        lastButton = button(t("pos.last"), t("pos.last.tip"), this::showRecent);
        lastButton.setEnabled(false);
        change.add(lastButton);
        change.add(button(t("pos.swap"), t("pos.swap.tip"), this::swapColours));
        change.add(button(t("pos.mirror"), t("pos.mirror.tip"), this::mirror));
        JPanel shift = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        shift.add(new JLabel(t("pos.shift")));
        shift.add(button("\u2190", t("pos.shift.tip"), () -> shift(-1, 0)));
        shift.add(button("\u2191", t("pos.shift.tip"), () -> shift(0, 1)));
        shift.add(button("\u2193", t("pos.shift.tip"), () -> shift(0, -1)));
        shift.add(button("\u2192", t("pos.shift.tip"), () -> shift(1, 0)));

        JPanel side = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        ButtonGroup sides = new ButtonGroup();
        sides.add(whiteToMove);
        sides.add(blackToMove);
        side.add(new JLabel(t("pos.toMove")));
        side.add(whiteToMove);
        side.add(blackToMove);

        JPanel castling = new JPanel(new GridLayout(3, 2, 4, 0));
        castling.add(whiteShort);
        castling.add(whiteLong);
        castling.add(blackShort);
        castling.add(blackLong);
        chess960.setToolTipText(t("pos.castle.chess960.tip"));
        castling.add(chess960);
        castling.setBorder(BorderFactory.createTitledBorder(t("pos.castling")));

        JPanel ep = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        ep.add(new JLabel(t("pos.enPassant")));
        ep.add(enPassant);

        JPanel controls = new JPanel();
        controls.setLayout(new BoxLayout(controls, BoxLayout.Y_AXIS));
        for (JComponent c : new JComponent[] {palette, fill, change, shift, side, castling, ep}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            controls.add(c);
            controls.add(Box.createVerticalStrut(10));
        }
        controls.add(Box.createVerticalGlue());

        JPanel bottom = new JPanel(new BorderLayout(6, 2));
        bottom.add(new JLabel(t("pos.fen")), BorderLayout.WEST);
        bottom.add(fenField, BorderLayout.CENTER);
        bottom.add(message, BorderLayout.SOUTH);

        add(board, BorderLayout.CENTER);
        add(controls, BorderLayout.EAST);
        add(bottom, BorderLayout.SOUTH);

        for (javax.swing.AbstractButton b : new javax.swing.AbstractButton[] {whiteToMove, blackToMove, whiteShort,
                whiteLong, blackShort, blackLong, chess960}) {
            b.addActionListener(e -> changed());
        }
        enPassant.addActionListener(e -> changed());
        // rights set by hand after the pieces were moved are the ones meant: moving back does not undo them
        for (JCheckBox c : new JCheckBox[] {whiteShort, whiteLong, blackShort, blackLong, chess960}) {
            c.addActionListener(e -> rightsBefore = null);
        }
        enPassant.addActionListener(e -> {
            if (!loading) {
                rightsBefore = null;
            }
        });
        fenField.addActionListener(e -> setFen(fenField.getText()));
        setPosition(mainPosition);
    }

    private static JButton button(String text, String tip, Runnable action) {
        JButton b = new JButton(text);
        b.setToolTipText(tip);
        b.addActionListener(e -> action.run());
        return b;
    }

    /** Shows the given position, with its side to move, castling rights and en passant square. */
    void setPosition(Board position) {
        set();
        loading = true;
        for (int s = 0; s < 64; s++) {
            pieces[s] = position.pieceAt(s);
        }
        whiteToMove.setSelected(position.whiteToMove());
        blackToMove.setSelected(!position.whiteToMove());
        whiteShort.setSelected((position.castling() & Board.WK) != 0);
        whiteLong.setSelected((position.castling() & Board.WQ) != 0);
        blackShort.setSelected((position.castling() & Board.BK) != 0);
        blackLong.setSelected((position.castling() & Board.BQ) != 0);
        chess960.setSelected(position.isChess960());
        for (int right = 0; right < 4; right++) {
            castlingRook[right] = position.isChess960() ? position.castlingRookSquare(right) : -1;
        }
        enPassant.setSelectedIndex(position.epSquare() < 0 ? 0 : (position.epSquare() & 7) + 1);
        loading = false;
        changed();
    }

    /** Takes a position typed or pasted as FEN; an invalid one is refused with a message. */
    void setFen(String fen) {
        try {
            setPosition(Board.fromFen(fen));
        } catch (IllegalArgumentException e) {
            message.setText(t("pos.badFen"));
        }
    }

    void clear() {
        set();
        loading = true;
        java.util.Arrays.fill(pieces, 0);
        for (JCheckBox c : new JCheckBox[] {whiteShort, whiteLong, blackShort, blackLong, chess960}) {
            c.setSelected(false);
        }
        enPassant.setSelectedIndex(0);
        loading = false;
        changed();
    }

    /** The same position with the colours the other way round: White's pieces are Black's, on the other side of the board. */
    void swapColours() {
        set();
        int[] before = pieces.clone();
        for (int s = 0; s < 64; s++) {
            pieces[s ^ 56] = before[s] == 0 ? 0 : before[s] ^ Board.BLACK;
        }
        loading = true;
        boolean white = whiteToMove.isSelected();
        whiteToMove.setSelected(!white);
        blackToMove.setSelected(white);
        JCheckBox[] boxes = {whiteShort, whiteLong, blackShort, blackLong};
        for (int right = 0; right < 2; right++) {
            boolean had = boxes[right].isSelected();
            boxes[right].setSelected(boxes[right + 2].isSelected());
            boxes[right + 2].setSelected(had);
            int rook = castlingRook[right];
            castlingRook[right] = castlingRook[right + 2] < 0 ? -1 : castlingRook[right + 2] ^ 56;
            castlingRook[right + 2] = rook < 0 ? -1 : rook ^ 56;
        }
        loading = false;
        changed();
    }

    /** The position with the king's side and the queen's side exchanged: what was on the a-file is on the h-file. */
    void mirror() {
        set();
        int[] before = pieces.clone();
        for (int s = 0; s < 64; s++) {
            pieces[s ^ 7] = before[s];
        }
        int ep = enPassant.getSelectedIndex();
        moved(ep == 0 ? 0 : 9 - ep);
    }

    /**
     * Moves all pieces by a file or a rank. A piece that would leave the board is gone: it does not
     * come in on the other side. It is back when the pieces are moved the other way, as long as
     * nothing else was done to the position in between.
     */
    void shift(int files, int ranks) {
        List<int[]> moving = new java.util.ArrayList<>(pushedOff);
        for (int s = 0; s < 64; s++) {
            if (pieces[s] != 0) {
                moving.add(new int[] {s & 7, s >> 3, pieces[s]});
            }
        }
        java.util.Arrays.fill(pieces, 0);
        List<int[]> off = new java.util.ArrayList<>();
        for (int[] piece : moving) {
            int file = piece[0] += files, rank = piece[1] += ranks;
            if (file >= 0 && file < 8 && rank >= 0 && rank < 8) {
                pieces[rank * 8 + file] = piece[2];
            } else {
                off.add(piece);
            }
        }
        JCheckBox[] boxes = {whiteShort, whiteLong, blackShort, blackLong};
        if (shiftedFiles == 0 && shiftedRanks == 0) {
            rightsBefore = new boolean[4];
            for (int right = 0; right < 4; right++) {
                rightsBefore[right] = boxes[right].isSelected();
            }
            rooksBefore = castlingRook.clone();
            enPassantBefore = enPassant.getSelectedIndex();
        }
        pushedOff = off;
        shiftedFiles += files;
        shiftedRanks += ranks;
        if (shiftedFiles == 0 && shiftedRanks == 0 && rightsBefore != null) {
            // where they were: kings and rooks can castle as before, the pawn can be taken as before
            loading = true;
            for (int right = 0; right < 4; right++) {
                boxes[right].setSelected(rightsBefore[right]);
            }
            System.arraycopy(rooksBefore, 0, castlingRook, 0, 4);
            enPassant.setSelectedIndex(enPassantBefore);
            loading = false;
            changed();
            return;
        }
        // the pawn that could be taken moved with the rest - unless up or down, where it cannot be taken any more
        int ep = enPassant.getSelectedIndex() == 0 || ranks != 0 ? 0 : enPassant.getSelectedIndex() + files;
        moved(ep < 1 || ep > 8 ? 0 : ep);
    }

    /** The pieces were set otherwise than by moving all of them: those pushed over the edge do not belong to them any more. */
    private void set() {
        pushedOff = List.of();
        shiftedFiles = 0;
        shiftedRanks = 0;
        rightsBefore = null;
    }

    /** After the pieces went elsewhere: kings and rooks no longer stand where they could castle. */
    private void moved(int epIndex) {
        loading = true;
        for (JCheckBox c : new JCheckBox[] {whiteShort, whiteLong, blackShort, blackLong}) {
            c.setSelected(false);
        }
        java.util.Arrays.fill(castlingRook, -1);
        enPassant.setSelectedIndex(epIndex);
        loading = false;
        changed();
    }

    /** @param positions the positions the "Last position" button goes through, the latest first, as FEN */
    void setRecent(List<String> positions) {
        recent = List.copyOf(positions);
        nextRecent = 0;
        lastButton.setEnabled(!recent.isEmpty());
    }

    /** Shows the position taken from the dialog last; again, the one before it, and so on round. */
    void showRecent() {
        if (!recent.isEmpty()) {
            setFen(recent.get(nextRecent));
            nextRecent = (nextRecent + 1) % recent.size();
        }
    }

    /** The list of the last positions once the given one was taken: it comes first, and three are kept. */
    static List<String> remembered(List<String> before, String fen) {
        List<String> out = new java.util.ArrayList<>(List.of(fen));
        for (String other : before) {
            if (!other.equals(fen) && out.size() < RECENT) {
                out.add(other);
            }
        }
        return out;
    }

    void selectTool(int piece) {
        tool = piece;
    }

    /** A click on a square: puts the selected piece there, or takes it off if it is already there. */
    void click(int square) {
        click(square, false);
    }

    /**
     * A click on a square.
     *
     * @param otherColour true for the right button: the selected piece goes there in the other colour
     */
    void click(int square, boolean otherColour) {
        int piece = tool != ERASE && otherColour ? tool ^ Board.BLACK : tool;
        int now = piece == ERASE || pieces[square] == piece ? 0 : piece;
        if (now != pieces[square]) {
            set();
        }
        pieces[square] = now;
        changed();
    }

    /** A piece dragged to another square, or off the board ({@code to} = -1). */
    void drag(int from, int to) {
        set();
        if (to >= 0) {
            pieces[to] = pieces[from];
        }
        pieces[from] = 0;
        changed();
    }

    private void changed() {
        if (loading) {
            return;
        }
        fenField.setText(fen());
        message.setText(" ");
        board.repaint();
    }

    /** The position as FEN (move counters "0 1"); not necessarily a valid position - see {@link #problem()}. */
    String fen() {
        StringBuilder sb = new StringBuilder();
        for (int rank = 7; rank >= 0; rank--) {
            int empty = 0;
            for (int file = 0; file < 8; file++) {
                int p = pieces[rank * 8 + file];
                if (p == 0) {
                    empty++;
                    continue;
                }
                if (empty > 0) {
                    sb.append(empty);
                    empty = 0;
                }
                char c = "PNBRQK".charAt((p & 7) - 1);
                sb.append((p & Board.BLACK) != 0 ? Character.toLowerCase(c) : c);
            }
            if (empty > 0) {
                sb.append(empty);
            }
            if (rank > 0) {
                sb.append('/');
            }
        }
        boolean white = whiteToMove.isSelected();
        StringBuilder rights = new StringBuilder();
        JCheckBox[] boxes = {whiteShort, whiteLong, blackShort, blackLong};
        for (int right = 0; right < 4; right++) {
            if (!boxes[right].isSelected()) {
                continue;
            }
            int rook = castlingRook[right], colour = right < 2 ? 0 : Board.BLACK;
            if (chess960.isSelected() && rook >= 0 && pieces[rook] == (Board.ROOK | colour)) {
                // the right stays with the rook it came with, also when another rook stands further out
                rights.append((char) ((right < 2 ? 'A' : 'a') + (rook & 7)));
            } else {
                rights.append("KQkq".charAt(right));
            }
        }
        String castling = rights.toString();
        int epFile = enPassant.getSelectedIndex();
        String ep = epFile == 0 ? "-" : epFiles[epFile] + (white ? "6" : "3");
        String fen = sb + (white ? " w " : " b ") + (castling.isEmpty() ? "-" : castling) + " " + ep + " 0 1";
        if (chess960.isSelected()) {
            try {
                // castling with the outermost rook on that side of the king, written by the files of the rooks
                return Board.fromFen(fen, true).toFen();
            } catch (IllegalArgumentException e) {
                return fen; // not a position yet: problem() says why
            }
        }
        return fen;
    }

    /** Why the position cannot be searched for, in words for the user; null if it can. */
    String problem() {
        int whiteKings = 0, blackKings = 0;
        for (int s = 0; s < 64; s++) {
            if (pieces[s] == Board.KING) whiteKings++;
            if (pieces[s] == (Board.KING | Board.BLACK)) blackKings++;
            if ((pieces[s] & 7) == Board.PAWN && (s < 8 || s >= 56)) {
                return t("pos.problem.pawn");
            }
        }
        if (whiteKings != 1 || blackKings != 1) {
            return t("pos.problem.kings");
        }
        try {
            Board.fromFen(fen());
            return null;
        } catch (IllegalArgumentException e) {
            return t("pos.problem.check");
        }
    }

    void showProblem(String text) {
        message.setText(text);
    }

    private final class PieceIcon implements Icon {
        private final int piece;

        PieceIcon(int piece) {
            this.piece = piece;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            renderer.paint(g2, piece, x, y, getIconWidth());
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 30;
        }

        @Override
        public int getIconHeight() {
            return 30;
        }
    }

    private final class SetupBoard extends JComponent {
        private int pressed = -1;
        private boolean dragging;
        private Point dragPoint;

        SetupBoard() {
            setPreferredSize(new Dimension(384, 384));
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    pressed = squareAt(e.getPoint());
                    dragging = false;
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (pressed >= 0 && pieces[pressed] != 0) {
                        dragging = true;
                        dragPoint = e.getPoint();
                        repaint();
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    int from = pressed, to = squareAt(e.getPoint());
                    boolean wasDragging = dragging;
                    pressed = -1;
                    dragging = false;
                    if (from < 0) {
                        return;
                    }
                    if (wasDragging && to != from) {
                        drag(from, to);
                    } else if (e.getButton() == MouseEvent.BUTTON3) {
                        click(from, true);
                    } else if (e.getButton() == MouseEvent.BUTTON1) {
                        click(from);
                    }
                    repaint();
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private int squareSize() {
            return Math.max(1, Math.min(getWidth(), getHeight()) / 8);
        }

        private int squareAt(Point p) {
            int sq = squareSize();
            int col = Math.floorDiv(p.x - (getWidth() - sq * 8) / 2, sq), row = Math.floorDiv(p.y - (getHeight() - sq * 8) / 2, sq);
            return col < 0 || col > 7 || row < 0 || row > 7 ? -1 : (7 - row) * 8 + col;
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int sq = squareSize(), ox = (getWidth() - sq * 8) / 2, oy = (getHeight() - sq * 8) / 2;
            for (int s = 0; s < 64; s++) {
                int x = ox + (s & 7) * sq, y = oy + (7 - (s >> 3)) * sq;
                g.setColor(((s & 7) + (s >> 3)) % 2 == 0 ? DARK : LIGHT);
                g.fillRect(x, y, sq, sq);
                if (pieces[s] != 0 && !(dragging && s == pressed)) {
                    renderer.paint(g, pieces[s], x, y, sq);
                }
            }
            if (dragging && pressed >= 0) {
                renderer.paint(g, pieces[pressed], dragPoint.x - sq / 2.0, dragPoint.y - sq / 2.0, sq);
            }
            g.dispose();
        }
    }
}
