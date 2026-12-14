package cz.technecium.openchessdb.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Move;
import cz.technecium.openchessdb.db.chess.San;
import cz.technecium.openchessdb.engine.EngineLine;
import cz.technecium.openchessdb.model.GameTree;
import cz.technecium.openchessdb.model.MoveNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AnnotatorTest {
    private static GameTree game(String... sans) {
        GameTree tree = GameTree.newGame();
        MoveNode at = tree.root();
        int[] legal = new int[Board.MAX_MOVES];
        for (String san : sans) {
            int n = at.board().legalMoves(legal);
            at = tree.play(at, San.parse(at.board(), san, legal, n));
        }
        return tree;
    }

    private static EngineLine line(int rank, Integer cp, Integer mate, String... moves) {
        return new EngineLine(rank, 20, cp, mate, List.of(moves), 1000, 1000);
    }

    /** An engine that finds the move of the game best and the position level, except where the test says otherwise. */
    private static Annotator.Result comment(GameTree tree, Map<Integer, List<EngineLine>> said) throws Exception {
        return comment(tree, said, Annotator.Show.USUAL);
    }

    private static Annotator.Result comment(GameTree tree, Map<Integer, List<EngineLine>> said, Annotator.Show show) throws Exception {
        Annotator.Line game = Annotator.mainLine(tree);
        Map<String, List<EngineLine>> byPosition = new HashMap<>();
        for (int ply = 0; ply < game.moves().size(); ply++) {
            byPosition.put(game.boards().get(ply).toFen(), said.containsKey(ply) ? said.get(ply)
                    : List.of(line(1, 0, null, Move.uci(game.moves().get(ply)))));
        }
        int[] asked = {0};
        List<List<EngineLine>> evals = Annotator.evaluate(game, (board, lines) -> {
            int[] legal = new int[Board.MAX_MOVES];
            board.legalMoves(legal);
            // the position after the last move is not in the game: any move, and level
            return byPosition.getOrDefault(board.toFen(), List.of(line(1, 0, null, Move.uci(legal[0]))));
        },
                (done, of) -> asked[0] = done);
        assertEquals(game.boards().size(), asked[0], "every position is reported");
        return Annotator.comment(game, evals, new Annotator.Options(true, true, "Testfish", 1.0, show));
    }

    private static String movetext(GameTree tree) {
        String pgn = tree.toPgn();
        return pgn.substring(pgn.indexOf("\n\n") + 2).replaceAll("\\s+", " ").trim();
    }

    @Test
    void aNullMoveIsNotJudged() throws Exception {
        // Black passes where the engine sees a move that wins: a pass is no move of the player's to blame
        GameTree tree = game("e4", "--", "d4", "e5");
        Annotator.Result result = comment(tree, Map.of(1, List.of(line(1, 900, null, "e7e5"))));
        assertTrue(result.notes().isEmpty(), result.notes().toString());
        Annotator.apply(tree, result);
        assertTrue(movetext(tree).startsWith("1. e4 -- 2. d4 e5 "), movetext(tree));
    }

    @Test
    void aMoveThatAllowsMateIsMarkedExplainedAndGivenABetterOne() throws Exception {
        GameTree tree = game("e4", "e5", "Qh5", "Nc6", "Bc4", "Nf6", "Qxf7#");
        Annotator.Result result = comment(tree, Map.of(
                0, List.of(line(1, 0, null, "e2e4"), line(2, -500, null, "d2d4")),
                5, List.of(line(1, -30, null, "g7g6", "h5f3", "g8f6"), line(2, -40, null, "d8e7")),
                6, List.of(line(1, null, 1, "h5f7"))));
        Annotator.apply(tree, result);
        String text = movetext(tree);
        assertTrue(text.startsWith("1. e4! {The only move that holds the balance.} 1... e5"), text);
        assertEquals(2, result.notes().size(), "the mate in one gets no praise");
        assertTrue(text.contains("3. Bc4 Nf6?? $18 {Allows mate in 1.} ({Better is} 3... g6 4. Qf3 Nf6 $14) 4. Qxf7#"), text);
        assertTrue(text.contains("{Analysis: Testfish, 1 s per move. White: accuracy 100 %, inaccuracies 0, mistakes 0, blunders 0."
                + " Black: accuracy"), text);
        assertTrue(text.contains("inaccuracies 0, mistakes 0, blunders 1.}"), text);
    }

    @Test
    void whatIsWrittenIsAMatterOfChoice() throws Exception {
        Map<Integer, List<EngineLine>> said = Map.of(
                0, List.of(line(1, 0, null, "e2e4"), line(2, -500, null, "d2d4")),
                2, List.of(line(1, 25, null, "g1f3", "b8c6"), line(2, 20, null, "d1h5")), // another move, as good
                3, List.of(line(1, -20, null, "b8c6")),
                5, List.of(line(1, -30, null, "g7g6", "h5f3", "g8f6"), line(2, -40, null, "d8e7")),
                6, List.of(line(1, null, 1, "h5f7")));

        // numbers only: no marks, no words, no lines
        GameTree tree = game("e4", "e5", "Qh5", "Nc6", "Bc4", "Nf6", "Qxf7#");
        Annotator.apply(tree, comment(tree, said, new Annotator.Show(false, false, true, Annotator.Lines.NONE)));
        String text = movetext(tree);
        assertTrue(text.startsWith("1. e4 {+0.00} 1... e5 {+0.25} 2. Qh5 {+0.20} 2... Nc6 {+0.00} 3. Bc4 {+0.30} 3... Nf6 {#1} 4. Qxf7# {#"), text);
        assertFalse(text.contains("(") || text.contains("?") || text.contains("!") || text.contains("$"), text);

        // marks and the engine's line wherever it would have played otherwise, with the numbers at its end
        tree = game("e4", "e5", "Qh5", "Nc6", "Bc4", "Nf6", "Qxf7#");
        Annotator.apply(tree, comment(tree, said, new Annotator.Show(true, false, true, Annotator.Lines.EVERY_MOVE)));
        text = movetext(tree);
        assertTrue(text.contains("2. Qh5 {+0.20} (2. Nf3 Nc6 $10 {+0.25}) 2... Nc6"), text);
        assertTrue(text.contains("3... Nf6?? $18 {#1} (3... g6 4. Qf3 Nf6 $14 {+0.30}) 4. Qxf7#"), text);
        assertFalse(text.contains("Better is") || text.contains("Allows mate"), text);

        // a second look with other numbers: the numbers give way, the words are not written twice
        Map<Integer, List<EngineLine>> later = new HashMap<>(said);
        later.put(5, List.of(line(1, -45, null, "g7g6", "h5f3", "g8f6"), line(2, -40, null, "d8e7")));
        tree = game("e4", "e5", "Qh5", "Nc6", "Bc4", "Nf6", "Qxf7#");
        Annotator.apply(tree, comment(tree, said, new Annotator.Show(true, true, true, Annotator.Lines.MISTAKES)));
        assertTrue(movetext(tree).contains("3. Bc4 {+0.30} 3... Nf6?? $18 {#1 Allows mate in 1.} ({Better is} 3... g6 4. Qf3 Nf6 $14 {+0.30})"),
                movetext(tree));
        Annotator.apply(tree, comment(tree, later, new Annotator.Show(true, true, true, Annotator.Lines.MISTAKES)));
        assertTrue(movetext(tree).contains("3. Bc4 {+0.45} 3... Nf6?? $18 {#1 Allows mate in 1.} ({Better is} 3... g6 4. Qf3 Nf6 $14 {+0.45})"),
                movetext(tree));

        // words alone
        tree = game("e4", "e5", "Qh5", "Nc6", "Bc4", "Nf6", "Qxf7#");
        Annotator.apply(tree, comment(tree, said, new Annotator.Show(false, true, false, Annotator.Lines.NONE)));
        text = movetext(tree);
        assertTrue(text.contains("3. Bc4 Nf6 {Allows mate in 1.} 4. Qxf7#"), text);
        assertTrue(text.startsWith("1. e4 {The only move that holds the balance.} 1... e5 2. Qh5 Nc6"), text);
    }

    @Test
    void aMoveThatLosesMaterialSaysWhatAndHow() throws Exception {
        GameTree tree = game("e4", "e5", "Nf3", "Nc6", "Nxe5", "Nxe5");
        Annotator.Result result = comment(tree, Map.of(
                4, List.of(line(1, 30, null, "f1b5", "a7a6", "b5a4")),
                5, List.of(line(1, 250, null, "c6e5", "d2d4", "e5c6"))));
        Annotator.apply(tree, result);
        String text = movetext(tree);
        assertTrue(text.contains("3. Nxe5?? $17 {Loses a piece for a pawn after 3...Nxe5.} ({Better is} 3. Bb5 a6 4. Ba4 $14) 3... Nxe5"), text);

        Annotator.apply(tree, result);
        assertEquals(text, movetext(tree), "a second run writes nothing twice");
    }

    @Test
    void whatTheGameHoldsStaysUnlessItIsStripped() throws Exception {
        GameTree tree = game("e4", "e5", "Nf3", "Nc6", "Nxe5", "Nxe5");
        MoveNode e5 = tree.root().next().next();
        tree.setComments(e5, null, "My own words.");
        tree.play(tree.root(), tree.root().board().copy().legalMoves(new int[Board.MAX_MOVES]) > 0 ? firstMove(tree) : 0);
        Annotator.Result result = comment(tree, Map.of());
        Annotator.apply(tree, result);
        assertTrue(movetext(tree).contains("{My own words.}"), movetext(tree));
        assertTrue(movetext(tree).contains("Nxe5 {Analysis: Testfish"), movetext(tree));

        tree.strip();
        assertEquals("1. e4 e5 2. Nf3 Nc6 3. Nxe5 Nxe5 *", movetext(tree));
    }

    /** A move other than the game's first one: 1.a3. */
    private static int firstMove(GameTree tree) {
        int[] legal = new int[Board.MAX_MOVES];
        int n = tree.root().board().legalMoves(legal);
        return San.parse(tree.root().board(), "a3", legal, n);
    }
}
