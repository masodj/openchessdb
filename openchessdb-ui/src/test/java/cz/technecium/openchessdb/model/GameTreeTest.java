package cz.technecium.openchessdb.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.db.ChessDatabase;
import cz.technecium.openchessdb.db.Game;
import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.San;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GameTreeTest {
    @TempDir
    Path tmp;

    /** Plays a move given in SAN, as the board would after a drag. */
    private static MoveNode play(GameTree t, MoveNode at, String san) {
        int[] legal = new int[Board.MAX_MOVES];
        int n = at.board().legalMoves(legal);
        int move = San.parse(at.board(), san, legal, n);
        assertTrue(move >= 0, san);
        return t.play(at, move);
    }

    private static String movetext(String pgn) {
        return pgn.substring(pgn.indexOf("\n\n") + 2).trim().replace('\n', ' ');
    }

    @Test
    void arrowsAndColouredSquaresAreKeptWithTheMove() {
        GameTree t = GameTree.newGame();
        MoveNode e4 = play(t, t.root(), "e4");
        MoveNode e5 = play(t, e4, "e5");
        assertEquals(java.util.List.of(), e4.marks());

        // drawn on the board: an arrow e4-e5 in green, the square d4 in red
        java.util.List<MoveNode.Mark> drawn = java.util.List.of(new MoveNode.Mark('R', 27, -1), new MoveNode.Mark('G', 28, 36));
        t.setMarks(e4, drawn);
        assertEquals(drawn, e4.marks());
        assertNull(e4.commentText(), "they are no text");
        assertEquals("1. e4 {[%csl Rd4][%cal Ge4e5]} 1... e5 *", movetext(t.toPgn()));

        // a comment, a diagram and the marks get on with each other
        t.setComments(e4, null, "The centre.");
        t.setDiagram(e4, true);
        assertEquals(drawn, e4.marks());
        assertEquals("The centre.", e4.commentText());
        assertTrue(e4.diagram());
        assertEquals("1. e4 {[#] [%csl Rd4][%cal Ge4e5] The centre.} 1... e5 *", movetext(t.toPgn()));
        t.setDiagram(e4, false);
        t.setComments(e4, null, null);
        assertEquals(drawn, e4.marks(), "a comment taken away leaves the marks");
        t.setMarks(e4, java.util.List.of());
        assertNull(e4.comment());

        // as other programs write them: in any order, several tags, with spaces; what is not a mark is passed over
        t.setComments(e5, null, "Good. [%cal Rd1h5, Yg1f3,Gd1h5,Xz9z9,Be4e4] [%csl Bf7] and [%csl Gh5,Bf7] [%eval 0.3]");
        assertEquals(java.util.List.of(new MoveNode.Mark('B', 53, -1), new MoveNode.Mark('G', 39, -1), new MoveNode.Mark('R', 3, 39),
                new MoveNode.Mark('Y', 6, 21)), e5.marks(), "the squares first, as they are written");
        assertEquals("Good. and [%eval 0.3]", e5.commentText());
        t.setMarks(t.root(), java.util.List.of(new MoveNode.Mark('Y', 12, 28)));
        assertEquals("{[%cal Ye2e4]} 1. e4", movetext(t.toPgn()).substring(0, 20));

        // those of the start position are written before the first move, and are read back from there
        GameTree again = GameTree.newGame();
        MoveNode d4 = play(again, again.root(), "d4");
        again.setComments(d4, "Queen's pawn. [%cal Gd2d4] [%csl Rd4]", null);
        assertEquals(java.util.List.of(new MoveNode.Mark('R', 27, -1), new MoveNode.Mark('G', 11, 27)), again.root().marks());
        assertEquals("Queen's pawn.", d4.commentBefore());
        assertEquals("{[%csl Rd4][%cal Gd2d4] Queen's pawn.} 1. d4 *", movetext(again.toPgn()));

        // removing the comments of the game removes them too
        t.clearComments();
        assertEquals(java.util.List.of(), e5.marks());
        assertEquals(java.util.List.of(), t.root().marks());
        assertEquals("1. e4 e5 *", movetext(t.toPgn()));
    }

    @Test
    void movesVariationsAndComments() {
        GameTree t = GameTree.newGame();
        MoveNode e4 = play(t, t.root(), "e4");
        MoveNode e5 = play(t, e4, "e5");
        MoveNode nf3 = play(t, e5, "Nf3");
        assertEquals("1. e4 e5 2. Nf3 *", movetext(t.toPgn()));
        assertEquals(2, nf3.moveNumber());
        assertTrue(nf3.white());

        // a different move where the line already continues becomes a variation
        MoveNode c5 = play(t, e4, "c5");
        assertTrue(c5.startsVariation());
        assertFalse(t.isMainLine(c5));
        assertTrue(t.isMainLine(nf3));
        MoveNode c3 = play(t, c5, "c3");
        assertFalse(c3.startsVariation(), "the variation's own continuation");
        assertFalse(t.isMainLine(c3));
        assertEquals("1. e4 e5 (1... c5 2. c3) 2. Nf3 *", movetext(t.toPgn()));

        // the same move again just walks the tree
        assertSame(e5, play(t, e4, "e5"));
        assertSame(c5, play(t, e4, "c5"));
        assertEquals(2, e4.children().size());

        t.setComments(e4, "King's pawn.", "  Best by\n test. ");
        t.setSymbol(e4, 1);
        t.setSymbol(c5, 5);
        t.setSymbol(c5, 3);
        t.setComments(c3, null, "Alapin");
        assertEquals("!", e4.symbol());
        assertEquals("!!", c5.symbol());
        assertEquals("{King's pawn.} 1. e4! {Best by test.} 1... e5 (1... c5!! 2. c3 {Alapin}) 2. Nf3 *",
                movetext(t.toPgn()));
        t.setSymbol(e4, 0);
        t.setComments(e4, " ", "");
        assertNull(e4.comment());
        assertEquals("", e4.symbol());

        // promoting from anywhere inside the variation swaps it with the main line
        t.promote(c3);
        assertTrue(t.isMainLine(c3));
        assertTrue(e5.startsVariation());
        assertEquals("1. e4 c5!! (1... e5 2. Nf3) 2. c3 {Alapin} *", movetext(t.toPgn()));

        // deleting a move removes what follows and returns the move before it
        assertSame(e4, t.delete(e5));
        assertSame(c5, t.delete(c3));
        assertEquals("1. e4 c5!! *", movetext(t.toPgn()));
        assertSame(t.root(), t.delete(t.root()));
        assertEquals("*", movetext(t.toPgn()));

        assertThrows(IllegalArgumentException.class, () -> t.play(t.root(), 12345));
    }

    @Test
    void editingAGameFromTheDatabase() throws Exception {
        String pgn = """
                [Event "Annotated"]
                [Site "Praha"]
                [Date "2024.05.01"]
                [Round "3"]
                [White "Alpha"]
                [Black "Beta"]
                [Result "1-0"]
                [Annotator "me"]

                {Intro} 1. e4! {best by test} e5 (1... c5 {Sicilian} 2. Nf3 (2. c3 $5 d5) 2... d6) (1... e6 2. d4)
                2. Nf3 $14 Nc6 3. Bb5 a6 {final} 1-0
                """;
        try (ChessDatabase db = ChessDatabase.create(tmp.resolve("games.tby"))) {
            int id = db.addGame(pgn);
            Game stored = db.game(id);

            GameTree t = GameTree.of(stored);
            assertEquals(stored.pgn(), t.toPgn(), "loading and writing back changes nothing");
            assertEquals("me", t.tags().get("Annotator"));

            // edit: a comment, a new variation at move 3, new game data
            MoveNode nc6 = t.root().next().next().next().next();
            assertEquals("Nc6", nc6.san());
            MoveNode bc4 = play(t, nc6, "Bc4");
            assertTrue(bc4.startsVariation());
            play(t, bc4, "Bc5");
            t.setComments(bc4, null, "the Italian");
            t.tags().put("White", "Alpha, A.");
            assertEquals(id, db.replaceGame(id, t.toPgn()), "annotations only: the game keeps its id");

            Game edited = db.game(id);
            assertEquals("Alpha, A.", edited.info().white());
            assertEquals("the Italian", edited.moves().get(4).variations().get(0).moves().get(0).comment());
            assertEquals(t.toPgn(), GameTree.of(edited).toPgn());

            // a new move at the end of the main line changes the game itself; it keeps its id all the same
            MoveNode a6 = GameTree.of(edited).root();
            GameTree t2 = GameTree.of(edited);
            MoveNode last = t2.root();
            while (last.next() != null) last = last.next();
            assertEquals("a6", last.san());
            play(t2, last, "Ba4");
            int newId = db.replaceGame(id, t2.toPgn());
            assertEquals(id, newId);
            assertEquals(7, db.game(newId).plyCount());
            assertEquals(1, db.gameCount());
        }
    }

    @Test
    void gameFromACustomPosition() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(tmp.resolve("games.tby"))) {
            int id = db.addGame("[FEN \"8/P7/8/8/8/8/k7/7K w - - 0 60\"]\n\n60. a8=Q+ Kb3 *");
            GameTree t = GameTree.of(db.game(id));
            assertEquals(60, t.root().next().moveNumber());
            MoveNode kb3 = t.root().next().next();
            play(t, kb3, "Qb8+");
            assertEquals("60. a8=Q+ Kb3 61. Qb8+ *", movetext(t.toPgn()));
            assertEquals("8/P7/8/8/8/8/k7/7K w - - 0 60", t.tags().get("FEN"));
        }
    }
}
