package cz.openchessdb.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import cz.openchessdb.TrialLessons;
import cz.openchessdb.model.GameTree;
import cz.openchessdb.model.MoveNode;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** A lesson between two ends of the application, over the real service. */
class LessonTest {
    /** What one end heard, as lines. */
    private static class Ear implements Lesson.Listener {
        final BlockingQueue<String> heard = new LinkedBlockingQueue<>();
        volatile Lesson.State state;

        @Override
        public void began(String code, String room) {
            heard.add("began " + code + " " + room);
        }

        @Override
        public void state(Lesson.State state) {
            this.state = state;
            heard.add("state " + state.path());
        }

        @Override
        public void chat(String from, String text) {
            heard.add("chat " + from + ": " + text);
        }

        @Override
        public void people(List<Lesson.Person> people) {
            heard.add("people " + people.stream().map(p -> (p.trainer() ? "*" : "") + p.name()).toList());
        }

        @Override
        public void waiting(boolean on) {
            heard.add("waiting " + on);
        }

        @Override
        public void over(String reason) {
            heard.add("over " + reason);
        }

        String next() throws InterruptedException {
            String line = heard.poll(15, TimeUnit.SECONDS);
            assertNotNull(line, "something is heard");
            return line;
        }
    }

    @Test
    void theTrainersBoardReachesTheOthers() throws Exception {
        try (TrialLessons server = TrialLessons.start()) {
            String service = "http://127.0.0.1:" + server.port();
            Ear trainerEar = new Ear(), otherEar = new Ear();
            Lesson trainer = Lesson.lead(service, "  Anna \n Nov\u00e1kov\u00e1 ", trainerEar);
            String[] began = trainerEar.next().split(" ");
            assertEquals("began", began[0]);
            String code = began[1];
            assertEquals("people [*Anna Nov\u00e1kov\u00e1]", trainerEar.next());
            assertTrue(trainer.trainer());
            assertEquals(service + "/?" + code, Lesson.link(service, code));
            assertEquals("https://meet.jit.si/" + began[2], Lesson.video(began[2]));
            // a lesson with video of its own: the way into its room is after the #, which the browser keeps to itself
            assertEquals("https://openchessdb.cz/lesson/video.html#c=ABCDEF&u=livekit&t=aa.bb.cc",
                    Lesson.videoPage("https://openchessdb.cz/lesson", "ABCDEF", "livekit", "aa.bb.cc"));
            assertEquals("http://localhost:8787/video.html#c=ABCDEF&u=wss%3A%2F%2Flive.example.org&t=aa.bb.cc",
                    Lesson.videoPage("http://localhost:8787/", "ABCDEF", "wss://live.example.org", "aa.bb.cc"));

            // a game with a variation, a comment and an arrow; the board is at the move of the variation
            GameTree game = GameTree.newGame();
            game.tags().put("White", "A \"quoted\" name");
            MoveNode e4 = play(game, game.root(), "e2e4"), e5 = play(game, e4, "e7e5");
            MoveNode c5 = play(game, e4, "c7c5");
            game.setComments(c5, null, "The Sicilian\nis sharp");
            game.setMarks(c5, List.of(new MoveNode.Mark('G', 12, 28), new MoveNode.Mark('R', 27, -1)));
            trainer.show(game, c5, true);

            Lesson other = Lesson.join(service, code.toLowerCase(), "Petr", otherEar);
            assertEquals("began " + code + " " + began[2], otherEar.next());
            assertEquals("state [0, 1]", otherEar.next(), "the first move, then its second answer");
            assertFalse(other.trainer());
            Lesson.State state = otherEar.state;
            assertTrue(state.flipped());
            assertTrue(state.pgn().contains("1. e4 e5") && state.pgn().contains("c5") && state.pgn().contains("The Sicilian"), state.pgn());
            assertEquals("people [*Anna Nov\u00e1kov\u00e1, Petr]", otherEar.next());
            assertEquals("people [*Anna Nov\u00e1kov\u00e1, Petr]", trainerEar.next());

            // the same board is not sent twice; another place in the game is
            trainer.show(game, c5, true);
            trainer.show(game, e5, false);
            assertEquals("state [0, 0]", otherEar.next());
            assertFalse(otherEar.state.flipped());

            other.say("  Dobr\u00fd\n den ");
            assertEquals("chat Petr: Dobr\u00fd den", otherEar.next());
            assertEquals("chat Petr: Dobr\u00fd den", trainerEar.next());

            // the trainer ends the lesson: it is over for the others
            trainer.close();
            assertEquals("over null", otherEar.next());

            // a code that is none
            Ear lost = new Ear();
            Lesson.join(service, "XXXXXX", "Eva", lost);
            assertEquals("over nolesson", lost.next());
        }
    }

    @Test
    void theBoardIsWrittenForThePageInABrowserToo() {
        GameTree game = GameTree.newGame();
        MoveNode e4 = play(game, game.root(), "e2e4"), c5 = play(game, e4, "c7c5");
        game.setComments(c5, null, "Sharp \"and\" good");
        game.setMarks(c5, List.of(new MoveNode.Mark('G', 12, 28), new MoveNode.Mark('R', 27, -1)));
        String json = Lesson.write(game, c5, false);
        assertTrue(Json.parse(json) instanceof java.util.Map<?, ?>, json);
        java.util.Map<?, ?> state = (java.util.Map<?, ?>) Json.parse(json);
        assertEquals("rnbqkbnr/pp1ppppp/8/2p5/4P3/8/PPPP1PPP/RNBQKBNR w KQkq c6 0 2", state.get("fen"));
        assertEquals("c7c5", state.get("last"));
        assertEquals("1. e4 c5", state.get("moves"));
        assertEquals("Sharp \"and\" good", state.get("comment"));
        assertEquals(List.of("Rd4", "Ge2e4"), state.get("marks"), "squares first, as the game keeps them");
        assertEquals("\"a\\\"b\\\\c\\n\\u0001\"", Lesson.quote("a\"b\\c\n\u0001"));
        assertEquals(null, Lesson.read("not json"));
        assertEquals(null, Lesson.read("{\"fen\":\"x\"}"));
    }

    @Test
    void theOthersGetOnlyWhatTheTrainerHasShown() {
        // 1. e4 (1. d4 d5) 1... e5 (1... c5 2. Nf3) 2. Nf3 Nc6, with a comment that gives the plan away
        GameTree game = GameTree.newGame();
        MoveNode e4 = play(game, game.root(), "e2e4"), d4 = play(game, game.root(), "d2d4");
        play(game, d4, "d7d5");
        MoveNode e5 = play(game, e4, "e7e5"), c5 = play(game, e4, "c7c5"), nf3 = play(game, e5, "g1f3");
        MoveNode c5nf3 = play(game, c5, "g1f3");
        play(game, nf3, "b8c6");
        game.setComments(nf3, null, "The plan.");
        // the trainer has been at 1. e4 and 1... c5 only
        java.util.Set<MoveNode> shown = java.util.Set.of(e4, c5);
        game.tags().put("Result", "0-1");
        game.tags().put("ECO", "C44");
        game.tags().put("White", "Trainer");
        java.util.Map<?, ?> state = (java.util.Map<?, ?>) Json.parse(Lesson.write(game, c5, false, shown::contains));
        String pgn = (String) state.get("pgn");
        assertTrue(pgn.contains("1. e4 c5"), pgn);
        assertFalse(pgn.contains("d4") || pgn.contains("e5") || pgn.contains("Nf3") || pgn.contains("plan"), pgn);
        assertEquals("[0.0, 0.0]", String.valueOf(state.get("path")), "1... c5 is the only answer the others know");
        assertEquals("1. e4 c5", state.get("moves"));
        assertTrue(game.toPgn().contains("The plan."), "the trainer's own game is as it was");
        assertFalse(pgn.contains("0-1") || pgn.contains("C44"), "nor how the game ended and what it became: " + pgn);
        assertTrue(pgn.contains("Trainer"), pgn);
        assertEquals("0-1", game.tags().get("Result"));
        // the way to a move as the others know it, and back to the move
        assertEquals(List.of(0, 0), Lesson.shownPath(c5, shown::contains));
        assertEquals(List.of(0, 1), Lesson.shownPath(c5, null), "with everything shown it is the second answer");
        assertSame(c5, Lesson.shownAt(game.root(), List.of(0, 0), shown::contains));
        assertSame(e5, Lesson.shownAt(game.root(), List.of(0, 0), null));
        assertNull(Lesson.shownAt(game.root(), List.of(0, 1), shown::contains), "nothing there for the others");
        assertNull(Lesson.shownAt(game.root(), List.of(0, 0, 0), shown::contains));
        assertSame(c5nf3, Lesson.shownAt(game.root(), List.of(0, 1, 0), null));
        // with everything shown the game goes whole
        assertEquals(Lesson.write(game, c5, false), Lesson.write(game, c5, false, null));
        // at the start, with nothing shown, the others have the tags and no move
        java.util.Map<?, ?> start = (java.util.Map<?, ?>) Json.parse(Lesson.write(game, game.root(), false, n -> false));
        assertFalse(((String) start.get("pgn")).contains("e4"), (String) start.get("pgn"));
        assertEquals("[]", String.valueOf(start.get("path")));
    }

    private static MoveNode play(GameTree game, MoveNode at, String uci) {
        int[] legal = new int[cz.openchessdb.db.chess.Board.MAX_MOVES];
        int n = at.board().legalMoves(legal);
        for (int i = 0; i < n; i++) {
            if (cz.openchessdb.db.chess.Move.uci(legal[i]).equals(uci)) {
                return game.play(at, legal[i]);
            }
        }
        throw new IllegalArgumentException(uci);
    }

    @Test
    void boardsGoAtAPaceTheServiceTakesAndAGameTooBigIsNotSent() throws Exception {
        try (TrialLessons server = TrialLessons.start()) {
            String service = "http://127.0.0.1:" + server.port();
            List<String> told = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
            Ear trainerEar = new Ear() {
                @Override
                public void tooBig(boolean on) {
                    told.add("big " + on);
                }
            };
            Ear otherEar = new Ear();
            Lesson trainer = Lesson.lead(service, "Anna", trainerEar);
            String code = trainerEar.next().split(" ")[1];
            trainerEar.next();
            GameTree game = GameTree.newGame();
            MoveNode e4 = play(game, game.root(), "e2e4");
            play(game, play(game, e4, "e7e5"), "g1f3");
            // a hundred boards at once - an arrow key held down - are no flood: few go, and the last one is the last
            MoveNode at = game.root();
            for (int i = 0; i < 100; i++) {
                at = at.children().isEmpty() ? game.root() : at.children().get(0);
                trainer.show(game, at, i % 2 == 0);
            }
            trainer.show(game, e4, false);
            Thread.sleep(600);
            Lesson other = Lesson.join(service, code, "Petr", otherEar);
            assertEquals("began", otherEar.next().split(" ")[0]);
            assertEquals("state [0]", otherEar.next(), "the lesson goes on, with the board that was shown last");
            assertEquals(List.of(), told);
            // a game the service would not take is not sent: the trainer is told, and again when it fits
            game.setComments(e4, null, "x".repeat(Lesson.MOST_BYTES));
            trainer.show(game, game.root(), false);
            Thread.sleep(400);
            game.setComments(e4, null, "short");
            trainer.show(game, game.root(), false);
            Thread.sleep(400);
            assertEquals(List.of("big true", "big false"), told);
            other.close();
            trainer.close();
        }
    }
}
