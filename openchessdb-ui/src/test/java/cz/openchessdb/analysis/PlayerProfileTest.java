package cz.openchessdb.analysis;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.openchessdb.Texts;
import cz.openchessdb.db.ChessDatabase;
import cz.openchessdb.db.chess.Board;
import cz.openchessdb.db.chess.Move;
import cz.openchessdb.engine.EngineLine;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlayerProfileTest {
    @TempDir
    Path tmp;

    @BeforeEach
    void english() {
        Texts.setLanguage(Locale.ENGLISH); // the assertions quote English texts
    }

    private static String game(String white, String black, String result, String date, int whiteElo, int blackElo, String moves) {
        return "[White \"" + white + "\"]\n[Black \"" + black + "\"]\n[Result \"" + result + "\"]\n[Date \"" + date + "\"]\n"
                + (whiteElo > 0 ? "[WhiteElo \"" + whiteElo + "\"]\n" : "") + (blackElo > 0 ? "[BlackElo \"" + blackElo + "\"]\n" : "")
                + "\n" + moves + " " + result + "\n";
    }

    private ChessDatabase database(String... games) throws Exception {
        ChessDatabase db = ChessDatabase.create(tmp.resolve("games.tby"));
        for (String game : games) {
            db.addGame(game);
        }
        return db;
    }

    @Test
    void noCommonAnswerOfTheOpponentsIsLostFromTheLines() throws Exception {
        try (ChessDatabase db = database(
                game("Novak, Jan", "A", "1-0", "2020.01.01", 0, 0, "1. e4 e5 2. Nf3 Nc6"),
                game("Novak, Jan", "B", "1-0", "2020.01.02", 0, 0, "1. e4 e5 2. Nf3 d6"),
                game("Novak, Jan", "C", "1-0", "2020.01.03", 0, 0, "1. e4 c5 2. Nf3 d6"),
                game("Novak, Jan", "D", "1-0", "2020.01.04", 0, 0, "1. e4 c5 2. Nf3 e6"),
                game("Novak, Jan", "E", "1-0", "2020.01.05", 0, 0, "1. e4 c5 2. c3 d5"),
                game("Novak, Jan", "F", "1-0", "2020.01.06", 0, 0, "1. e4 e6 2. d4 d5"),
                game("Novak, Jan", "G", "1-0", "2020.01.07", 0, 0, "1. e4 e6 2. d3 d5"))) {
            PlayerProfile.Profile p = PlayerProfile.of(db, Set.of("Novak, Jan"), PlayerProfile.Side.WHITE, null);
            // against the Sicilian the move played most; against the French, where every game went its own way, 1. e4 stands for it
            assertEquals(List.of(List.of("e4"), List.of("e4", "c5", "Nf3"), List.of("e4", "e5", "Nf3")),
                    p.whiteLines().stream().map(PlayerProfile.Line::sans).toList());
            assertEquals(7, p.whiteLines().get(0).ids().length);
        }
    }

    @Test
    void resultsAndOpeningsOfAPlayer() throws Exception {
        try (ChessDatabase db = database(
                game("Novak, Jan", "Adam, A", "1-0", "2020.03.01", 2000, 2100, "1. e4 e5 2. Nf3 Nc6 3. Bb5 a6 4. Ba4 Nf6"),
                game("Novak, Jan", "Adam, A", "1/2-1/2", "2021.05.01", 2010, 2105, "1. e4 e5 2. Nf3 Nc6 3. Bb5 a6 4. Bxc6 dxc6"),
                game("Novak, Jan", "Bily, B", "0-1", "2021.06.01", 2010, 0, "1. e4 c5 2. Nf3 d6"),
                game("Cerny, C", "Novak, Jan", "0-1", "2022.01.01", 1700, 2020, "1. d4 d5 2. c4 e6"),
                game("Cerny, C", "Novak, J", "1-0", "2022.02.01", 0, 0, "1. d4 d5 2. c4 c6"),
                game("Novakova, Jana", "Dlouhy, D", "1-0", "2022.03.01", 0, 0, "1. e4 e5"),
                game("Novak, Jan", "Bily, B", "*", "2023.01.01", 0, 0, "1. e4 e5 2. Nf3"))) {
            Set<String> name = Set.of("Novak, Jan");
            PlayerProfile.Profile p = PlayerProfile.of(db, name, PlayerProfile.Side.BOTH, null);
            assertArrayEquals(new int[] {0, 1, 2, 3, 6}, p.ids(), "the name exactly: neither Novak, J nor Novakova");
            assertEquals(1, p.unfinished());
            assertEquals(new PlayerProfile.Score(1, 1, 1), p.white());
            assertEquals(new PlayerProfile.Score(1, 0, 0), p.black());
            assertEquals(new PlayerProfile.Score(2, 1, 1), p.total());
            assertEquals(62.5, p.total().percent());
            assertEquals(2020, p.firstYear());
            assertEquals(2023, p.lastYear());
            assertEquals(2000, p.lowestElo());
            assertEquals(2020, p.highestElo());
            assertEquals(List.of(2020, 2021, 2022), p.years().stream().map(PlayerProfile.Year::year).toList());
            assertEquals(new PlayerProfile.Score(0, 1, 1), p.years().get(1).score());
            // three opponents with a rating: 2100, 2105 and 1700; two and a half points of three
            assertEquals(3, p.rated());
            assertEquals(Math.round((2100 + 2105 + 1700) / 3.0 + 800 * 2.5 / 3 - 400), p.performance());
            assertEquals(List.of(1, 4), p.bands().stream().map(PlayerProfile.Band::band).toList());
            assertEquals(new PlayerProfile.Score(1, 1, 0), p.bands().get(0).score());
            assertEquals(1, p.length().shortLosses().length);
            assertEquals(List.of("Adam, A"), p.opponents().stream().map(PlayerProfile.Opponent::name).toList(), "met twice or more, with a result");

            // as White: the line two games share, to the last move of White before they part
            assertEquals(1, p.whiteLines().size());
            PlayerProfile.Line ruy = p.whiteLines().get(0);
            assertEquals(List.of("e4", "e5", "Nf3", "Nc6", "Bb5"), ruy.sans());
            assertTrue(ruy.name().startsWith("Ruy Lopez"), ruy.name());
            assertTrue(ruy.eco().startsWith("C"), ruy.eco());
            assertEquals(new PlayerProfile.Score(1, 1, 0), ruy.score());
            assertEquals(2103, ruy.opponentElo());
            assertArrayEquals(new int[] {0, 1}, ruy.ids());
            assertTrue(p.blackLines().isEmpty(), "one game is no habit");

            // both spellings of the name
            PlayerProfile.Profile both = PlayerProfile.of(db, Set.of("Novak, Jan", "Novak, J"), PlayerProfile.Side.BLACK, null);
            assertArrayEquals(new int[] {3, 4}, both.ids());
            assertEquals(List.of("d4", "d5"), both.blackLines().get(0).sans(), "to the move of Black: c4 was White's choice");
            assertTrue(both.blackLines().get(0).name().startsWith("Queen's Pawn"), both.blackLines().get(0).name());

            assertArrayEquals(new int[] {0, 1, 2, 6}, PlayerProfile.games(db, name, PlayerProfile.Side.WHITE, null));
            assertArrayEquals(new int[] {1, 3}, PlayerProfile.games(db, name, PlayerProfile.Side.BOTH, new int[] {1, 3, 4, 5}));
            assertArrayEquals(new int[] {6, 3, 2}, PlayerProfile.latest(db, p.ids(), 3), "the newest first");

            String page = ProfileReport.html(p, null, "", 0, ProfileReport.Style.PAPER);
            assertTrue(page.contains("<h1>Novak, Jan</h1>"), page);
            assertTrue(page.contains("href=\"games:0,1\""), page);
            assertTrue(page.contains("1. e4 e5 2. Nf3 Nc6 3. Bb5<"), page);
            assertTrue(page.contains("Games without a result, which do not count: 1."), page);
            assertFalse(page.contains("Frequent mistakes"));
            assertFalse(ProfileReport.withoutLinks(page).contains("games:"));
            assertTrue(ProfileReport.html(PlayerProfile.of(db, Set.of("Nobody"), PlayerProfile.Side.BOTH, null), null, "", 0,
                    ProfileReport.Style.PAPER).contains("no games"));
        }
    }

    @Test
    void theLatestGamesAreThoseWithTheLatestDates() throws Exception {
        try (ChessDatabase db = database(
                game("Novak, Jan", "Adam, A", "1-0", "2021.06.01", 0, 0, "1. e4 e5"),
                game("Novak, Jan", "Adam, A", "1-0", "????.??.??", 0, 0, "1. c4 e5"),
                game("Novak, Jan", "Adam, A", "1-0", "2021.??.??", 0, 0, "1. c4 c5"),
                game("Novak, Jan", "Adam, A", "1-0", "2022.01.01", 0, 0, "1. d4 d5"),
                "[White \"Novak, Jan\"]\n[Black \"Adam, A\"]\n[Result \"1-0\"]\n[Date \"2024.01.01\"]\n\n1-0\n")) {
            int[] ids = PlayerProfile.games(db, Set.of("Novak, Jan"), PlayerProfile.Side.BOTH, null);
            assertEquals(5, ids.length);
            assertArrayEquals(new int[] {3, 0, 2, 1}, PlayerProfile.latest(db, ids, 10),
                    "a game without a date is the oldest, one without moves is none for an engine");
            assertArrayEquals(new int[] {3, 0}, PlayerProfile.latest(db, ids, 2));
        }
    }

    @Test
    void positionsHaveNames() {
        assertTrue(OpeningNames.size() > 3000, "the table is there: " + OpeningNames.size());
        Board b = Board.start();
        assertNull(OpeningNames.of(List.of(b)));
        String najdorf = "Sicilian Defense: Najdorf Variation, English Attack";
        assertEquals(najdorf, OpeningNames.localized(najdorf));
        Texts.setLanguage(Locale.forLanguageTag("cs"));
        try {
            assertEquals("Sicilská obrana, Najdorfova varianta", OpeningNames.localized(najdorf), "the longest part that has a Czech name");
            assertEquals("Sicilská obrana", OpeningNames.localized("Sicilian Defense: Bowdler Attack"));
            assertEquals("Španělská hra", OpeningNames.localized("Ruy Lopez"));
            assertEquals("Hra dvou jezdců v obraně, Traxlerův protiútok",
                    OpeningNames.localized("Italian Game: Two Knights Defense, Traxler Counterattack, Bishop Sacrifice Line"));
            assertEquals("Bongcloud Attack", OpeningNames.localized("Bongcloud Attack"), "no Czech name: the English one");
            assertNull(OpeningNames.localized(null));
        } finally {
            Texts.setLanguage(Locale.ENGLISH);
        }
        assertEquals("1. e4 c5 2. Nf3", ProfileReport.moves(List.of("e4", "c5", "Nf3"), 0));
        assertEquals("1... c5 2. Nf3", ProfileReport.moves(List.of("e4", "c5", "Nf3"), 1));
    }

    private static EngineLine line(int cp, String move) {
        return new EngineLine(1, 20, cp, null, List.of(move), 1000, 1000);
    }

    @Test
    void theSameBadMoveInTwoGamesIsAHabit() throws Exception {
        try (ChessDatabase db = database(
                game("Novak, Jan", "Adam, A", "0-1", "2020.03.01", 0, 0, "1. e4 e5 2. Qh5 Nc6 3. Bc4 g6"),
                game("Novak, Jan", "Bily, B", "1-0", "2021.03.01", 0, 0, "1. e4 e5 2. Qh5 Nc6 3. Nf3 g6"),
                game("Cerny, C", "Novak, Jan", "1-0", "2022.03.01", 0, 0, "1. d4 d5"))) {
            Board b = Board.start();
            int[] legal = new int[Board.MAX_MOVES];
            Map<String, List<EngineLine>> said = new HashMap<>();
            for (String uci : new String[] {"e2e4", "e7e5"}) {
                play(b, uci, legal);
            }
            said.put(b.toFen(), List.of(line(50, "g1f3"))); // with the knight's move White is a little better
            play(b, "d1h5", legal);
            said.put(b.toFen(), List.of(line(300, "b8c6"))); // after the queen's move Black is much better
            int[] asked = {0};
            Annotator.Evaluator engine = (board, lines) -> {
                asked[0]++;
                board.legalMoves(legal);
                return said.getOrDefault(board.toFen(), List.of(line(0, Move.uci(legal[0]))));
            };
            int[] progress = new int[4];
            Set<String> name = Set.of("Novak, Jan");
            PlayerMistakes.Mistakes m = PlayerMistakes.of(db, name, new int[] {0, 1, 2}, engine, (done, of, game, games) -> {
                progress[0] = done;
                progress[1] = of;
                progress[2] = game;
                progress[3] = games;
            });
            assertTrue(m.complete());
            assertEquals(3, m.games());
            assertArrayEquals(new int[] {17, 17, 3, 3}, progress);
            assertEquals(11, asked[0], "the positions the games share - five the first two, the start all three - are looked at once");
            assertEquals(7, m.all().moves(), "the player's moves only: three, three and one");
            assertEquals(2, m.all().blunders());
            assertEquals(2, m.phases()[0].blunders(), "in the opening");
            assertEquals(2, m.standings()[2].blunders(), "from a level position");
            assertEquals(Map.of(Annotator.Kind.OTHER, 2), m.kinds());
            assertEquals(1, m.repeated().size());
            PlayerMistakes.Repeated habit = m.repeated().get(0);
            assertEquals(List.of("e4", "e5", "Qh5"), habit.sans());
            assertEquals("Nf3", habit.best());
            assertEquals(2, habit.grade());
            assertArrayEquals(new int[] {0, 1}, habit.ids());
            assertTrue(m.all().accuracy() < 100 && m.all().accuracy() > 50, "two bad moves of seven: " + m.all().accuracy());

            String page = ProfileReport.html(PlayerProfile.of(db, name, PlayerProfile.Side.BOTH, null), m, "Testfish", 0.5, ProfileReport.Style.PAPER);
            assertTrue(page.contains("Analysis by Testfish, 0.5 s per move; games analysed: 3."), page);
            assertTrue(page.contains("<b>2. Qh5??</b>") && page.contains("Nf3 is better"), page);

            // stopped in the second game: the first is the result
            int[] calls = {0};
            Thread.currentThread().interrupt();
            PlayerMistakes.Mistakes part = PlayerMistakes.of(db, name, new int[] {2, 0}, (board, lines) -> {
                if (++calls[0] > 3) {
                    Thread.interrupted();
                    throw new InterruptedException();
                }
                return engine.evaluate(board, lines);
            }, null);
            assertFalse(part.complete());
            assertEquals(1, part.games());
            assertEquals(1, part.all().moves());
        }
    }

    private static void play(Board b, String uci, int[] legal) throws IOException {
        int n = b.legalMoves(legal);
        for (int i = 0; i < n; i++) {
            if (Move.uci(legal[i]).equals(uci)) {
                b.make(legal[i]);
                return;
            }
        }
        throw new IOException("no such move: " + uci);
    }
}
