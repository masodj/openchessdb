package cz.openchessdb.ui;

import static cz.openchessdb.Texts.t;

import cz.openchessdb.db.chess.Board;
import cz.openchessdb.db.chess.Move;
import cz.openchessdb.model.MoveNode;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;

/**
 * The chessboard. Shows a position and lets the user enter a legal move by dragging a piece or by
 * clicking the piece and then its destination. It never changes the position itself: an entered
 * move is reported to the {@link Listener}, which decides what the next position is.
 */
public final class BoardPanel extends JComponent {
    public interface Listener {
        /** A legal move of the shown position, packed as in {@link Move}. */
        void movePlayed(int move);
    }

    private static final Color LIGHT = new Color(0xF0D9B5), DARK = new Color(0xB58863);
    private static final Color LAST_MOVE = new Color(205, 210, 60, 130), SELECTED = new Color(40, 130, 220, 110);
    private static final Color TARGET = new Color(20, 20, 20, 60);

    /** Told when the user drew or removed an arrow or a coloured square: the marks as they are now. */
    public interface MarkListener {
        void marksChanged(List<MoveNode.Mark> marks);
    }

    private List<MoveNode.Mark> marks = List.of();
    private MarkListener markListener;
    /** The square the right button went down on, while an arrow is being drawn; else -1. */
    private int markFrom = -1;
    private int markTo = -1;
    private char markColour;

    private final PieceRenderer pieces = new PieceRenderer();
    private Listener listener;
    private Board board = Board.start();
    private final int[] legal = new int[Board.MAX_MOVES];
    private int legalCount;
    private boolean flipped;
    private int lastFrom = -1, lastTo = -1;
    private int selected = -1;
    private int dragFrom = -1;
    private boolean dragging;
    private Point dragPoint;

    public BoardPanel() {
        setPreferredSize(new Dimension(520, 520));
        setMinimumSize(new Dimension(200, 200));
        setFocusable(true);
        legalCount = board.legalMoves(legal);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (dragFrom >= 0 && dragging || markFrom >= 0) {
                    return; // one thing at a time: another button pressed meanwhile starts nothing
                }
                if (javax.swing.SwingUtilities.isRightMouseButton(e) && markListener != null) {
                    // an arrow starts, or a square is about to be coloured; the keys held say the colour
                    markFrom = markTo = squareAt(e.getPoint());
                    markColour = e.isControlDown() ? 'R' : e.isShiftDown() ? 'G' : e.isAltDown() ? 'B' : 0;
                    repaint();
                    return;
                }
                if (e.getButton() != MouseEvent.BUTTON1) {
                    return;
                }
                int s = squareAt(e.getPoint());
                if (selected >= 0 && s >= 0 && s != selected && tryMove(selected, s, e.getPoint())) {
                    return;
                }
                if (s >= 0 && ownPiece(s)) {
                    selected = s;
                    dragFrom = s;
                    dragPoint = e.getPoint();
                } else {
                    selected = -1;
                }
                repaint();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (markFrom >= 0) {
                    int s = squareAt(e.getPoint());
                    if (s != markTo) {
                        markTo = s;
                        repaint();
                    }
                    return;
                }
                if (dragFrom >= 0) {
                    dragging = true;
                    dragPoint = e.getPoint();
                    repaint();
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (markFrom >= 0 && javax.swing.SwingUtilities.isRightMouseButton(e)) {
                    int from = markFrom, to = squareAt(e.getPoint());
                    markFrom = markTo = -1;
                    if (to >= 0) {
                        // without a key an arrow is orange and a square red, as on the chess servers
                        char colour = markColour != 0 ? markColour : to == from ? 'R' : 'Y';
                        marks = toggled(marks, new MoveNode.Mark(colour, from, to == from ? -1 : to));
                        markListener.marksChanged(marks);
                    }
                    repaint();
                    return;
                }
                if (dragFrom >= 0 && dragging) {
                    int from = dragFrom;
                    int s = squareAt(e.getPoint());
                    dragFrom = -1;
                    dragging = false;
                    if (s >= 0 && s != from && !tryMove(from, s, e.getPoint())) {
                        selected = -1;
                    }
                }
                dragFrom = -1;
                dragging = false;
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Shows a position; {@code lastFrom}/{@code lastTo} mark the move that led to it (-1 for none). */
    public void setPosition(Board position, int lastFrom, int lastTo) {
        this.board = position;
        this.lastFrom = lastFrom;
        this.lastTo = lastTo;
        legalCount = position.legalMoves(legal);
        selected = -1;
        dragFrom = -1;
        dragging = false;
        repaint();
    }

    /** The arrows and coloured squares to show on the position. */
    public void setMarks(List<MoveNode.Mark> marks) {
        this.marks = List.copyOf(marks);
        markFrom = markTo = -1;
        repaint();
    }

    /** Lets the user draw arrows (right button, dragged) and colour squares (right click), and tells the listener. */
    public void setMarkListener(MarkListener listener) {
        this.markListener = listener;
    }

    /**
     * The marks after one was drawn: drawn where the same one is, it removes that; where one of
     * another colour is, it takes its place; elsewhere it is added.
     */
    static List<MoveNode.Mark> toggled(List<MoveNode.Mark> marks, MoveNode.Mark drawn) {
        List<MoveNode.Mark> result = new java.util.ArrayList<>(marks);
        for (int i = 0; i < result.size(); i++) {
            if (result.get(i).sameplace(drawn)) {
                if (result.get(i).colour() == drawn.colour()) {
                    result.remove(i);
                } else {
                    result.set(i, drawn);
                }
                return result;
            }
        }
        result.add(drawn);
        return result;
    }

    private static Color colourOf(char colour, int alpha) {
        return switch (colour) {
            case 'G' -> new Color(30, 150, 60, alpha);
            case 'R' -> new Color(215, 50, 45, alpha);
            case 'B' -> new Color(40, 110, 215, alpha);
            default -> new Color(245, 160, 20, alpha); // yellow, and whatever else a file says
        };
    }

    private void paintArrow(Graphics2D g, MoveNode.Mark mark, int sq) {
        double x1 = squareX(mark.from()) + sq / 2.0, y1 = squareY(mark.from()) + sq / 2.0;
        double x2 = squareX(mark.to()) + sq / 2.0, y2 = squareY(mark.to()) + sq / 2.0;
        double length = Math.hypot(x2 - x1, y2 - y1), width = sq * 0.17, head = sq * 0.42, start = sq * 0.28;
        // drawn along the x axis and turned: a shaft from a little off the centre of the first square, and a head
        java.awt.geom.Path2D arrow = new java.awt.geom.Path2D.Double();
        arrow.moveTo(start, -width / 2);
        arrow.lineTo(length - head, -width / 2);
        arrow.lineTo(length - head, -head * 0.55);
        arrow.lineTo(length, 0);
        arrow.lineTo(length - head, head * 0.55);
        arrow.lineTo(length - head, width / 2);
        arrow.lineTo(start, width / 2);
        arrow.closePath();
        java.awt.geom.AffineTransform turn = java.awt.geom.AffineTransform.getTranslateInstance(x1, y1);
        turn.rotate(Math.atan2(y2 - y1, x2 - x1));
        g.setColor(colourOf(mark.colour(), 190));
        g.fill(turn.createTransformedShape(arrow));
    }

    public void setFlipped(boolean flipped) {
        this.flipped = flipped;
        repaint();
    }

    public boolean isFlipped() {
        return flipped;
    }

    private boolean ownPiece(int s) {
        int p = board.pieceAt(s);
        return p != 0 && ((p & Board.BLACK) == 0) == board.whiteToMove();
    }

    /** Plays from -> to if legal; asks for the piece when it is a promotion. */
    private boolean tryMove(int from, int to, Point at) {
        int first = -1, matches = 0;
        for (int i = 0; i < legalCount; i++) {
            if (Move.from(legal[i]) == from && Move.to(legal[i]) == to) {
                if (matches++ == 0) {
                    first = legal[i];
                }
            }
        }
        if (matches == 0) {
            // Chess960 writes castling as the king's move onto its rook; the square the king ends on does as well
            for (int i = 0; i < legalCount; i++) {
                if (Move.from(legal[i]) == from && board.isCastling(legal[i]) && Board.castlingKingTarget(legal[i]) == to) {
                    first = legal[i];
                    matches++;
                }
            }
            if (matches != 1) {
                return false;
            }
        }
        selected = -1;
        if (matches == 1) {
            fire(first);
        } else {
            JPopupMenu menu = new JPopupMenu();
            String[] names = {t("promotion.queen"), t("promotion.rook"), t("promotion.bishop"), t("promotion.knight")};
            int[] types = {Board.QUEEN, Board.ROOK, Board.BISHOP, Board.KNIGHT};
            for (int i = 0; i < names.length; i++) {
                int move = Move.of(from, to, types[i]);
                JMenuItem item = new JMenuItem(names[i]);
                item.addActionListener(e -> fire(move));
                menu.add(item);
            }
            menu.show(this, at.x, at.y);
            repaint();
        }
        return true;
    }

    private void fire(int move) {
        if (listener != null) {
            listener.movePlayed(move);
        }
    }

    /** The side of the picture of the board, in points: the same whatever the size of the board on the screen. */
    static final int PICTURE_SIDE = 800;
    /** The side the board is painted with while its picture is taken; 0 otherwise. */
    private int pictureSide;

    /**
     * A picture of the board as it is shown - the pieces, the arrows and coloured squares, the side
     * it is seen from - without what is around its squares, and always of the same size: a small
     * board of a multiboard gives the picture a board of its own does.
     */
    java.awt.image.BufferedImage picture() {
        java.awt.image.BufferedImage picture = new java.awt.image.BufferedImage(PICTURE_SIDE, PICTURE_SIDE, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D drawn = picture.createGraphics();
        pictureSide = PICTURE_SIDE;
        try {
            paintComponent(drawn);
        } finally {
            pictureSide = 0;
            drawn.dispose();
        }
        return picture;
    }

    // --- geometry ---

    private int squareSize() {
        return pictureSide > 0 ? pictureSide / 8 : Math.max(1, Math.min(getWidth(), getHeight()) / 8);
    }

    private int originX() {
        return pictureSide > 0 ? 0 : (getWidth() - squareSize() * 8) / 2;
    }

    private int originY() {
        return pictureSide > 0 ? 0 : (getHeight() - squareSize() * 8) / 2;
    }

    private int squareAt(Point p) {
        int sq = squareSize();
        int col = Math.floorDiv(p.x - originX(), sq), row = Math.floorDiv(p.y - originY(), sq);
        if (col < 0 || col > 7 || row < 0 || row > 7) {
            return -1;
        }
        return flipped ? row * 8 + (7 - col) : (7 - row) * 8 + col;
    }

    private int squareX(int s) {
        int file = s & 7;
        return originX() + (flipped ? 7 - file : file) * squareSize();
    }

    private int squareY(int s) {
        int rank = s >> 3;
        return originY() + (flipped ? rank : 7 - rank) * squareSize();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int sq = squareSize();
        for (int s = 0; s < 64; s++) {
            boolean dark = ((s & 7) + (s >> 3)) % 2 == 0;
            g.setColor(dark ? DARK : LIGHT);
            g.fillRect(squareX(s), squareY(s), sq, sq);
        }
        for (int s : new int[] {lastFrom, lastTo}) {
            if (s >= 0) {
                g.setColor(LAST_MOVE);
                g.fillRect(squareX(s), squareY(s), sq, sq);
            }
        }
        if (selected >= 0) {
            g.setColor(SELECTED);
            g.fillRect(squareX(selected), squareY(selected), sq, sq);
        }
        // the marks as they will be when the button is let go: the one being drawn shows at once
        List<MoveNode.Mark> shown = marks;
        if (markFrom >= 0 && markTo >= 0) {
            char colour = markColour != 0 ? markColour : markTo == markFrom ? 'R' : 'Y';
            shown = toggled(marks, new MoveNode.Mark(colour, markFrom, markTo == markFrom ? -1 : markTo));
        }
        for (MoveNode.Mark mark : shown) {
            if (!mark.arrow()) {
                g.setColor(colourOf(mark.colour(), 150));
                g.fillRect(squareX(mark.from()), squareY(mark.from()), sq, sq);
            }
        }
        paintCoordinates(g, sq);
        for (int s = 0; s < 64; s++) {
            int p = board.pieceAt(s);
            if (p != 0 && !(dragging && s == dragFrom)) {
                pieces.paint(g, p, squareX(s), squareY(s), sq);
            }
        }
        if (selected >= 0) {
            g.setColor(TARGET);
            int d = Math.max(6, sq / 4);
            for (int i = 0; i < legalCount; i++) {
                if (Move.from(legal[i]) == selected) {
                    int t = Move.to(legal[i]);
                    g.fillOval(squareX(t) + (sq - d) / 2, squareY(t) + (sq - d) / 2, d, d);
                }
            }
        }
        for (MoveNode.Mark mark : shown) {
            if (mark.arrow()) {
                paintArrow(g, mark, sq);
            }
        }
        if (dragging && dragFrom >= 0) {
            pieces.paint(g, board.pieceAt(dragFrom), dragPoint.x - sq / 2.0, dragPoint.y - sq / 2.0, sq);
        }
        g.dispose();
    }

    private void paintCoordinates(Graphics2D g, int sq) {
        try {
            g.setFont(getFont().deriveFont(Font.BOLD, Math.max(9f, sq / 6.5f)));
            int pad = Math.max(2, sq / 22);
            int ascent = g.getFontMetrics().getAscent();
            for (int i = 0; i < 8; i++) {
                int fileSquare = flipped ? 56 + i : i;       // bottom row as shown
                int rankSquare = flipped ? i * 8 + 7 : i * 8; // left column as shown
                String file = String.valueOf((char) ('a' + i));
                g.setColor(((fileSquare & 7) + (fileSquare >> 3)) % 2 == 0 ? LIGHT : DARK);
                g.drawString(file, squareX(fileSquare) + sq - pad - g.getFontMetrics().stringWidth(file),
                        squareY(fileSquare) + sq - pad);
                g.setColor(((rankSquare & 7) + (rankSquare >> 3)) % 2 == 0 ? LIGHT : DARK);
                g.drawString(String.valueOf(i + 1), squareX(rankSquare) + pad, squareY(rankSquare) + pad + ascent);
            }
        } catch (RuntimeException | Error e) {
            // no fonts available: a board without coordinates
        }
    }
}
