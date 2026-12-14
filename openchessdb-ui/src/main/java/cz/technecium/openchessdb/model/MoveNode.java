package cz.technecium.openchessdb.model;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Move;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One move in a {@link GameTree}, or the root (the start position, which has no move).
 * The first child continues the line; further children are variations, i.e. alternatives to the
 * first child.
 */
public final class MoveNode {
    /** The diagram mark in a comment. */
    static final String DIAGRAM = "[#]";
    /** The arrows and coloured squares in a comment, as ChessBase and the chess servers write them into PGN. */
    static final java.util.regex.Pattern MARKS = java.util.regex.Pattern.compile("\\[%(cal|csl)\\s+([^\\]]*)\\]");
    private static final java.util.regex.Pattern MARK = java.util.regex.Pattern.compile("([A-Za-z])([a-h][1-8])([a-h][1-8])?");

    /**
     * An arrow or a coloured square drawn on the board at a move.
     *
     * @param colour G for green, R for red, Y for yellow, B for blue
     * @param from   the square, or the one the arrow starts on
     * @param to     the square the arrow points at; -1 for a coloured square
     */
    public record Mark(char colour, int from, int to) {
        public boolean arrow() {
            return to >= 0;
        }

        /** Whether the other mark is at the same place: the same square, or an arrow between the same squares. */
        public boolean sameplace(Mark other) {
            return from == other.from && to == other.to;
        }
    }

    private static final String[] GLYPHS = {"!", "?", "!!", "??", "!?", "?!"};

    private final MoveNode parent;
    private final int move;
    private final String san;
    private final Board board;
    final List<MoveNode> children = new ArrayList<>(1);
    String commentBefore;
    String comment;
    final List<Integer> nags = new ArrayList<>(0);

    MoveNode(MoveNode parent, int move, String san, Board board) {
        this.parent = parent;
        this.move = move;
        this.san = san;
        this.board = board;
    }

    public boolean isRoot() {
        return parent == null;
    }

    public MoveNode parent() {
        return parent;
    }

    /** The move packed as in {@link Move}; 0 for the root. */
    public int move() {
        return move;
    }

    public String san() {
        return san;
    }

    /** The position after this move (for the root: the start position). Do not modify it. */
    public Board board() {
        return board;
    }

    /** True for a null move, a pass: the side to move let the other move again. */
    public boolean isNull() {
        return !isRoot() && move == Move.NULL;
    }

    /** Where the moved piece came from; -1 for the start of the game and for a null move, which moves none. */
    public int fromSquare() {
        return isRoot() || move == Move.NULL ? -1 : Move.from(move);
    }

    /** Where the moved piece went; for castling the king's square, also where Chess960 stores it as the king's move onto the rook. */
    public int toSquare() {
        return isRoot() || move == Move.NULL ? -1 : parent.board.isCastling(move) ? Board.castlingKingTarget(move) : Move.to(move);
    }

    public boolean white() {
        return !isRoot() && parent.board.whiteToMove();
    }

    public int moveNumber() {
        return isRoot() ? 0 : parent.board.fullmove();
    }

    public List<MoveNode> children() {
        return Collections.unmodifiableList(children);
    }

    /** The move that continues this line, or null at the end of the line. */
    public MoveNode next() {
        return children.isEmpty() ? null : children.get(0);
    }

    /** True if this move is an alternative to another move rather than the continuation of its line. */
    public boolean startsVariation() {
        return !isRoot() && parent.children.get(0) != this;
    }

    public String comment() {
        return comment;
    }

    /**
     * True if a diagram of the position after this move is asked for when the game is printed.
     * It is kept the way ChessBase writes it into PGN, as {@code [#]} in the comment after the
     * move; the "diagram" symbols $220 and $221 of other programs are understood as well.
     */
    public boolean diagram() {
        return (comment != null && comment.contains(DIAGRAM)) || nags.contains(220) || nags.contains(221);
    }

    /** The arrows and coloured squares drawn on the position after the move, in the order they were drawn. */
    public List<Mark> marks() {
        return marksIn(comment);
    }

    static List<Mark> marksIn(String comment) {
        if (comment == null || comment.indexOf("[%c") < 0) {
            return List.of();
        }
        List<Mark> marks = new ArrayList<>();
        java.util.regex.Matcher tag = MARKS.matcher(comment);
        while (tag.find()) {
            boolean arrows = tag.group(1).equals("cal");
            for (String item : tag.group(2).split("[,\\s]+")) {
                java.util.regex.Matcher m = MARK.matcher(item);
                if (m.matches() && (m.group(3) != null) == arrows) {
                    Mark mark = new Mark(Character.toUpperCase(m.group(1).charAt(0)), square(m.group(2)), arrows ? square(m.group(3)) : -1);
                    if (mark.from() != mark.to() && marks.stream().noneMatch(mark::sameplace)) {
                        marks.add(mark);
                    }
                }
            }
        }
        return marks;
    }

    private static int square(String name) {
        return (name.charAt(1) - '1') * 8 + name.charAt(0) - 'a';
    }

    /** The marks as they are written into a comment: the squares, then the arrows; an empty text for none. */
    static String write(List<Mark> marks) {
        StringBuilder squares = new StringBuilder(), arrows = new StringBuilder();
        for (Mark m : marks) {
            StringBuilder sb = m.arrow() ? arrows : squares;
            sb.append(sb.length() == 0 ? "" : ",").append(m.colour()).append(Move.square(m.from())).append(m.arrow() ? Move.square(m.to()) : "");
        }
        return (squares.length() == 0 ? "" : "[%csl " + squares + "]") + (arrows.length() == 0 ? "" : "[%cal " + arrows + "]");
    }

    /** The comment after the move without the marks of a diagram, of arrows and of squares, or null if nothing else is in it. */
    public String commentText() {
        if (comment == null) {
            return null;
        }
        String text = MARKS.matcher(comment.replace(DIAGRAM, " ")).replaceAll(" ").trim().replaceAll("\\s+", " ");
        return text.isEmpty() ? null : text;
    }

    public String commentBefore() {
        return commentBefore;
    }

    public List<Integer> nags() {
        return Collections.unmodifiableList(nags);
    }

    /** "!", "?", "!!", "??", "!?" or "?!", or an empty string. */
    public String symbol() {
        for (int nag : nags) {
            if (nag >= 1 && nag <= GLYPHS.length) {
                return GLYPHS[nag - 1];
            }
        }
        return "";
    }
}
