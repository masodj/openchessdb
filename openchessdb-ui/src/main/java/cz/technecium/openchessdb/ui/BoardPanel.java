package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Move;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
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
                if (dragFrom >= 0) {
                    dragging = true;
                    dragPoint = e.getPoint();
                    repaint();
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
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

    // --- geometry ---

    private int squareSize() {
        return Math.max(1, Math.min(getWidth(), getHeight()) / 8);
    }

    private int originX() {
        return (getWidth() - squareSize() * 8) / 2;
    }

    private int originY() {
        return (getHeight() - squareSize() * 8) / 2;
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
