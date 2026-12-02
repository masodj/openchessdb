package cz.technecium.tabiya.model;

import cz.technecium.tabiya.db.chess.Board;
import cz.technecium.tabiya.db.chess.Move;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One move in a {@link GameTree}, or the root (the start position, which has no move).
 * The first child continues the line; further children are variations, i.e. alternatives to the
 * first child.
 */
public final class MoveNode {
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

    public int fromSquare() {
        return isRoot() ? -1 : Move.from(move);
    }

    public int toSquare() {
        return isRoot() ? -1 : Move.to(move);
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
