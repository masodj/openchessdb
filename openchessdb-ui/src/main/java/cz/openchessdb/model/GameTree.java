package cz.openchessdb.model;

import cz.openchessdb.db.Game;
import cz.openchessdb.db.GameLine;
import cz.openchessdb.db.GameMove;
import cz.openchessdb.db.chess.Board;
import cz.openchessdb.db.chess.San;
import cz.openchessdb.db.pgn.PgnGame;
import cz.openchessdb.db.pgn.PgnLine;
import cz.openchessdb.db.pgn.PgnMove;
import cz.openchessdb.db.pgn.PgnWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;

/**
 * An editable game: PGN tags and a tree of moves with comments, annotation symbols and variations.
 * This is what the editor works on; {@link #toPgn()} turns it into the text the database stores.
 */
public final class GameTree {
    private final Map<String, String> tags = new LinkedHashMap<>();
    private final MoveNode root;

    private GameTree(Board start) {
        root = new MoveNode(null, 0, null, start);
    }

    /** A new game from the initial position with empty game data. */
    public static GameTree newGame() {
        GameTree t = new GameTree(Board.start());
        t.tags.put("Event", "?");
        t.tags.put("Site", "?");
        t.tags.put("Date", "????.??.??");
        t.tags.put("Round", "?");
        t.tags.put("White", "?");
        t.tags.put("Black", "?");
        t.tags.put("Result", "*");
        return t;
    }

    /**
     * A new game from the given position with empty game data.
     *
     * @param chess960 the game is Chess960, whatever the position (also the standard one can be drawn)
     */
    public static GameTree newGame(Board start, boolean chess960) {
        GameTree t = newGame();
        String fen = start.toFen();
        if (fen.equals(Board.START_FEN) && !chess960) {
            return t;
        }
        GameTree from = new GameTree(Board.fromFen(fen));
        from.tags.putAll(t.tags);
        if (chess960 || start.isChess960()) {
            from.tags.put("Variant", "Chess960");
        }
        if (!fen.equals(Board.START_FEN)) {
            from.tags.put("SetUp", "1");
            from.tags.put("FEN", fen);
        }
        return from;
    }

    /** A game like this one that shares nothing with it that can change: what is done to the one leaves the other as it is. */
    public GameTree copy() {
        GameTree twin = new GameTree(root.board());
        twin.tags.putAll(tags);
        copy(root, twin.root);
        return twin;
    }

    private static void copy(MoveNode from, MoveNode to) {
        to.commentBefore = from.commentBefore;
        to.comment = from.comment;
        to.nags.addAll(from.nags);
        for (MoveNode child : from.children) {
            MoveNode twin = new MoveNode(to, child.move(), child.san(), child.board());
            to.children.add(twin);
            copy(child, twin);
        }
    }

    /** True if the game is Chess960: its Variant tag says so, or castling in its start position is not that of standard chess. */
    public boolean isChess960() {
        return cz.openchessdb.db.chess.Chess960.isVariant(tags.get("Variant")) || root.board().isChess960();
    }

    /** An editable copy of a game read from the database. */
    public static GameTree of(Game game) {
        GameTree t = new GameTree(Board.fromFen(game.startFen()));
        t.tags.putAll(game.tags());
        t.load(t.root, game.mainLine());
        return t;
    }

    private void load(MoveNode parent, GameLine line) {
        MoveNode at = parent;
        for (GameMove gm : line.moves()) {
            MoveNode node = append(at, gm.san());
            node.commentBefore = gm.commentBefore();
            node.comment = gm.comment();
            diagramBeforeToMoveBefore(node);
            node.nags.addAll(gm.nags());
            for (GameLine variation : gm.variations()) {
                load(at, variation);
            }
            at = node;
        }
        if (line.trailingComment() != null) {
            // The tree has no place for a comment after a line's last variations: it joins the last move.
            at.comment = at.comment == null ? line.trailingComment() : at.comment + " " + line.trailingComment();
        }
    }

    /**
     * A diagram asked for in the comment before a move - as in "{[#] White to play} 1. Qh7+" - shows
     * the position after the move before it, so that is where the tree keeps it: every diagram
     * belongs to the move it follows (for the start position, to the root).
     */
    private void diagramBeforeToMoveBefore(MoveNode node) {
        if (node.commentBefore != null && node.commentBefore.contains(MoveNode.DIAGRAM)) {
            node.commentBefore = clean(node.commentBefore.replace(MoveNode.DIAGRAM, " "));
            setDiagram(node.parent(), true);
        }
        // likewise arrows and coloured squares written before a move: they are drawn on the position it is played from
        List<MoveNode.Mark> before = MoveNode.marksIn(node.commentBefore);
        if (!before.isEmpty()) {
            node.commentBefore = clean(MoveNode.MARKS.matcher(node.commentBefore).replaceAll(" "));
            List<MoveNode.Mark> all = new java.util.ArrayList<>(node.parent().marks());
            for (MoveNode.Mark mark : before) {
                if (all.stream().noneMatch(mark::sameplace)) {
                    all.add(mark);
                }
            }
            setMarks(node.parent(), all);
        }
    }

    private static MoveNode append(MoveNode parent, String san) {
        int[] legal = new int[Board.MAX_MOVES];
        int n = parent.board().legalMoves(legal);
        int move = San.parse(parent.board(), san, legal, n);
        if (move < 0) {
            throw new IllegalArgumentException("Not a legal move: " + san);
        }
        return add(parent, move, legal, n);
    }

    private static MoveNode add(MoveNode parent, int move, int[] legal, int n) {
        Board after = parent.board().copy();
        after.make(move);
        MoveNode node = new MoveNode(parent, move, San.format(parent.board(), move, legal, n), after);
        parent.children.add(node);
        return node;
    }

    /** PGN tags in display order; edit freely. */
    public Map<String, String> tags() {
        return tags;
    }

    public MoveNode root() {
        return root;
    }

    /** The child of {@code at} that plays the move, or null. */
    public MoveNode childPlaying(MoveNode at, int move) {
        for (MoveNode c : at.children) {
            if (c.move() == move) {
                return c;
            }
        }
        return null;
    }

    /**
     * Plays a legal move in the position after {@code at}. If the move is already there, that node
     * is returned. Otherwise a new node is added: as the continuation if {@code at} is the end of
     * its line, else as a new variation.
     */
    public MoveNode play(MoveNode at, int move) {
        MoveNode existing = childPlaying(at, move);
        if (existing != null) {
            return existing;
        }
        int[] legal = new int[Board.MAX_MOVES];
        int n = at.board().legalMoves(legal);
        if (move == cz.openchessdb.db.chess.Move.NULL && at.board().canPass()) {
            return add(at, move, legal, n); // a pass is no legal move, but one that a game can have
        }
        for (int i = 0; i < n; i++) {
            if (legal[i] == move) {
                return add(at, move, legal, n);
            }
        }
        throw new IllegalArgumentException("Not a legal move");
    }

    /** Removes a move and everything after it; returns the move before it. */
    public MoveNode delete(MoveNode node) {
        if (node.isRoot()) {
            node.children.clear();
            return node;
        }
        node.parent().children.remove(node);
        return node.parent();
    }

    /** True if the move is on the main line (no variation was entered on the way to it). */
    public boolean isMainLine(MoveNode node) {
        for (MoveNode n = node; !n.isRoot(); n = n.parent()) {
            if (n.startsVariation()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Makes the variation that contains the move the preferred line at the point where it branches
     * off; the line it replaces becomes a variation. Does nothing on the main line.
     */
    public void promote(MoveNode node) {
        for (MoveNode n = node; !n.isRoot(); n = n.parent()) {
            if (n.startsVariation()) {
                n.parent().children.remove(n);
                n.parent().children.add(0, n);
                return;
            }
        }
    }

    /**
     * Sets or clears (null or blank) the comments around a move; a diagram asked for there stays,
     * and so do the arrows and coloured squares drawn there.
     */
    public void setComments(MoveNode node, String before, String after) {
        // the marks may also be in the comment itself, as other programs write them: those of a file that is read are
        boolean diagram = node.diagram() || (after != null && after.contains(MoveNode.DIAGRAM));
        List<MoveNode.Mark> given = MoveNode.marksIn(after);
        List<MoveNode.Mark> marks = given.isEmpty() ? node.marks() : given;
        node.commentBefore = clean(before);
        node.comment = clean(after);
        compose(node, diagram, marks);
        if (!node.isRoot()) {
            diagramBeforeToMoveBefore(node);
        }
    }

    /** Asks for a diagram of the position after the move when the game is printed, or takes the wish back. */
    public void setDiagram(MoveNode node, boolean on) {
        compose(node, on, node.marks());
    }

    /** Draws these arrows and coloured squares on the position after the move, in place of those that are there. */
    public void setMarks(MoveNode node, List<MoveNode.Mark> marks) {
        compose(node, node.diagram(), marks);
    }

    /** The comment after the move put together anew: the diagram's mark, the arrows and squares, and the text it has. */
    private static void compose(MoveNode node, boolean diagram, List<MoveNode.Mark> marks) {
        String text = node.commentText();
        node.nags.removeIf(n -> n == 220 || n == 221);
        node.comment = clean((diagram ? MoveNode.DIAGRAM + " " : "") + MoveNode.write(marks) + (text == null ? "" : " " + text));
    }

    /** Sets the move-quality symbol: NAG 1..6 for ! ? !! ?? !? ?!, or 0 for none. Other NAGs are kept. */
    public void setSymbol(MoveNode node, int nag) {
        node.nags.removeIf(n -> n >= 1 && n <= 6);
        if (nag >= 1 && nag <= 6) {
            node.nags.add(0, nag);
        }
    }

    /**
     * Adds a symbol other than those of the quality of a move - one for the position, as $14 for
     * "White is a little better" - unless the move has it. One such symbol replaces another: a
     * position has one evaluation.
     */
    public void addNag(MoveNode node, int nag) {
        if (nag >= 10 && nag <= 19) {
            node.nags.removeIf(n -> n >= 10 && n <= 19);
        }
        if (nag > 6 && !node.nags.contains(nag)) {
            node.nags.add(nag);
        }
    }

    /**
     * Sets the symbol for the position after the move: NAG 10 for an equal position, 13 for an
     * unclear one, 14 to 19 for an advantage of White or Black, or 0 for none. Other NAGs are kept.
     */
    public void setEvaluation(MoveNode node, int nag) {
        node.nags.removeIf(n -> n >= 10 && n <= 19);
        if (nag >= 10 && nag <= 19) {
            node.nags.add(nag);
        }
    }

    /** Takes out of the game all comments, symbols, arrows and coloured squares, in the variations too; the variations stay, and the diagrams asked for. */
    public void clearComments() {
        clearComments(root);
    }

    private void clearComments(MoveNode node) {
        setComments(node, null, null);
        setMarks(node, List.of());
        node.nags.removeIf(nag -> nag != 220 && nag != 221);
        for (MoveNode child : node.children) {
            clearComments(child);
        }
    }

    /** Takes out of the game all variations; the main line stays as it is, with its comments and symbols. */
    public void removeVariations() {
        for (MoveNode n = root; n != null; n = n.next()) {
            while (n.children.size() > 1) {
                n.children.remove(1);
            }
        }
    }

    /** Takes out of the game all comments, symbols and variations: the bare main line is left, and the diagrams asked for. */
    public void strip() {
        for (MoveNode n = root; n != null; n = n.next()) {
            while (n.children.size() > 1) {
                n.children.remove(1);
            }
            setComments(n, null, null);
            setMarks(n, List.of());
            n.nags.removeIf(nag -> nag != 220 && nag != 221);
        }
    }

    /** Several games as one: the tree, and how many of the games had another start position and were left out. */
    public record Merged(GameTree tree, int leftOut) {}

    /**
     * Merges games into one, as a repertoire is kept: where the games go the same way they are one
     * line, where they part each goes on as a variation. At every parting the move most of the
     * games played is the main one. The comments, symbols and variations of the games come along,
     * and the last move of each game says which game it was.
     *
     * @param labels what to write after the last move of each game: who played it, where and how it ended
     * @param title  the name of the merged game, in place of an event
     */
    public static Merged merge(List<GameTree> games, List<String> labels, String title) {
        GameTree first = games.get(0);
        GameTree merged = newGame(first.root.board(), first.isChess960());
        merged.tags.put("Event", title);
        Map<MoveNode, Integer> played = new java.util.IdentityHashMap<>();
        int leftOut = 0;
        for (int i = 0; i < games.size(); i++) {
            GameTree game = games.get(i);
            if (!game.root.board().toFen().equals(first.root.board().toFen()) || game.isChess960() != first.isChess960()) {
                leftOut++; // from another position: no moves in common
                continue;
            }
            merged.take(game.root, merged.root);
            MoveNode at = merged.root;
            for (MoveNode n = game.root.next(); n != null; n = n.next()) {
                MoveNode there = merged.childPlaying(at, n.move());
                if (there == null) {
                    break; // a move that could not be taken over
                }
                at = there;
                played.merge(at, 1, Integer::sum);
            }
            if (at != merged.root && labels.get(i) != null && !labels.get(i).isBlank()) {
                String text = at.commentText();
                merged.setComments(at, at.commentBefore, text == null ? labels.get(i) : text + " " + labels.get(i));
            }
        }
        merged.order(merged.root, played);
        return new Merged(merged, leftOut);
    }

    /** Takes the moves after a node of another game over, with what is said about them; what is there already is added to. */
    private void take(MoveNode from, MoveNode to) {
        for (MoveNode move : from.children) {
            MoveNode there;
            try {
                there = play(to, move.move());
            } catch (IllegalArgumentException e) {
                continue; // not a move of this position: left out, with what follows it
            }
            for (int nag : move.nags) {
                if (!there.nags.contains(nag)) {
                    there.nags.add(nag);
                }
            }
            if (there.commentBefore == null) {
                there.commentBefore = move.commentBefore;
            }
            if (there.comment == null) {
                there.comment = move.comment;
            } else if (move.commentText() != null && (there.commentText() == null || !there.commentText().contains(move.commentText()))) {
                setComments(there, there.commentBefore, there.commentText() == null ? move.commentText()
                        : there.commentText() + " " + move.commentText());
            }
            take(move, there);
        }
    }

    /** Puts first, wherever lines part, the move most games played; moves of variations only come after, as they were. */
    private void order(MoveNode node, Map<MoveNode, Integer> played) {
        node.children.sort(java.util.Comparator.comparingInt((MoveNode n) -> -played.getOrDefault(n, 0))); // stable: equals keep their order
        for (MoveNode child : node.children) {
            order(child, played);
        }
    }

    /** What a cleaning takes out of a game: see {@link #clean(Cleaning)}. */
    public record Cleaning(boolean clocks, boolean evals, boolean comments, boolean variations, boolean symbols, boolean tags) {
        public boolean nothing() {
            return !(clocks || evals || comments || variations || symbols || tags);
        }
    }

    /** The tags a cleaning keeps: those every game has, those the list of games shows, and those the moves cannot be read without. */
    private static final java.util.Set<String> KEPT_TAGS = java.util.Set.of("Event", "Site", "Date", "Round", "White", "Black", "Result",
            "WhiteElo", "BlackElo", "ECO", "FEN", "SetUp", "Variant");
    private static final java.util.regex.Pattern CLOCK = java.util.regex.Pattern.compile("\\[%(clk|emt|egt|eet|egd|eed|ts)\\b[^\\]]*\\]");
    private static final java.util.regex.Pattern EVAL = java.util.regex.Pattern.compile("\\[%eval\\b[^\\]]*\\]");
    private static final java.util.regex.Pattern COMMAND = java.util.regex.Pattern.compile("\\[%\\w++[^\\]]*+\\]");

    /**
     * Takes out of the game what other programs and sites put into it: the clock times after the
     * moves, the evaluations of an engine, the comments with the arrows and coloured squares, the
     * variations, the symbols like !? and the tags beyond the usual ones. The moves of the main
     * line stay as they are, and so do the diagrams asked for.
     *
     * @return whether the game is another one now
     */
    public boolean clean(Cleaning what) {
        String before = toPgn();
        if (what.variations()) {
            removeVariations();
        }
        if (what.tags()) {
            tags.keySet().removeIf(tag -> !KEPT_TAGS.contains(tag));
        }
        clean(root, what);
        return !toPgn().equals(before);
    }

    private static void clean(MoveNode node, Cleaning what) {
        boolean diagram = node.diagram();
        List<MoveNode.Mark> marks = what.comments() ? List.of() : node.marks();
        if (what.symbols()) {
            node.nags.clear();
        }
        String after = cleaned(node.commentText(), what);
        node.commentBefore = cleaned(node.commentBefore, what);
        node.comment = after;
        compose(node, diagram, marks);
        for (MoveNode child : node.children) {
            clean(child, what);
        }
    }

    private static String cleaned(String comment, Cleaning what) {
        if (comment == null) {
            return null;
        }
        String text = comment;
        if (what.clocks()) {
            text = CLOCK.matcher(text).replaceAll(" ");
        }
        if (what.evals()) {
            text = EVAL.matcher(text).replaceAll(" ");
        }
        if (what.comments()) {
            // the words go; what a program wrote for itself - a clock time, say - goes only when asked for
            StringBuilder commands = new StringBuilder();
            java.util.regex.Matcher m = COMMAND.matcher(text);
            while (m.find()) {
                if (!m.group().startsWith("[%cal") && !m.group().startsWith("[%csl")) {
                    commands.append(m.group()).append(' ');
                }
            }
            text = commands.toString();
        }
        return clean(text);
    }

    private static String clean(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim().replaceAll("\\s+", " ");
        return t.isEmpty() ? null : t;
    }

    /** The game as PGN text, as accepted by the database. */
    public String toPgn() {
        PgnGame g = new PgnGame();
        g.tags.putAll(tags);
        if (root.next() != null) {
            fill(g.main, root.next());
            if (root.comment != null) {
                PgnMove first = g.main.moves.get(0);
                first.commentBefore = first.commentBefore == null ? root.comment : root.comment + " " + first.commentBefore;
            }
        } else {
            g.main.trailingComment = root.comment;
        }
        StringBuilder sb = new StringBuilder();
        try {
            PgnWriter.write(g, sb);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return sb.toString();
    }

    private static void fill(PgnLine line, MoveNode first) {
        for (MoveNode n = first; n != null; n = n.next()) {
            PgnMove pm = new PgnMove(n.san());
            pm.commentBefore = n.commentBefore;
            pm.commentAfter = n.comment;
            pm.nags.addAll(n.nags);
            if (!n.startsVariation()) {
                // the alternatives to this move are its siblings
                for (int i = 1; i < n.parent().children.size(); i++) {
                    PgnLine variation = new PgnLine();
                    fill(variation, n.parent().children.get(i));
                    pm.variations.add(variation);
                }
            }
            line.moves.add(pm);
        }
    }
}
