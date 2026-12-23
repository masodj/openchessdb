package cz.openchessdb.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.openchessdb.db.chess.Board;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ChessDatabaseTest {
    private static final String PGN = """
            [Event "Paris"]
            [Site "Paris FRA"]
            [Date "1858.??.??"]
            [Round "?"]
            [White "Morphy, Paul"]
            [Black "Duke Karl / Count Isouard"]
            [Result "1-0"]
            [ECO "C41"]
            [Annotator "nobody"]

            1.e4 e5 2.Nf3 d6 3.d4 Bg4 {a weak move} 4.dxe5 Bxf3 5.Qxf3 dxe5 6.Bc4 Nf6 7.Qb3 Qe7
            8.Nc3 c6 9.Bg5 b5 10.Nxb5 cxb5 11.Bxb5+ Nbd7 12.O-O-O Rd8 (12...Qb4)
            13.Rxd7 Rxd7 14.Rd1 Qe6 15.Bxd7+ Nxd7 16.Qb8+ Nxb8 17.Rd8# 1-0

            [Event "World Championship"]
            [Site "Moscow"]
            [Date "1985.10.15"]
            [Round "16"]
            [White "Karpov, Anatoly"]
            [Black "Kasparov, Garry"]
            [Result "0-1"]
            [WhiteElo "2720"]
            [BlackElo "2700"]
            [ECO "B44"]

            1. e4 c5 2. Nf3 e6 3. d4 cxd4 4. Nxd4 Nc6 0-1

            [Event "Broken"]
            [White "Nobody"]
            [Black "No one"]
            [Result "0-1"]

            1. e4 e5 2. Ke3 0-1

            [Event "Blitz"]
            [Site "Praha"]
            [Date "2020.05.17"]
            [Round "2"]
            [White "kasparov, Garry"]
            [Black "Morphy, Paul"]
            [Result "1/2-1/2"]
            [WhiteElo "2812"]
            [ECO "B33"]

            1. e4 c5 2. Nf3 1/2-1/2

            [Event "Study"]
            [White "Composer"]
            [Black "?"]
            [Result "*"]
            [SetUp "1"]
            [FEN "8/P7/8/8/8/8/k7/7K w - - 0 1"]

            1. a8=Q+ Kb3 *
            """;
    private static final String AFTER_E4_C5_NF3 = "rnbqkbnr/pp1ppppp/8/2p5/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2";

    @TempDir
    Path tmp;
    private Path dir;
    private Path pgnFile;

    @BeforeEach
    void setUp() throws IOException {
        dir = tmp.resolve("db");
        pgnFile = tmp.resolve("games.pgn");
        Files.writeString(pgnFile, PGN);
    }

    private static List<Integer> ids(GameList list) {
        List<Integer> ids = new ArrayList<>();
        for (int row = 0; row < list.size(); row++) {
            ids.add(list.id(row));
        }
        return ids;
    }

    @Test
    void createOpenAndTheirGuards() throws IOException {
        assertFalse(ChessDatabase.isDatabase(dir));
        assertThrows(NoSuchFileException.class, () -> ChessDatabase.open(dir));
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            assertEquals(0, db.gameCount());
            assertTrue(db.allGames().isEmpty());
        }
        assertTrue(ChessDatabase.isDatabase(dir));
        assertThrows(FileAlreadyExistsException.class, () -> ChessDatabase.create(dir));
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            assertEquals(0, db.gameCount());
            db.close(); // twice is fine
            assertThrows(IllegalStateException.class, db::allGames);
        }
    }

    @Test
    void importReportsWhatHappened() throws IOException {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            boolean[] indexing = {false};
            ImportResult r = db.importPgn(pgnFile, java.nio.charset.StandardCharsets.UTF_8, new ImportListener() {
                @Override
                public void indexingPositions() {
                    indexing[0] = true;
                }
            });
            assertEquals(4, r.imported());
            assertEquals(1, r.rejected());
            assertEquals(0, r.gamesWithTruncatedVariations());
            assertTrue(r.errors().get(0).contains("'Ke3' at ply 3"), r.errors().toString());
            assertEquals(java.util.Map.of("Illegal or ambiguous move", 1L), r.reasons(), "the reason without the move and the ply");
            assertEquals(0, r.deleted() + r.texts());
            assertTrue(indexing[0]);
            assertEquals(4, db.gameCount());
        }
    }

    @Test
    void listRowsAndPaging() throws IOException {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            db.importPgn(pgnFile);
            GameList all = db.allGames();
            assertEquals(4, all.size());

            GameInfo g = all.get(1);
            assertEquals(1, g.id());
            assertEquals("Karpov, Anatoly", g.white());
            assertEquals("Kasparov, Garry", g.black());
            assertEquals("World Championship", g.event());
            assertEquals("Moscow", g.site());
            assertEquals("1985.10.15", g.date());
            assertEquals(1985, g.year());
            assertEquals("16", g.round());
            assertEquals(Result.BLACK_WINS, g.result());
            assertEquals("B44", g.eco());
            assertEquals(2720, g.whiteElo());
            assertEquals(2700, g.blackElo());
            assertEquals(8, g.plyCount());
            assertEquals(4, g.moveCount());

            GameInfo study = all.get(3);
            assertEquals("????.??.??", study.date());
            assertEquals(0, study.year());
            assertEquals("?", study.round());
            assertNull(study.eco());
            assertEquals(Result.UNKNOWN, study.result());

            assertEquals(List.of(1, 2), all.page(1, 2).stream().map(GameInfo::id).toList());
            assertEquals(List.of(3), all.page(3, 50).stream().map(GameInfo::id).toList());
            assertEquals(List.of(), all.page(4, 50));
        }
    }

    @Test
    void findByTheRemainingGameData() throws IOException {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            db.importPgn(pgnFile);
            GameFilter all = GameFilter.all();
            assertEquals(List.of(1), ids(db.find(all.site("moscow"))));
            assertEquals(List.of(0), ids(db.find(all.site("paris fra"))));

            // colours: as given, or either way round
            assertEquals(List.of(), ids(db.find(all.white("morphy").black("kasparov"))));
            assertEquals(List.of(2), ids(db.find(all.white("morphy").black("kasparov").ignoreColours())));
            assertEquals(List.of(1, 2), ids(db.find(all.white("kasparov").ignoreColours())));
            assertEquals(List.of(1), ids(db.find(all.white("karpov").black("kasparov").ignoreColours())));

            // two conditions of one kind
            assertEquals(List.of(2), ids(db.find(all.player("kasparov").and(all.player("morphy")))));
            assertEquals(List.of(1), ids(db.find(all.white("karpov").black("kasparov").ignoreColours().and(all.black("garry")))));
            assertEquals(List.of(), ids(db.find(all.player("kasparov").and(all.player("morphy")).and(all.year(1985)))));

            // dates: a shorter date covers its whole year or month, an empty end is open
            assertEquals(List.of(1, 2), ids(db.find(all.dates("1985.10.15", "2020.05.17"))));
            assertEquals(List.of(2), ids(db.find(all.dates("1985.10.16", null))));
            assertEquals(List.of(0, 1), ids(db.find(all.dates("", "1985.10"))));
            assertEquals(List.of(0), ids(db.find(all.dates("1858", "1858"))), "a game that only knows its year");
            assertEquals(List.of(2), ids(db.find(all.dates("2020.05", "2020.05"))));
            assertEquals(List.of(), ids(db.find(all.dates("2020.06", "2020"))));
            assertEquals(List.of(0, 1, 2), ids(db.find(all.dates(null, "2100"))), "an unknown date never matches");
            assertThrows(IllegalArgumentException.class, () -> all.dates("May 2020", null));
            assertThrows(IllegalArgumentException.class, () -> all.dates("2020.??.17", null));

            // ratings
            assertEquals(List.of(1), ids(db.find(all.elo(2700, Integer.MAX_VALUE, GameFilter.EloOf.BOTH))));
            assertEquals(List.of(1, 2), ids(db.find(all.elo(2700, Integer.MAX_VALUE, GameFilter.EloOf.ONE))));
            assertEquals(List.of(2), ids(db.find(all.elo(2800, 2900, GameFilter.EloOf.ONE))));
            assertEquals(List.of(1), ids(db.find(all.elo(2705, 2715, GameFilter.EloOf.AVERAGE))));
            assertEquals(List.of(1, 2), ids(db.find(all.elo(0, 3000, GameFilter.EloOf.AVERAGE))), "unrated games are out");

            // rounds
            assertEquals(List.of(1, 2), ids(db.find(all.rounds("2", null))));
            assertEquals(List.of(2), ids(db.find(all.rounds(null, "15"))));
            assertEquals(List.of(1), ids(db.find(all.rounds("16", "16"))));
            assertThrows(IllegalArgumentException.class, () -> all.rounds("final", null));

            // length, results, annotations
            assertEquals(List.of(1, 2), ids(db.find(all.moves(2, 4))));
            assertEquals(List.of(0), ids(db.find(all.moves(5, Integer.MAX_VALUE))));
            assertEquals(List.of(2, 3), ids(db.find(all.moves(0, 2))));
            assertEquals(List.of(0, 2), ids(db.find(all.results(Result.WHITE_WINS, Result.DRAW))));
            assertEquals(List.of(0, 1, 2, 3), ids(db.find(all.result(Result.DRAW).results())));
            assertEquals(List.of(0), ids(db.find(all.commented())));
            assertEquals(List.of(0), ids(db.find(all.commented().withVariations())));
            assertEquals(List.of(), ids(db.find(all.withVariations().site("moscow"))));
        }
    }

    @Test
    void roundRangeCoversSubrounds() throws IOException {
        Path file = dir.resolveSibling("rounds.pgn");
        StringBuilder pgn = new StringBuilder();
        for (String round : new String[] {"1.2", "2", "2.1", "2.10", "3.1", "?"}) {
            pgn.append("[White \"A\"]\n[Black \"B\"]\n[Round \"").append(round).append("\"]\n[Result \"*\"]\n\n1. e4 *\n\n");
        }
        Files.writeString(file, pgn);
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            db.importPgn(file);
            assertEquals(List.of(1, 2, 3), ids(db.find(GameFilter.all().rounds("2", "2"))));
            assertEquals(List.of(2, 3, 4), ids(db.find(GameFilter.all().rounds("2.1", "3"))));
            assertEquals(List.of(0, 1, 2), ids(db.find(GameFilter.all().rounds(null, "2.1"))));
        }
    }

    @Test
    void findAPromotionAmongTheMovesPlayed() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            // a promotion: the pawn may be written, and a move without = is none
            int promoted = db.addGame("[White \"P\"]\n[Black \"K\"]\n[SetUp \"1\"]\n[FEN \"8/4P1k1/8/8/8/8/p7/6K1 w - - 0 1\"]\n\n1. e8=N+ Kf8 2. Nd6 a1=Q+ *");
            assertEquals(List.of(promoted), ids(db.findPattern(GameFilter.all(), GamePattern.of("P?8=N", null), null)));
            assertEquals(List.of(promoted), ids(db.findPattern(GameFilter.all(), GamePattern.of("?8=[NBR]", null), null)));
            assertEquals(List.of(promoted), ids(db.findPattern(GameFilter.all(), GamePattern.of("?1=[NBR]", null), null)), "the same from the other side");
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("?1=[NBR]", null, false), null)), "on the first rank it was a queen");
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("Pe8", null), null)), "e8 alone is no promotion");
            assertEquals(List.of(promoted), ids(db.findPattern(GameFilter.all(), GamePattern.of("a1=Q+", null, false), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("?8=[BR]", null), null)));
        }
    }

    @Test
    void theFileAPieceComesFromIsFoundWhereTheGameWritesIt() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            int two = db.addGame("[White \"a\"]\n[Black \"two knights\"]\n\n1. d4 Nf6 2. c4 d6 3. Nc3 Nbd7 4. Nf3 *");
            int one = db.addGame("[White \"a\"]\n[Black \"one knight\"]\n\n1. d4 d6 2. c4 Nd7 3. Nc3 *");
            int rooks = db.addGame("[White \"R\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"4k3/8/8/8/R7/8/8/R3K3 w - - 0 1\"]\n\n1. R1a3 Kf8 2. Rd3 Ke8 3. Rad4 *");
            assertEquals(List.of(two, one), ids(db.findPattern(GameFilter.all(), GamePattern.of("Nd7", null), null)), "however it is written");
            assertEquals(List.of(two), ids(db.findPattern(GameFilter.all(), GamePattern.of("Nbd7", null), null)),
                    "the only knight that can go there comes from the b-file too, and is written Nd7");
            assertEquals(List.of(two), ids(db.findPattern(GameFilter.all(), GamePattern.of("N[ab]d7", null), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("Nfd7", null), null)));
            // on one file the rank tells the rooks apart, and then the file is not written
            assertEquals(List.of(rooks), ids(db.findPattern(GameFilter.all(), GamePattern.of("R1a3", null, false), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("Raa3", null, false), null)));
            assertEquals(List.of(rooks), ids(db.findPattern(GameFilter.all(), GamePattern.of("Rad4", null, false), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("Rad3", null, false), null)), "Rd3 had nothing to tell apart");
            // a pawn that takes always says its file
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("cxd5", null), null)));
        }
    }

    @Test
    void aCaptureInPassingIsFoundAmongTheMovesPlayed() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            int passing = db.addGame("[White \"e5\"]\n[Black \"d5\"]\n\n1. e4 Nf6 2. e5 d5 3. exd6 exd6 *");
            int plain = db.addGame("[White \"e5\"]\n[Black \"d6\"]\n\n1. e4 d6 2. e5 Nf6 3. exd6 exd6 *");
            int ofBlack = db.addGame("[White \"c4\"]\n[Black \"d4\"]\n\n1. Nf3 d5 2. Na3 d4 3. c4 dxc3 *");
            assertEquals(List.of(passing, plain), ids(db.findPattern(GameFilter.all(), GamePattern.of("exd6", null, false), null)), "in passing or not");
            assertEquals(List.of(passing), ids(db.findPattern(GameFilter.all(), GamePattern.of("exd6ep", null, false), null)));
            assertEquals(List.of(passing), ids(db.findPattern(GameFilter.all(), GamePattern.of("3.exd6e.p. exd6", null, false), null)));
            assertEquals(List.of(passing, ofBlack), ids(db.findPattern(GameFilter.all(), GamePattern.of("P?x??ep", null), null)));
            assertEquals(List.of(passing, ofBlack), ids(db.findPattern(GameFilter.all(), GamePattern.of("?x??ep", null), null)));
            assertEquals(List.of(ofBlack), ids(db.findPattern(GameFilter.all(), GamePattern.of("[cd]x?3ep", null, false), null)));
            assertEquals(List.of(ofBlack), ids(db.findPattern(GameFilter.all(), GamePattern.of("dxc6ep", null), null)), "dxc3 is the same from the other side");
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("dxc6ep", null, false), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("exd6ep#", null), null)));
            // only a pawn takes so, it has to take, and it is not promoted
            for (String wrong : new String[] {"Nxd6ep", "d6ep", "exd8=Qep"}) {
                assertEquals(wrong, assertThrows(IllegalArgumentException.class, () -> GamePattern.of(wrong, null)).getMessage());
            }
        }
    }

    @Test
    void aDoubleCheckIsFoundAmongTheMovesPlayed() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            // the knight leaves the e-file of the rook and gives check itself
            int twice = db.addGame("[White \"N+R\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"4k3/8/8/8/4N3/8/8/4RK2 w - - 0 1\"]\n\n1. Nf6+ Kf7 2. Ne4 *");
            int once = db.addGame("[White \"N\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"4k3/8/8/8/4N3/8/8/5K2 w - - 0 1\"]\n\n1. Nf6+ Kf7 2. Ne4 *");
            assertEquals(List.of(twice, once), ids(db.findPattern(GameFilter.all(), GamePattern.of("Nf6+", null, false), null)));
            assertEquals(List.of(twice), ids(db.findPattern(GameFilter.all(), GamePattern.of("Nf6++", null, false), null)));
            assertEquals(List.of(twice), ids(db.findPattern(GameFilter.all(), GamePattern.of("???++ K??", null), null)));
            assertEquals(List.of(twice), ids(db.findPattern(GameFilter.all(), GamePattern.of("N[df]3++", null), null)), "from the other side");
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("Ne4++", null), null)));
        }
    }

    @Test
    void aDiscoveredCheckIsATheme() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            // the knight leaves the file of the rook: without a check of its own, and with one
            int discovered = db.addGame("[White \"N+R\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"4k3/8/8/8/4N3/8/8/4RK2 w - - 0 1\"]\n\n1. Kg1 Kd8 2. Kf1 Ke8 3. Nc3+ Kf7 *");
            int twice = db.addGame("[White \"N+R\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"4k3/8/8/8/4N3/8/8/4RK2 w - - 0 1\"]\n\n1. Nf6+ Kf7 *");
            int direct = db.addGame("[White \"N\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"4k3/8/8/8/4N3/8/8/5K2 w - - 0 1\"]\n\n1. Nf6+ Kf7 2. Ne4 *");
            // a pawn that takes in passing opens the rank of the rook; the king that castles opens nothing
            int passing = db.addGame("[White \"P+R\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"8/2p5/8/R2P3k/8/8/8/6K1 b - - 0 1\"]\n\n1... c5 2. dxc6+ Kg6 *");
            int castled = db.addGame("[White \"O-O\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"5k2/8/8/8/8/8/8/4K2R w K - 0 1\"]\n\n1. O-O+ Ke7 *");
            ChessDatabase.PatternGames found = db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.DISCOVERED_CHECK), null);
            assertEquals(List.of(discovered, twice, passing), ids(found), "not the knight's own check alone: " + direct + ", nor the rook's in castling: " + castled);
            assertEquals(4, found.pliesBefore(discovered), "the game opens before the check");
            assertEquals(List.of(twice), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.DOUBLE_CHECK), null)));
        }
    }

    @Test
    void findByZonesDifferencesAndPatternsOfPieces() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            // the pattern Kd3, Pe2 against kf2, pe3 is on the board after Black's first move, and for one move only
            int trap = db.addGame("[White \"T\"]\n[Black \"t\"]\n[SetUp \"1\"]\n[FEN \"8/8/8/8/8/3Kp3/4P3/5k2 b - - 0 1\"]\n\n"
                    + "1... Kf2 2. Kc3 *");
            // the same from the other side of the board and two files to the right, after the first move
            int mirrored = db.addGame("[White \"M\"]\n[Black \"m\"]\n[SetUp \"1\"]\n[FEN \"7K/6p1/5kP1/8/8/8/8/8 w - - 0 1\"]\n\n"
                    + "1. Kh7 Ke6 *");
            // a rook on the seventh rank for three moves, then gone
            int seventh = db.addGame("[White \"S\"]\n[Black \"s\"]\n[SetUp \"1\"]\n[FEN \"4k3/1R6/8/8/8/8/8/4K3 w - - 0 1\"]\n\n"
                    + "1. Rc7 Kd8 2. Rb7 Ke8 3. Rc7 Kd8 4. Rc1 *");
            // the exchange up with a bishop each beside it, from the fourth ply on
            int exchange = db.addGame("[White \"E\"]\n[Black \"e\"]\n[SetUp \"1\"]\n[FEN \"r1b1k1n1/8/8/8/8/8/8/R1B1K3 w - - 0 1\"]\n\n"
                    + "1. Rxa8 Kd7 2. Ra1 Kc7 3. Ra2 Kb7 4. Ra1 Kc7 5. Ra2 Kb7 *");

            // a pattern counts the moment it is there, and is found shifted and from the other side
            ChessDatabase.PatternGames found = db.findPattern(GameFilter.all(), GamePattern.of(null, null, "{Kd3 Pe2 kf2 pe3}HV", true), null);
            assertEquals(List.of(trap, mirrored), ids(found));
            assertEquals(1, found.pliesBefore(trap), "after Black's move");
            assertEquals(1, found.pliesBefore(mirrored));
            assertEquals(List.of(trap), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "{Kd3 Pe2 kf2 pe3}HV", false), null)));
            assertEquals(List.of(trap), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "Kd3 Pe2 kf2 pe3", true), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "Kc3 kf1", true), null)), "never on the board together");
            found = db.findPattern(GameFilter.all(), GamePattern.of(null, null, "Kd3 pe3 kf1", true), null);
            assertEquals(List.of(trap), ids(found));
            assertEquals(0, found.pliesBefore(trap), "the game began with it");

            // numbers in a zone count when they stay for three moves
            found = db.findPattern(GameFilter.all(), GamePattern.of(null, null, "R1:a-h7", true), null);
            assertEquals(List.of(seventh), ids(found));
            assertEquals(0, found.pliesBefore(seventh));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "R1:c7", true), null)), "there for a move at a time");
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "K1:d3", true), null)));
            assertEquals(List.of(seventh), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "r1:a-h2", true), null)), "from the other side");
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "r1:a-h2", false), null)));

            // a difference of material, whatever else is on the board
            found = db.findPattern(GameFilter.all(), GamePattern.of(null, null, "R+1 m+1", true), null);
            assertEquals(List.of(exchange), ids(found));
            assertEquals(1, found.pliesBefore(exchange), "from the capture on");
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "R1 M0 r0 m1", true), null)));
            assertEquals(List.of(exchange), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "r+1 M+1 O", true), null)),
                    "with bishops of opposite colours, from the other side");
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "r+1 M+1", false), null)));

            // a zone in braces is shifted: a rook on any rank it has to itself... here the seventh, for three moves
            assertEquals(List.of(seventh), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "{R1:a-h2 A1:a-h2 a0:a-h2}V K1:e1", false), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "{R1:a-h2 A1:a-h2 a0:a-h2}V K1:e2", false), null)));

            // with moves played: both have to be in the game
            assertEquals(List.of(exchange), ids(db.findPattern(GameFilter.all(), GamePattern.of("Rxa8", null, "R+1 m+1", true), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("Rxa8", null, "{Kd3 Pe2 kf2 pe3}HV", true), null)));
            assertEquals(List.of(trap), ids(db.findPattern(GameFilter.all(), GamePattern.of("Kc3", null, "{Kd3 Pe2 kf2 pe3}HV", true), null)));
            assertEquals("R2:a-z9", assertThrows(IllegalArgumentException.class, () -> GamePattern.of(null, null, "Q1 R2:a-z9", true)).getMessage());
        }
    }

    @Test
    void findByTheMaterialOnTheBoard() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            int rooks = db.addGame("[White \"R\"]\n[Black \"r\"]\n[SetUp \"1\"]\n[FEN \"4k3/r4p2/8/8/8/8/R4P2/4K3 w - - 0 1\"]\n\n"
                    + "1. Ra3 Ra6 2. Ra2 Ra7 3. Ra3 Ra6 4. Rxa6 *");
            int queen = db.addGame("[White \"P\"]\n[Black \"q\"]\n[SetUp \"1\"]\n[FEN \"4k3/q7/8/8/8/8/5P2/4K3 w - - 0 1\"]\n\n"
                    + "1. Kf1 Qa6+ 2. Kg1 Qa7 3. Kh1 Qa6 4. Kg1 *");
            // White's bishop on light squares, Black's on dark ones - which is the same seen from the other side
            int bishops = db.addGame("[White \"L\"]\n[Black \"d\"]\n[SetUp \"1\"]\n[FEN \"4kb2/8/8/8/8/8/8/4KB2 w - - 0 1\"]\n\n"
                    + "1. Bg2 Bg7 2. Bf1 Bf8 3. Bg2 Bg7 4. Bf1 *");

            ChessDatabase.PatternGames found = db.findPattern(GameFilter.all(), GamePattern.of(null, null, "R11P11r11p11", true), null);
            assertEquals(List.of(rooks), ids(found));
            assertEquals(0, found.pliesBefore(rooks), "the game began with it");
            // one digit is a number to be met, and what is not named may be there or not
            assertEquals(List.of(rooks), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "R1 r1", true), null)));
            assertEquals(List.of(rooks, queen, bishops), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "P01", true), null)));
            assertEquals(List.of(rooks, queen), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "P11", true), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "R11r00", true), null)),
                    "the position after the last move alone is not material that stayed");
            // capital letters are White's: found for Black too only from the other side of the board
            assertEquals(List.of(queen), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "Q11P00p11", true), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "Q11P00p11", false), null)));
            assertEquals(List.of(queen), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "q11p00P11", false), null)));
            // bishops by the colour of their squares, which changes with the side of the board
            assertEquals(List.of(bishops), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "L11D00l00d11", false), null)));
            assertEquals(List.of(bishops), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "B11b11N00", true), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, null, "D11l11", true), null)));
            // with moves and with a theme: all of them have to be in the game
            found = db.findPattern(GameFilter.all(), GamePattern.of("Rxa6", null, "R11r11", true), null);
            assertEquals(List.of(rooks), ids(found));
            assertEquals(6, found.pliesBefore(rooks), "where the moves begin");
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("Rxa6", null, "Q11", true), null)));
            assertEquals(List.of(rooks), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.ROOK_ENDGAME, "p11", true), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.ROOK_ENDGAME, "p00", true), null)));
            // what cannot be read is said: more at the least than at the most, a letter that is no piece, a piece named twice, no number
            for (String[] wrong : new String[][] {{"R21", "R21"}, {"Q11 X1", "X1"}, {"R1R2", "R2"}, {"Q11R", "R"}, {"P123", "3"}}) {
                assertEquals(wrong[1], assertThrows(IllegalArgumentException.class, () -> GamePattern.of(null, null, wrong[0], true)).getMessage());
            }
        }
    }

    @Test
    void findByMovesPlayedAndByThemes() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            db.importPgn(pgnFile); // 0 is Morphy's game, which ends with 16.Qb8+ Nxb8 17.Rd8#
            int gift = db.addGame("[White \"Gift\"]\n[Black \"Taker\"]\n[SetUp \"1\"]\n[FEN \"3q2k1/8/3b1n2/8/8/8/5PPP/5RK1 b - - 0 1\"]\n\n"
                    + "1... Bxh2+ 2. Kxh2 Ng4+ 3. Kg1 Qh4 *");
            int backRank = db.addGame("[White \"Rook\"]\n[Black \"King\"]\n[SetUp \"1\"]\n[FEN \"6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1\"]\n\n1. Ra8# 1-0");
            int backRankOfWhite = db.addGame("[White \"King\"]\n[Black \"Rook\"]\n[SetUp \"1\"]\n[FEN \"r5k1/8/8/8/8/8/5PPP/6K1 b - - 0 1\"]\n\n1... Ra1# 0-1");
            int isolated = db.addGame("[White \"Isolani\"]\n[Black \"Blockader\"]\n[SetUp \"1\"]\n"
                    + "[FEN \"r1bq1rk1/pp3ppp/2n1pn2/8/3P4/2N2N2/PP3PPP/R1BQ1RK1 w - - 0 1\"]\n\n"
                    + "1. Re1 Re8 2. Rf1 Rf8 3. Re1 Re8 4. Rf1 Rf8 5. Re1 Re8 6. Rf1 Rf8 7. Re1 Re8 8. Rf1 Rf8 9. Re1 Re8 10. Rf1 Rf8 11. Re1 Re8 *");
            int tooShort = db.addGame("[White \"Isolani\"]\n[Black \"Trader\"]\n[SetUp \"1\"]\n"
                    + "[FEN \"r1bq1rk1/pp3ppp/2n1pn2/8/3P4/2N2N2/PP3PPP/R1BQ1RK1 w - - 0 1\"]\n\n1. Re1 Re8 2. Rf1 Rf8 *");

            // moves one after the other, as they are written in a game
            ChessDatabase.PatternGames found = db.findPattern(GameFilter.all(), GamePattern.of("16.Qb8+ Nxb8 17.Rd8#", null), null);
            assertEquals(List.of(0), ids(found));
            assertEquals(30, found.pliesBefore(0));
            assertEquals(-1, found.pliesBefore(gift));
            assertEquals(List.of(0), ids(db.findPattern(GameFilter.all(), GamePattern.of("Nxb5 cxb5 Bxb5+", null), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("Nb5 cxb5", null), null)), "without x the move does not take");
            assertEquals(List.of(0), ids(db.findPattern(GameFilter.all(), GamePattern.of("0-0-0 Rd8", null), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("O-O", null), null)));
            // a check may be left unsaid, a mate that is asked for has to be one
            assertEquals(List.of(0), ids(db.findPattern(GameFilter.all(), GamePattern.of("Qb8 Nxb8 Rd8", null), null)));
            assertEquals(List.of(0, backRank, backRankOfWhite), ids(db.findPattern(GameFilter.all(), GamePattern.of("R?8#", null), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("Qb8#", null), null)));
            // any piece, any move, and the same from the other side of the board
            found = db.findPattern(GameFilter.all(), GamePattern.of("Bxh7+ Kxh7 Ng5+", null), null);
            assertEquals(List.of(gift), ids(found));
            assertEquals(0, found.pliesBefore(gift));
            assertEquals(List.of(gift), ids(db.findPattern(GameFilter.all(), GamePattern.of("?xh7+ * Ng5+ * Qh5", null), null)));
            assertEquals(List.of(gift), ids(db.findPattern(GameFilter.all(), GamePattern.of("Bxh2+ Kxh2 N?4+", null), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("Bxh7+ Kxh7 Ng5+ Kh6", null), null)));
            // square brackets: any of the squares, of the pieces, or of whole moves
            assertEquals(List.of(gift), ids(db.findPattern(GameFilter.all(), GamePattern.of("Bxh7+ Kxh7 Ng5+ K?? Q[h5g4]", null), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("Bxh7+ Kxh7 Ng5+ K?? Q[h6g4]", null), null)));
            assertEquals(List.of(gift), ids(db.findPattern(GameFilter.all(), GamePattern.of("[RB]xh7+ Kxh7 [NQ][fg]5+ K[gh][18] [Qg4, Qh5]", null), null)));
            assertEquals(List.of(0), ids(db.findPattern(GameFilter.all(), GamePattern.of("[Qb8+,O-O] Nxb8 Rd8#", null), null)));
            for (String wrong : new String[] {"Q[h5", "Qh5]", "Q[]", "Q[h5[g4]]", "Q[z9]"}) {
                assertEquals(wrong, assertThrows(IllegalArgumentException.class, () -> GamePattern.of("e4 " + wrong, null)).getMessage());
            }

            // themes
            assertEquals(List.of(backRank, backRankOfWhite),
                    ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.BACK_RANK_MATE), null)), "Morphy's king had room");
            found = db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.ISOLATED_QUEEN_PAWN), null);
            assertEquals(List.of(isolated), ids(found), "two moves are no structure: " + tooShort);
            assertEquals(0, found.pliesBefore(isolated), "it began with the structure");
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.HANGING_PAWNS), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.OPPOSITE_BISHOPS), null)));
            // endgames: a rook each, two rooks each, a queen each - with pawns, and for three moves at least
            int rooks = db.addGame("[White \"R\"]\n[Black \"r\"]\n[SetUp \"1\"]\n[FEN \"4k3/r4p2/8/8/8/8/R4P2/4K3 w - - 0 1\"]\n\n"
                    + "1. Ra3 Ra6 2. Ra2 Ra7 3. Ra3 Ra6 4. Rxa6 *");
            int fourRooks = db.addGame("[White \"RR\"]\n[Black \"rr\"]\n[SetUp \"1\"]\n[FEN \"1r2k3/r4p2/8/8/8/8/R4P2/1R2K3 w - - 0 1\"]\n\n"
                    + "1. Ra3 Ra6 2. Ra2 Ra7 3. Ra3 Ra6 4. Rxa6 Rxb1+ *");
            int queens = db.addGame("[White \"Q\"]\n[Black \"q\"]\n[SetUp \"1\"]\n[FEN \"4k3/q4p2/8/8/8/8/Q4P2/4K3 w - - 0 1\"]\n\n"
                    + "1. Qa3 Qa6 2. Qa2 Qa7 3. Qa3 Qa6 4. Qa2 *");
            int bare = db.addGame("[White \"R\"]\n[Black \"r\"]\n[SetUp \"1\"]\n[FEN \"4k3/r7/8/8/8/8/R7/4K3 w - - 0 1\"]\n\n"
                    + "1. Ra3 Ra6 2. Ra2 Ra7 3. Ra3 Ra6 4. Ra2 *");
            assertEquals(List.of(rooks), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.ROOK_ENDGAME), null)),
                    "without a pawn it is none: " + bare);
            assertEquals(List.of(fourRooks), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.DOUBLE_ROOK_ENDGAME), null)),
                    "the rook endgame after the exchange is over at once");
            assertEquals(List.of(queens), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.QUEEN_ENDGAME), null)));

            int bishops = db.addGame("[White \"B\"]\n[Black \"b\"]\n[SetUp \"1\"]\n[FEN \"4k3/b4p2/8/8/8/8/B4P2/4K3 w - - 0 1\"]\n\n"
                    + "1. Bb3 Bb6 2. Ba2 Ba7 3. Bb3 Bb6 *");
            int knights = db.addGame("[White \"N\"]\n[Black \"n\"]\n[SetUp \"1\"]\n[FEN \"4k3/n4p2/8/8/8/8/N4P2/4K3 w - - 0 1\"]\n\n"
                    + "1. Nc3 Nc6 2. Na2 Na7 3. Nc3 Nc6 *");
            int opposite = db.addGame("[White \"B\"]\n[Black \"b\"]\n[SetUp \"1\"]\n[FEN \"4k3/1b3p2/8/8/8/8/B4P2/4K3 w - - 0 1\"]\n\n"
                    + "1. Bb3 Bc6 2. Ba2 Bb7 3. Bb3 Bc6 *");
            // the bishops of the first game stand on a2 and a7, a light square and a dark one; those of the second on a2 and b7
            int sameColour = opposite;
            assertEquals(List.of(bishops), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.OPPOSITE_BISHOPS_ENDGAME), null)),
                    "bishops on squares of one colour are not: " + sameColour);
            assertEquals(List.of(bishops, sameColour), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.BISHOP_ENDGAME), null)));
            assertEquals(List.of(knights), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.KNIGHT_ENDGAME), null)));

            int bishopKnight = db.addGame("[White \"N\"]\n[Black \"b\"]\n[SetUp \"1\"]\n[FEN \"4k3/b4p2/8/8/8/8/N4P2/4K3 w - - 0 1\"]\n\n"
                    + "1. Nc3 Bb6 2. Na2 Ba7 3. Nc3 Bb6 *");
            int pair = db.addGame("[White \"BB\"]\n[Black \"bn\"]\n[SetUp \"1\"]\n[FEN \"1n2k3/b4p2/8/8/8/8/B4P2/1B2K3 w - - 0 1\"]\n\n"
                    + "1. Bb3 Bb6 2. Bc4 Bc5 3. Bb3 Bb6 *");
            int pairs = db.addGame("[White \"BB\"]\n[Black \"bb\"]\n[SetUp \"1\"]\n[FEN \"1b2k3/b4p2/8/8/8/8/B4P2/1B2K3 w - - 0 1\"]\n\n"
                    + "1. Bb3 Bb6 2. Bc4 Bc5 3. Bb3 Bb6 *");
            int pawns = db.addGame("[White \"P\"]\n[Black \"p\"]\n[SetUp \"1\"]\n[FEN \"4k3/5p2/8/8/8/8/5P2/4K3 w - - 0 1\"]\n\n"
                    + "1. Kd2 Kd7 2. Ke2 Ke7 3. Kd2 Kd7 *");
            assertEquals(List.of(pawns), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.PAWN_ENDGAME), null)));
            assertEquals(List.of(bishopKnight), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.BISHOP_AGAINST_KNIGHT), null)));
            assertEquals(List.of(pair), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.BISHOP_PAIR_ENDGAME), null)),
                    "a pair against a pair is no advantage: " + pairs);

            int minorsRook = db.addGame("[White \"BN\"]\n[Black \"r\"]\n[SetUp \"1\"]\n[FEN \"4k3/r4p2/8/8/8/8/B4P2/1N2K3 w - - 0 1\"]\n\n"
                    + "1. Bb3 Ra6 2. Bc4 Ra7 3. Bb3 Ra6 *");
            assertEquals(List.of(minorsRook), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.TWO_MINORS_AGAINST_ROOK), null)));

            int smothered = db.addGame("[White \"N\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"6rk/6pp/8/6N1/8/8/8/6K1 w - - 0 1\"]\n\n1. Nf7# 1-0");
            int notSmothered = db.addGame("[White \"N\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"5r1k/6pp/8/6N1/8/8/8/1B4K1 w - - 0 1\"]\n\n1. Nf7+ 1-0");
            assertEquals(List.of(smothered), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.SMOTHERED_MATE), null)),
                    "a check that is no mate is none: " + notSmothered);

            // sacrifices: a piece given for less by the side that wins; given by the side that loses it is a blunder
            String giftPosition = "[SetUp \"1\"]\n[FEN \"2bq2k1/5ppp/8/8/8/3B4/5PPP/3Q2K1 w - - 0 1\"]\n\n1. Bxh7+ Kxh7 2. Qh5+ Kg8 ";
            int bishopGiven = db.addGame("[White \"Giver\"]\n[Black \"x\"]\n[Result \"1-0\"]\n" + giftPosition + "1-0");
            int bishopLost = db.addGame("[White \"Loser\"]\n[Black \"x\"]\n[Result \"0-1\"]\n" + giftPosition + "0-1");
            int traded = db.addGame("[White \"Trader\"]\n[Black \"x\"]\n[Result \"1-0\"]\n[SetUp \"1\"]\n"
                    + "[FEN \"3q2k1/5ppp/8/8/8/8/5PPP/3Q2K1 w - - 0 1\"]\n\n1. Qxd8# 1-0");
            int queenGiven = db.addGame("[White \"x\"]\n[Black \"Giver\"]\n[Result \"0-1\"]\n[SetUp \"1\"]\n"
                    + "[FEN \"6k1/5ppp/8/8/8/8/3q1PPP/Q2R2K1 b - - 0 1\"]\n\n1... Kf8 2. Rxd2 Ke7 3. Rd1 Ke6 0-1");
            int exchange = db.addGame("[White \"Giver\"]\n[Black \"x\"]\n[Result \"1-0\"]\n[SetUp \"1\"]\n"
                    + "[FEN \"6k1/1p3ppp/2n5/8/8/8/5PPP/2R3K1 w - - 0 1\"]\n\n1. Rxc6 bxc6 2. Kf1 Kf8 1-0");
            found = db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.BISHOP_SACRIFICE), null);
            assertEquals(List.of(bishopGiven), ids(found), "not " + bishopLost);
            assertEquals(0, found.pliesBefore(bishopGiven));
            // Morphy gave his queen (16.Qb8+). His knight had two pawns for it, the exchange was back two moves later,
            // and his bishop took a rook before it fell: none of these is found
            found = db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.QUEEN_SACRIFICE), null);
            assertEquals(List.of(0, queenGiven), ids(found), "queens that are exchanged are not given: " + traded);
            assertEquals(30, found.pliesBefore(0));
            assertEquals(List.of(exchange), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.EXCHANGE_SACRIFICE), null)));
            int givenBack = db.addGame("[White \"Ahead\"]\n[Black \"x\"]\n[Result \"1-0\"]\n[SetUp \"1\"]\n"
                    + "[FEN \"6k1/5ppp/8/8/8/3B4/5PPP/3Q2K1 w - - 0 1\"]\n\n1. Bxh7+ Kxh7 2. Qh5+ Kg8 1-0");
            assertEquals(List.of(bishopGiven), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.BISHOP_SACRIFICE), null)),
                    "a side that is far ahead gives nothing: " + givenBack);
            int defended = db.addGame("[White \"Defender\"]\n[Black \"x\"]\n[Result \"1-0\"]\n[SetUp \"1\"]\n"
                    + "[FEN \"2bq2k1/5pp1/7p/6B1/8/8/5PPP/2Q3K1 w - - 0 1\"]\n\n1. Kf1 hxg5 2. Qxg5 Qxg5 1-0");
            assertEquals(List.of(bishopGiven), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.BISHOP_SACRIFICE), null)),
                    "a bishop that was defended is lost for a pawn, not given: " + defended);
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.ROOK_SACRIFICE), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.KNIGHT_SACRIFICE), null)));

            int rookMinor = db.addGame("[White \"R\"]\n[Black \"b\"]\n[SetUp \"1\"]\n[FEN \"4k3/b4p2/8/8/8/8/R4P2/4K3 w - - 0 1\"]\n\n"
                    + "1. Ra3 Bb6 2. Ra2 Bc5 3. Ra3 Bb6 *");
            assertEquals(List.of(rookMinor), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.ROOK_AGAINST_MINOR), null)));
            int rookMinorRook = db.addGame("[White \"RB\"]\n[Black \"r\"]\n[SetUp \"1\"]\n[FEN \"4k3/r7/8/8/8/8/R7/1B2K3 w - - 0 1\"]\n\n"
                    + "1. Ra3 Ra6 2. Ra2 Ra7 3. Ra3 Ra6 *");
            int withPawn = db.addGame("[White \"RB\"]\n[Black \"r\"]\n[SetUp \"1\"]\n[FEN \"4k3/r7/8/8/8/8/R4P2/1B2K3 w - - 0 1\"]\n\n"
                    + "1. Ra3 Ra6 2. Ra2 Ra7 3. Ra3 Ra6 *");
            assertEquals(List.of(rookMinorRook), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.ROOK_AND_MINOR_AGAINST_ROOK), null)),
                    "with a pawn it is another endgame: " + withPawn);
            // how a game ends, and a check by two pieces
            int stalemate = db.addGame("[White \"Q\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"7k/8/5K2/6Q1/8/8/8/8 w - - 0 1\"]\n\n1. Qg6 1/2-1/2");
            int doubleCheck = db.addGame("[White \"RB\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"4k3/8/8/8/8/8/4B3/4RK2 w - - 0 1\"]\n\n1. Bb5+ Kf8 *");
            List<Integer> mates = ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.MATE), null));
            assertTrue(mates.containsAll(List.of(0, backRank, backRankOfWhite, smothered, traded)) && !mates.contains(stalemate), mates.toString());
            assertEquals(List.of(stalemate), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.STALEMATE), null)));
            found = db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.DOUBLE_CHECK), null);
            assertEquals(List.of(doubleCheck), ids(found), "a check by one piece is none");
            assertEquals(0, found.pliesBefore(doubleCheck));

            int knighted = db.addGame("[White \"P\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"8/4P1k1/8/8/8/8/8/4K3 w - - 0 1\"]\n\n1. Kd2 Kf7 2. e8=N *");
            int queened = db.addGame("[White \"P\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"8/4P1k1/8/8/8/8/8/4K3 w - - 0 1\"]\n\n1. Kd2 Kh7 2. e8=Q *");
            found = db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.UNDERPROMOTION), null);
            assertEquals(List.of(knighted), ids(found), "a queen is the usual thing: " + queened);
            assertEquals(2, found.pliesBefore(knighted));

            int queenMinors = db.addGame("[White \"Q\"]\n[Black \"bnn\"]\n[SetUp \"1\"]\n[FEN \"1nn1k3/b4p2/8/8/8/8/Q4P2/4K3 w - - 0 1\"]\n\n"
                    + "1. Qa3 Bb6 2. Qa2 Bc5 3. Qa3 Bb6 *");
            int queenRooks = db.addGame("[White \"rr\"]\n[Black \"q\"]\n[SetUp \"1\"]\n[FEN \"4k3/q7/8/8/8/8/R7/1R2K3 w - - 0 1\"]\n\n"
                    + "1. Ra3 Qa6 2. Ra2 Qa7 3. Ra3 Qa6 *");
            assertEquals(List.of(queenMinors), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.QUEEN_AGAINST_MINORS), null)));
            assertEquals(List.of(queenRooks), ids(db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.QUEEN_AGAINST_TWO_ROOKS), null)));

            // the games added after a search are looked through when asked for
            ChessDatabase.PatternGames before = db.findPattern(GameFilter.all(), GamePattern.of(null, GamePattern.Theme.UNDERPROMOTION), null);
            assertSame(before, db.findPatternInNewGames(before, GamePattern.of(null, GamePattern.Theme.UNDERPROMOTION)));
            int rooked = db.addGame("[White \"P\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"8/4P1k1/8/8/8/8/8/4K3 w - - 0 1\"]\n\n1. e8=R *");
            db.addGame("[White \"P\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"8/4P1k1/8/8/8/8/8/4K3 w - - 0 1\"]\n\n1. e8=Q *");
            ChessDatabase.PatternGames after = db.findPatternInNewGames(before, GamePattern.of(null, GamePattern.Theme.UNDERPROMOTION));
            assertEquals(List.of(knighted, rooked), ids(after));
            assertEquals("2 and 0", after.pliesBefore(knighted) + " and " + after.pliesBefore(rooked));
            assertSame(after, db.findPatternInNewGames(after, GamePattern.of(null, GamePattern.Theme.UNDERPROMOTION)));
            // and a game changed since is looked through again
            db.replaceGame(knighted, "[White \"P\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"8/4P1k1/8/8/8/8/8/4K3 w - - 0 1\"]\n\n1. e8=Q *");
            after = db.findPatternInChangedGame(after, GamePattern.of(null, GamePattern.Theme.UNDERPROMOTION), knighted);
            assertEquals(List.of(rooked), ids(after));
            db.replaceGame(knighted, "[White \"P\"]\n[Black \"k\"]\n[SetUp \"1\"]\n[FEN \"8/4P1k1/8/8/8/8/8/4K3 w - - 0 1\"]\n\n1. Kd2 Kf7 2. Kd3 Kg7 3. e8=B *");
            after = db.findPatternInChangedGame(after, GamePattern.of(null, GamePattern.Theme.UNDERPROMOTION), knighted);
            assertEquals(List.of(knighted, rooked), ids(after));
            assertEquals(4, after.pliesBefore(knighted));

            // a theme and moves: both
            assertEquals(List.of(backRank, backRankOfWhite),
                    ids(db.findPattern(GameFilter.all(), GamePattern.of("Ra8", GamePattern.Theme.BACK_RANK_MATE), null)));
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all(), GamePattern.of("Rd8", GamePattern.Theme.BACK_RANK_MATE), null)));
            // from one side of the board only, when asked so: the squares as they are written
            List<Integer> written = ids(db.findPattern(GameFilter.all(), GamePattern.of("Ra8", GamePattern.Theme.BACK_RANK_MATE, false), null));
            List<Integer> mirrored = ids(db.findPattern(GameFilter.all(), GamePattern.of("Ra1", GamePattern.Theme.BACK_RANK_MATE, false), null));
            assertEquals(1, written.size(), written.toString());
            assertEquals(1, mirrored.size(), mirrored.toString());
            assertEquals(java.util.Set.of(backRank, backRankOfWhite), new java.util.HashSet<>(List.of(written.get(0), mirrored.get(0))));
            assertEquals(List.of(isolated), ids(db.findPattern(GameFilter.all(), GamePattern.of("Re1 Re8", GamePattern.Theme.ISOLATED_QUEEN_PAWN), null)));

            // within the games of a filter only, and the games found narrow a later search
            assertEquals(List.of(), ids(db.findPattern(GameFilter.all().white("gift"), GamePattern.of("R?8#", null), null)));
            found = db.findPattern(GameFilter.all(), GamePattern.of("R?8#", null), null);
            assertEquals(List.of(backRank), ids(db.find(GameFilter.all().white("rook").among(found.ids()))));
            assertEquals(List.of(0, backRank, backRankOfWhite), ids(db.find(GameFilter.all().among(found.ids()))));

            // the listener hears of it and can give it up
            int[] heard = new int[3];
            assertEquals(List.of(0), ids(db.findPattern(GameFilter.all(), GamePattern.of("Rd8#", null), (done, of, in) -> {
                heard[0] = done;
                heard[1] = of;
                heard[2] = in;
                return true;
            })));
            assertEquals(List.of(db.gameCount(), db.gameCount(), 1), List.of(heard[0], heard[1], heard[2]));
            assertNull(db.findPattern(GameFilter.all(), GamePattern.of("Rd8#", null), (done, of, in) -> false));

            // what cannot be read is said with the move
            assertEquals("Zz9", assertThrows(IllegalArgumentException.class, () -> GamePattern.of("e4 Zz9", null)).getMessage());
            assertThrows(IllegalArgumentException.class, () -> GamePattern.of(" 1. ", null));
        }
    }

    private static List<Integer> ids(ChessDatabase.PatternGames games) {
        List<Integer> ids = new ArrayList<>();
        for (int id : games.ids()) {
            ids.add(id);
        }
        return ids;
    }

    @Test
    void findByMetadataAndPosition() throws IOException {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            db.importPgn(pgnFile);
            assertEquals(List.of(1, 2), ids(db.find(GameFilter.all().player("KASPAROV"))));
            assertEquals(List.of(2), ids(db.find(GameFilter.all().white("kasparov"))));
            assertEquals(List.of(2), ids(db.find(GameFilter.all().white("Kasparov,Garry"))), "no space after the comma");
            assertEquals(List.of(1, 2), ids(db.find(GameFilter.all().player("garry kasparov"))), "words in any order");
            assertEquals(List.of(1), ids(db.find(GameFilter.all().black("kasparov"))));
            assertEquals(List.of(0, 2), ids(db.find(GameFilter.all().player("morphy"))));
            assertEquals(List.of(1), ids(db.find(GameFilter.all().event("championship"))));
            assertEquals(List.of(1, 2), ids(db.find(GameFilter.all().years(1985, 2020))));
            assertEquals(List.of(0), ids(db.find(GameFilter.all().year(1858))));
            assertEquals(List.of(0), ids(db.find(GameFilter.all().result(Result.WHITE_WINS))));
            assertEquals(List.of(3), ids(db.find(GameFilter.all().result(Result.UNKNOWN))));
            assertEquals(List.of(1, 2), ids(db.find(GameFilter.all().eco("B30", "B49"))));
            assertEquals(List.of(2), ids(db.find(GameFilter.all().eco("B33"))));
            assertEquals(List.of(), ids(db.find(GameFilter.all().player("nobody"))), "rejected game left no trace");
            assertEquals(List.of(0, 1, 2, 3), ids(db.find(GameFilter.all().player("  "))), "blank text is no condition");

            assertEquals(List.of(1, 2), ids(db.find(GameFilter.all().position(AFTER_E4_C5_NF3))));
            assertEquals(List.of(2), ids(db.find(GameFilter.all().position(AFTER_E4_C5_NF3).result(Result.DRAW))));
            assertEquals(List.of(3), ids(db.find(GameFilter.all().position("8/P7/8/8/8/8/k7/7K w - - 5 40"))),
                    "move counters of the query are ignored");
            assertEquals(List.of(), ids(db.find(GameFilter.all().position(AFTER_E4_C5_NF3.replace(" b ", " w ")))));

            assertThrows(IllegalArgumentException.class, () -> GameFilter.all().position("not a fen"));
            assertThrows(IllegalArgumentException.class, () -> GameFilter.all().eco("Z99"));
        }
    }

    @Test
    void sorting() throws IOException {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            db.importPgn(pgnFile);
            GameList all = db.allGames();
            assertEquals(List.of(3, 0, 1, 2), ids(all.sorted(SortBy.DATE, true)));
            assertEquals(List.of(2, 1, 0, 3), ids(all.sorted(SortBy.DATE, false)));
            // Composer, Karpov, kasparov (case-insensitive), Morphy
            assertEquals(List.of(3, 1, 2, 0), ids(all.sorted(SortBy.WHITE, true)));
            assertEquals(List.of(2, 1, 0, 3), ids(all.sorted(SortBy.WHITE_ELO, false)), "ties stay in id order");
            assertEquals(List.of(3, 2, 1, 0), ids(all.sorted(SortBy.PLY_COUNT, true)));
            assertEquals(List.of(0, 1, 2, 3), ids(all.sorted(SortBy.DATE, false).sorted(SortBy.ID, true)));
            assertEquals(List.of(2, 1), ids(db.find(GameFilter.all().player("kasparov")).sorted(SortBy.DATE, false)));
        }
    }

    @Test
    void gameForDisplay() throws IOException {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            db.importPgn(pgnFile);
            Game opera = db.game(0);
            assertEquals("Morphy, Paul", opera.info().white());
            assertEquals("nobody", opera.tags().get("Annotator"));
            assertEquals(33, opera.plyCount());
            assertEquals("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", opera.startFen());
            assertEquals(opera.startFen(), opera.fenAfter(0));

            GameMove first = opera.moves().get(0);
            assertEquals(1, first.ply());
            assertEquals(1, first.moveNumber());
            assertTrue(first.white());
            assertEquals("e4", first.san());
            assertEquals("e2", first.from());
            assertEquals("e4", first.to());
            assertNull(first.promotion());
            assertEquals(opera.startFen(), first.fenBefore());
            assertEquals("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1", first.fenAfter());
            assertEquals(first.fenAfter(), opera.moves().get(1).fenBefore());
            assertEquals("e2e4", first.uci());
            assertEquals("a weak move", opera.moves().get(5).comment());
            assertEquals("Qb4", opera.moves().get(23).variations().get(0).moves().get(0).san());
            assertTrue(opera.info().hasComments() && opera.info().hasVariations());
            assertFalse(db.info(1).hasComments() || db.info(1).hasVariations());
            GameMove castle = opera.moves().get(22);
            assertEquals("O-O-O", castle.san());
            assertEquals(12, castle.moveNumber());
            assertEquals("e1c1", castle.uci());
            GameMove mate = opera.moves().get(32);
            assertEquals("Rd8#", mate.san());
            assertEquals(33, mate.ply());
            assertEquals("1n1Rkb1r/p4ppp/4q3/4p1B1/4P3/8/PPP2PPP/2K5 b k - 1 17", mate.fenAfter());
            assertEquals(mate.fenAfter(), opera.fenAfter(33));

            Game study = db.game(3);
            assertEquals("8/P7/8/8/8/8/k7/7K w - - 0 1", study.startFen());
            GameMove promotion = study.moves().get(0);
            assertEquals("a8=Q+", promotion.san());
            assertEquals("Q", promotion.promotion());
            assertEquals("a7a8q", promotion.uci());
            assertFalse(study.moves().get(1).white());

            Game sicilian = db.game(1);
            assertEquals(3, sicilian.plyOfPosition(AFTER_E4_C5_NF3));
            assertEquals(0, sicilian.plyOfPosition(sicilian.startFen()));
            assertEquals(-1, opera.plyOfPosition(AFTER_E4_C5_NF3));

            assertTrue(opera.pgn().startsWith("[Event \"Paris\"]\n"), opera.pgn());
            assertTrue(opera.pgn().contains("16. Qb8+ Nxb8 17. Rd8# 1-0"), opera.pgn());
            assertThrows(UnsupportedOperationException.class, () -> opera.moves().clear());
            assertThrows(IndexOutOfBoundsException.class, () -> db.game(99));
        }
    }

    @Test
    void addDeleteAndReopen() throws Exception {
        int added;
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            db.importPgn(pgnFile);
            added = db.addGame("""
                    [White "New, Player"]
                    [Black "Kasparov, Garry"]
                    [Result "1-0"]

                    1. e4 c5 2. Nf3 d6 1-0
                    """);
            assertEquals(4, added);
            assertEquals(5, db.gameCount());
            assertEquals(List.of(1, 2, 4), ids(db.find(GameFilter.all().position(AFTER_E4_C5_NF3))),
                    "a game is searchable by position right after it is added");

            InvalidGameException e = assertThrows(InvalidGameException.class, () -> db.addGame("1. e4 e5 2. Ke3 *"));
            assertTrue(e.getMessage().contains("Ke3"), e.getMessage());
            assertThrows(InvalidGameException.class, () -> db.addGame("   "));
            assertEquals(5, db.gameCount());

            GameList before = db.allGames();
            db.deleteGame(1);
            db.deleteGame(1);
            assertEquals(4, db.gameCount());
            assertEquals(List.of(0, 2, 3, 4), ids(db.allGames()));
            assertEquals(List.of(2, 4), ids(db.find(GameFilter.all().position(AFTER_E4_C5_NF3))));
            assertEquals("Karpov, Anatoly", before.get(1).white(), "an older list can still show the deleted row");
            // a list that shows deleted games as deleted asks for them; a search by position has none
            assertEquals(List.of(0, 1, 2, 3, 4), ids(db.find(GameFilter.all().withDeleted())));
            assertEquals(List.of(1), ids(db.find(GameFilter.all().white("karpov").withDeleted())));
            assertEquals(List.of(), ids(db.find(GameFilter.all().white("karpov"))));
            assertEquals(List.of(2, 4), ids(db.find(GameFilter.all().position(AFTER_E4_C5_NF3).withDeleted())));

            // a deleted game is only marked: it is listed among the deleted and comes back as it was
            assertTrue(db.isDeleted(1));
            assertEquals(List.of(1), ids(db.deletedGames()));
            db.restoreGames(new int[] {1, 1, 0});
            assertFalse(db.isDeleted(1));
            assertEquals(5, db.gameCount());
            assertEquals(List.of(0, 1, 2, 3, 4), ids(db.allGames()));
            assertEquals(List.of(1, 2, 4), ids(db.find(GameFilter.all().position(AFTER_E4_C5_NF3))), "found by position again");
            assertTrue(db.deletedGames().isEmpty());
            assertEquals(db.info(1).plyCount(), db.storedLine(1).moves().length);
            assertEquals(null, db.storedLine(1).startFen());
            db.deleteGames(new int[] {1, 3, 1});
            assertEquals(3, db.gameCount());
            db.restoreGames(new int[] {3});
            assertEquals(List.of(1), ids(db.deletedGames()));
        }
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            assertEquals(4, db.gameCount());
            assertEquals(List.of(0, 2, 3, 4), ids(db.allGames()));
            assertEquals("New, Player", db.info(added).white());
            assertEquals(List.of(2, 4), ids(db.find(GameFilter.all().position(AFTER_E4_C5_NF3))));
            assertEquals(List.of("Kasparov, Garry", "kasparov, Garry"), db.playerNames("kasp", 10));
            assertEquals(1, db.playerNames("", 1).size());
            db.restoreGames(new int[] {1}); // a game deleted in an earlier session
        }
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            assertEquals(5, db.gameCount());
            assertEquals(List.of(1, 2, 4), ids(db.find(GameFilter.all().position(AFTER_E4_C5_NF3))));
        }
    }

    @Test
    void compactingTakesTheDeletedGamesOutForGood(@TempDir Path tmp) throws Exception {
        Path dir = tmp.resolve("pack.tby");
        String[] pgns = new String[6];
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            for (int i = 0; i < 6; i++) {
                db.addGame("[White \"Player " + i + "\"]\n[Black \"Other\"]\n[Round \"3." + i + "\"]\n\n1. e4 c5 2. Nf3 {note " + i + "} "
                        + (i % 2 == 0 ? "d6 (2... e6 3. d4) 3. d4" : "Nc6") + " *\n");
            }
            db.replaceGame(4, "[White \"Player 4\"]\n[Black \"Renamed\"]\n\n1. d4 d5 2. c4 e6 1/2-1/2\n"); // its old moves stay behind
            db.deleteGames(new int[] {1, 3});
            for (int i = 0; i < 6; i++) {
                pgns[i] = db.game(i).pgn();
            }
        }
        java.util.List<String> said = new java.util.ArrayList<>();
        ChessDatabase.Compacted c = ChessDatabase.compact(dir, new ChessDatabase.CompactListener() {
            @Override
            public void gamesCopied(int done, int of) {
                said.add(done + "/" + of);
            }

            @Override
            public void indexingPositions() {
                said.add("index");
            }
        });
        assertEquals(4, c.games());
        assertEquals(2, c.removed());
        assertTrue(c.bytesAfter() < c.bytesBefore(), c.bytesBefore() + " -> " + c.bytesAfter());
        assertEquals(List.of(0, -1, 1, -1, 2, 3), java.util.Arrays.stream(c.newIds()).boxed().toList());
        assertEquals(List.of("0/6", "6/6", "index"), said);
        try (java.util.stream.Stream<Path> beside = java.nio.file.Files.list(tmp)) {
            assertEquals(List.of(dir), beside.toList(), "nothing is left beside the database");
        }
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            assertEquals(4, db.gameCount());
            assertTrue(db.deletedGames().isEmpty());
            assertEquals(List.of(0, 1, 2, 3), ids(db.allGames()));
            int[] before = {0, 2, 4, 5};
            for (int id = 0; id < 4; id++) {
                assertEquals(pgns[before[id]], db.game(id).pgn(), "game " + id + " is the game it was");
            }
            assertEquals(List.of(0, 1, 3), ids(db.find(GameFilter.all().position(AFTER_E4_C5_NF3))));
            assertEquals(List.of(2), ids(db.find(GameFilter.all().black("Renamed"))));
            assertEquals(List.of(), db.playerNames("Player 1", 5), "a name no game uses is gone");
            assertEquals(4, db.addGame("1. e4 *"), "and the database goes on as any other");
        }
        // what is no database is left alone
        assertThrows(java.nio.file.NoSuchFileException.class, () -> ChessDatabase.compact(tmp.resolve("none.tby"), new ChessDatabase.CompactListener() {}));
    }

    private static final String ANNOTATED = """
            [Event "Annotated"]
            [Site "?"]
            [Date "????.??.??"]
            [Round "?"]
            [White "A"]
            [Black "B"]
            [Result "1-0"]

            {Game intro} 1. e4! {best by
            test} e5 (1... c5 {Sicilian} 2. Nf3 (2. c3 $5 d5) 2... d6 {main}) (1... e6 2. d4 -- 3. Nc3)
            {back to the game} 2. Nf3 $14 Nc6 ; line comment
            3. Bb5 ?! a6 {final} 1-0
            """;
    private static final String ANNOTATED_MOVETEXT = "{Game intro} 1. e4! {best by test} 1... e5 "
            + "(1... c5 {Sicilian} 2. Nf3 (2. c3!? d5) 2... d6 {main}) (1... e6 2. d4 -- 3. Nc3) "
            + "{back to the game} 2. Nf3 $14 Nc6 {line comment} 3. Bb5?! a6 {final} 1-0";

    private static String movetext(Game g) {
        String pgn = g.pgn();
        return pgn.substring(pgn.indexOf("\n\n") + 2).trim().replace('\n', ' ');
    }

    @Test
    void theImportNamesTheGamesWithALineCutShort() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(tmp.resolve("cut.tby"))) {
            // a move that cannot be played, in a game that begins at move 30 with Black to move
            ImportResult r = db.importPgn(new java.io.StringReader("""
                    [White "Tal, Mihail"]
                    [Black "?"]
                    [FEN "4k3/8/8/8/8/8/4P3/4K3 b - - 0 30"]

                    30... Kd7 31. e4 (31. Kd2 Kd6 (31... Qh4 32. e3)) 31... Kd6 *

                    [White "Whole"]
                    [Black "Game"]

                    1. e4 (1. d4 d5) 1... e5 *
                    """), null);
            assertEquals(2, r.imported());
            assertEquals(1, r.gamesWithTruncatedVariations());
            assertEquals(List.of("game 1: Tal, Mihail \u2013 ?: variation cut at the illegal move 31... Qh4"), r.cutGames());
            r = db.importPgn(new java.io.StringReader("[White \"X\"]\n[FEN \"4k3/8/8/8/8/8/4P3/4K3 b - - 0 30\"]\n\n"
                    + "30... Kd7 31. e4 (31. Kd2 Kd6 (31... Qh4 32. e3)) 31... Kd6 *\n"), null);
            assertEquals(List.of("game 3: X \u2013 ?: variation cut at the illegal move 31... Qh4"), r.cutGames());

            // a null move is a move, however it is spelt: no line is cut at it
            r = db.importPgn(new java.io.StringReader("""
                    [White "Y"]

                    1. e4 e5 (1... Qh4 2. g3) 2. Nf3 (2. -- Nc6) *

                    [White "Z"]

                    1. e4 e5 2. Nf3 (2. 0000 Nc6 3. d4) (2. Nc3 null 3. d4) 2... Nc6 *
                    """), null);
            assertEquals(1, r.gamesWithTruncatedVariations());
            assertEquals(List.of("game 4: Y \u2013 ?: variation cut at the illegal move 1... Qh4"), r.cutGames());
            assertTrue(db.game(3).pgn().contains("2. Nf3 (2. -- Nc6) *"), db.game(3).pgn());
            assertTrue(db.game(4).pgn().contains("2. Nf3 (2. -- Nc6 3. d4) (2. Nc3 -- 3. d4) 2... Nc6 *"), db.game(4).pgn());

            // except that of a side in check, which cannot pass: in a variation the line ends there, in the main line the game is refused
            r = db.importPgn(new java.io.StringReader("""
                    [White "Checked"]

                    1. e4 f5 2. Qh5+ (2. d4 e6 3. Qh5+ -- 4. d5) 2... g6 *

                    [White "Refused"]

                    1. e4 f5 2. Qh5+ -- 3. Qxe8 *
                    """), null);
            assertEquals(1, r.imported());
            assertEquals(1, r.rejected());
            assertEquals(List.of("game 6: Checked \u2013 ?: variation cut at the illegal move 3... --"), r.cutGames());
            assertTrue(db.game(5).pgn().contains("2. Qh5+ (2. d4 e6 3. Qh5+) 2... g6 *"), db.game(5).pgn());
        }
    }

    @Test
    void aNullMoveTakesASymbolAndStrayWordsAreNoGames() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            int id = db.addGame("1. e4 --? 2. d4 (2. Nf3 0000!? 3. d4 null $14) 2... e5 (2... pass!) *");
            String pgn = db.game(id).pgn();
            assertTrue(pgn.contains("1. e4 --? 2. d4 (2. Nf3 --!? 3. d4 -- $14) 2... e5 (2... --!) *"), pgn);
            assertEquals(List.of(2), db.game(id).moves().get(1).nags());
            assertEquals(pgn, db.game(db.addGame(pgn)).pgn(), "what is written reads back as the same game");

            // a line of dashes or a stray word between the games is no game of one null move
            ImportResult r = db.importPgn(new java.io.StringReader(
                    "[White \"A\"]\n\n1. e4 e5 *\n\n--\n\nnull\n\n[White \"B\"]\n\n1. d4 *\n\npass\n"), null);
            assertEquals("2 imported, 0 rejected", r.imported() + " imported, " + r.rejected() + " rejected");
            assertEquals(4, db.gameCount());
            // with tags, a game of nothing but a pass is one: a forfeit against "BYE" in a ChessBase database
            assertEquals(1, db.game(db.addGame("[White \"Litvan, Gabor\"]\n[Black \"BYE\"]\n\n1. -- 1-0")).info().plyCount());
        }
    }

    @Test
    void commentsAndVariations() throws Exception {
        Path annotatedFile = tmp.resolve("annotated.pgn");
        Files.writeString(annotatedFile, ANNOTATED);
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            ImportResult r = db.importPgn(annotatedFile);
            assertEquals(1, r.imported());
            assertEquals(0, r.gamesWithTruncatedVariations(), "the null move is a move of its variation");
            assertEquals(List.of(), r.cutGames());

            Game g = db.game(0);
            assertTrue(g.info().hasComments() && g.info().hasVariations());
            assertEquals(List.of("e4", "e5", "Nf3", "Nc6", "Bb5", "a6"), g.moves().stream().map(GameMove::san).toList());

            GameMove e4 = g.moves().get(0);
            assertEquals("Game intro", e4.commentBefore());
            assertEquals("best by test", e4.comment());
            assertEquals(List.of(1), e4.nags());
            assertEquals("!", e4.symbol());

            GameMove e5 = g.moves().get(1);
            assertEquals(2, e5.variations().size());
            GameLine sicilian = e5.variations().get(0);
            assertEquals(List.of("c5", "Nf3", "d6"), sicilian.moves().stream().map(GameMove::san).toList());
            GameMove c5 = sicilian.moves().get(0);
            assertEquals("Sicilian", c5.comment());
            assertEquals(2, c5.ply());
            assertEquals(1, c5.moveNumber());
            assertFalse(c5.white());
            assertEquals(e5.fenBefore(), c5.fenBefore(), "a variation starts where its parent move does");
            assertEquals("rnbqkbnr/pp1ppppp/8/2p5/4P3/8/PPPP1PPP/RNBQKBNR w KQkq c6 0 2", c5.fenAfter());
            GameLine alapin = sicilian.moves().get(1).variations().get(0);
            assertEquals(List.of("c3", "d5"), alapin.moves().stream().map(GameMove::san).toList());
            assertEquals("!?", alapin.moves().get(0).symbol());
            assertEquals(3, alapin.moves().get(0).ply());
            assertEquals("main", sicilian.moves().get(2).comment());
            List<GameMove> french = e5.variations().get(1).moves();
            assertEquals(List.of("e6", "d4", "--", "Nc3"), french.stream().map(GameMove::san).toList());
            GameMove pass = french.get(2);
            assertTrue(pass.isNull() && pass.from() == null && pass.to() == null && !pass.white());
            assertEquals("0000", pass.uci());
            assertEquals("rnbqkbnr/pppp1ppp/4p3/8/3PP3/8/PPP2PPP/RNBQKBNR w KQkq - 1 3", pass.fenAfter(), "the same position, White to move again");
            assertEquals(3, french.get(3).moveNumber());

            GameMove nf3 = g.moves().get(2);
            assertEquals("back to the game", nf3.commentBefore());
            assertEquals(List.of(14), nf3.nags());
            assertEquals("", nf3.symbol());
            assertEquals("line comment", g.moves().get(3).comment());
            assertEquals("?!", g.moves().get(4).symbol());
            assertEquals("final", g.moves().get(5).comment());
            assertNull(g.mainLine().trailingComment());

            assertEquals(ANNOTATED_MOVETEXT, movetext(g));

            // variations are not searchable: 1...c5 occurs only in one
            assertTrue(db.find(GameFilter.all().position(c5.fenAfter())).isEmpty());
            assertEquals(1, db.find(GameFilter.all().position(e5.fenAfter())).size());

            // what was exported imports back to the same thing
            int copy = db.addGame(g.pgn());
            assertEquals(g.pgn(), db.game(copy).pgn());
        }
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            assertEquals(ANNOTATED_MOVETEXT, movetext(db.game(0)));
        }
    }

    @Test
    void lineEndingCommentAndCommentOnlyGame() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            int id = db.addGame("1. e4 e5 (1... c5 2. Nf3 {end of variation}) {after the variation} *");
            Game g = db.game(id);
            assertEquals("after the variation", g.mainLine().trailingComment());
            assertNull(g.moves().get(1).comment());
            assertEquals("end of variation", g.moves().get(1).variations().get(0).moves().get(1).comment());
            assertEquals("1. e4 e5 (1... c5 2. Nf3 {end of variation}) {after the variation} *", movetext(g));

            int empty = db.addGame("[White \"X\"]\n\n{nothing was played} *");
            assertEquals(0, db.game(empty).plyCount());
            assertEquals("nothing was played", db.game(empty).mainLine().trailingComment());
            assertTrue(db.info(empty).hasComments());
        }
    }

    @Test
    void replaceGameKeepsTheId() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            db.importPgn(pgnFile);
            // annotate game 1: same moves, new comment, variation and a tag
            String edited = db.game(1).pgn()
                    .replace("[Site \"Moscow\"]", "[Site \"Moskva\"]")
                    .replace("2. Nf3", "2. Nf3 {the open Sicilian} (2. c3)");
            assertEquals(1, db.replaceGame(1, edited));
            Game g = db.game(1);
            assertEquals("Moskva", g.info().site());
            assertEquals("the open Sicilian", g.moves().get(2).comment());
            assertEquals("c3", g.moves().get(2).variations().get(0).moves().get(0).san());
            assertTrue(g.info().hasComments() && g.info().hasVariations());
            assertEquals(4, db.gameCount());
            assertEquals(List.of(1, 2), ids(db.find(GameFilter.all().position(AFTER_E4_C5_NF3))));

            // a different main line: the game keeps its id, and is found by its new positions only
            String beforeEdit = db.game(1).moves().get(7).fenAfter();
            assertEquals(List.of(1), ids(db.find(GameFilter.all().position(beforeEdit))));
            int same = db.replaceGame(1, g.pgn().replace("4. Nxd4 Nc6", "4. Nxd4 a6"));
            assertEquals(1, same);
            assertEquals(4, db.gameCount());
            assertEquals(List.of(0, 1, 2, 3), ids(db.allGames()));
            assertEquals("a6", db.game(1).moves().get(7).san());
            assertEquals("the open Sicilian", db.game(1).moves().get(2).comment());
            assertEquals(List.of(1, 2), ids(db.find(GameFilter.all().position(AFTER_E4_C5_NF3))));
            assertEquals(List.of(), ids(db.find(GameFilter.all().position(beforeEdit))), "the old position is gone");
            assertEquals(List.of(1), ids(db.find(GameFilter.all().position(db.game(1).moves().get(7).fenAfter()))));

            assertThrows(InvalidGameException.class, () -> db.replaceGame(2, "1. e4 e5 2. Ke3 *"));
            assertEquals(3, db.game(2).plyCount(), "a failed replace changes nothing");
        }
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            assertEquals("the open Sicilian", db.game(1).moves().get(2).comment());
            assertEquals(List.of(0, 1, 2, 3), ids(db.allGames()));
            assertEquals(List.of(1), ids(db.find(GameFilter.all().position(db.game(1).moves().get(7).fenAfter()))),
                    "found by the new position after reopening too");
            assertEquals(List.of(1, 2), ids(db.find(GameFilter.all().position(AFTER_E4_C5_NF3))));
        }
    }

    @Test
    void importProblemsAreReportedNotThrownAsSurprises() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            // a directory instead of a file: a plain IOException, nothing unchecked
            assertThrows(IOException.class, () -> db.importPgn(tmp));
            assertEquals(0, db.gameCount());

            // one game with an absurd name is rejected; its neighbours are imported
            Path file = tmp.resolve("long-name.pgn");
            Files.writeString(file, "[White \"A\"]\n\n1. e4 *\n\n[White \"" + "x".repeat(70_000)
                    + "\"]\n\n1. d4 *\n\n[White \"C\"]\n\n1. c4 1-0 {text after the result}\n\n");
            ImportResult r = db.importPgn(file);
            assertEquals(2, r.imported());
            assertEquals(1, r.rejected());
            assertTrue(r.errors().get(0).contains("longer than 65535 bytes"), r.errors().toString());
            assertEquals(2, db.gameCount());
            assertEquals(List.of("A", "C"), db.allGames().page(0, 10).stream().map(GameInfo::white).toList());
            assertEquals("text after the result", db.game(1).moves().get(0).comment());
            db.rebuildPositionIndex();
            assertEquals(2, db.find(GameFilter.all().position(db.game(0).startFen())).size());
        }
    }

    @Test
    void gamesSortByRoundAndThenBySubround() throws Exception {
        String[] rounds = {"2.1", "10.2", "1.2", "?", "2", "1.10", "1.1", "10.1", "2.10", "1.2.3", "final"};
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            for (String round : rounds) {
                db.addGame("[White \"A\"]\n[Black \"B\"]\n[Round \"" + round + "\"]\n\n1. e4 *");
            }
        }
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            GameList byRound = db.allGames().sorted(SortBy.ROUND, true);
            List<String> order = new ArrayList<>();
            for (int i = 0; i < byRound.size(); i++) {
                order.add(byRound.get(i).round());
            }
            // unknown first; then by round as a number, and within a round by the number after the dot
            assertEquals(List.of("?", "?", "1.1", "1.2", "1.2", "1.10", "2", "2.1", "2.10", "10.1", "10.2"), order);
            assertEquals(List.of(3, 10, 6, 2, 9, 5, 4, 0, 8, 7, 1), ids(byRound), "equal rounds stay in id order");
            GameList descending = db.allGames().sorted(SortBy.ROUND, false);
            assertEquals("10.2", descending.get(0).round());
            assertEquals("?", descending.get(descending.size() - 1).round());
            // what the list shows is the round the search uses; the game itself keeps its tag to the letter
            assertEquals("1.2.3", db.game(9).tags().get("Round"));
            assertEquals("final", db.game(10).tags().get("Round"));
            assertEquals("2.1", db.game(0).tags().get("Round"));
            assertTrue(db.game(0).pgn().contains("[Round \"2.1\"]"));
        }
    }

    @Test
    void chess960GamesAreStoredSearchedAndExported(@TempDir Path tmp) throws Exception {
        String start = "rnbkqbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBKQBNR w ";
        String moves = "1. e4 e5 2. Nf3 Nf6 3. Bc4 Bc5 4. Qe2 Qe7 5. O-O O-O 6. d3 d6 *";
        try (ChessDatabase db = ChessDatabase.create(tmp.resolve("frc.tby"))) {
            // as most programs write it: the Variant tag and the castling rights as KQkq
            int tagged = db.addGame("[White \"A\"]\n[Black \"B\"]\n[Variant \"Chess960\"]\n[SetUp \"1\"]\n[FEN \"" + start
                    + "KQkq - 0 1\"]\n\n" + moves);
            // without the tag: the rights as KQkq, which standard chess does not have in this position ...
            int untagged = db.addGame("[White \"C\"]\n[Black \"D\"]\n[SetUp \"1\"]\n[FEN \"" + start + "KQkq - 0 1\"]\n\n" + moves);
            // ... and by the files of the rooks
            int byFiles = db.addGame("[White \"E\"]\n[Black \"F\"]\n[SetUp \"1\"]\n[FEN \"" + start + "HAha - 0 1\"]\n\n" + moves);
            int standard = db.addGame("[White \"G\"]\n[Black \"H\"]\n\n1. e4 e5 2. Nf3 Nc6 3. Bc4 Bc5 4. O-O *");
            // the standard position under the name of the variant: played by the standard rules, listed as Chess960
            int position518 = db.addGame("[White \"I\"]\n[Black \"J\"]\n[Variant \"Fischerandom\"]\n\n1. e4 e5 2. Nf3 Nc6 3. Bc4 Bc5 4. O-O *");

            String castled = "rnb2rk1/ppppqppp/5n2/2b1p3/2B1P3/5N2/PPPPQPPP/RNB2RK1 w - - 8 6";
            for (int id : new int[] {tagged, untagged, byFiles}) {
                Game game = db.game(id);
                assertTrue(game.info().chess960(), "game " + id);
                assertEquals(start + "HAha - 0 1", game.startFen());
                assertEquals("Chess960", game.tags().get("Variant"));
                assertTrue(game.pgn().contains(moves.replace(" *", "")), game.pgn());
                assertEquals(castled, game.mainLine().moves().get(9).fenAfter(), "after 5... O-O");
            }
            assertFalse(db.info(standard).chess960());
            assertTrue(db.info(position518).chess960());
            // a game from a position of its own is told from one from a start position, of chess or of Chess960
            int fragment = db.addGame("[White \"G\"]\n[Black \"H\"]\n[SetUp \"1\"]\n[FEN \"8/P7/8/8/8/8/k7/7K w - - 0 1\"]\n\n1. a8=Q+ *");
            assertTrue(db.info(fragment).fromPosition());
            assertFalse(db.info(standard).fromPosition());
            assertFalse(db.info(position518).fromPosition(), "a start position of Chess960 is no fragment");
            assertFalse(db.info(tagged).fromPosition());
            int fromStart = db.addGame("[White \"I\"]\n[Black \"J\"]\n[SetUp \"1\"]\n[FEN \"rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1\"]\n\n1. e4 *");
            assertFalse(db.info(fromStart).fromPosition(), "a FEN tag with the start position makes no fragment");
            int fragment960 = db.addGame("[White \"K\"]\n[Black \"L\"]\n[Variant \"Chess960\"]\n[SetUp \"1\"]\n[FEN \"8/P7/8/8/8/8/k7/7K w - - 0 1\"]\n\n1. a8=Q+ *");
            assertTrue(db.info(fragment960).fromPosition(), "a fragment of a Chess960 game");
            assertEquals("FEN needs at least placement and side to move", ImportResult.reason("FEN needs at least placement and side to move: xyz"));
            assertEquals("Chess960 game without a start position", ImportResult.reason("Chess960 game without a start position"));
            assertEquals("move N: a move from … to itself", ImportResult.reason("move 12: a move from e4 to itself"));
            assertEquals(5, db.find(GameFilter.all().chess960()).size(), "with the fragment");

            // the position after both sides have castled is found in the three games, by either notation of no rights left
            assertEquals(3, db.find(GameFilter.all().position(castled)).size());
            // the start position, searched for the way the database writes it
            assertEquals(3, db.find(GameFilter.all().position(start + "HAha - 0 1")).size());

            // what is exported comes back as the same games
            String pgn = db.game(untagged).pgn();
            int again = db.addGame(pgn);
            assertEquals(db.game(untagged).pgn(), db.game(again).pgn());
            assertTrue(db.info(again).chess960());
        }
    }

    @Test
    void chess960IsRecognisedWithoutMisreadingOtherGames(@TempDir Path tmp) throws Exception {
        String start = "rnbkqbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBKQBNR w ";
        try (ChessDatabase db = ChessDatabase.create(tmp.resolve("mixed.tby"))) {
            // from one of the 960 start positions, no Variant tag, nobody castles: Chess960 all the same
            int quiet = db.addGame("[White \"A\"]\n[Black \"B\"]\n[SetUp \"1\"]\n[FEN \"" + start + "KQkq - 0 1\"]\n\n1. e4 e5 2. Nf3 Nf6 *");
            assertTrue(db.info(quiet).chess960());
            assertEquals(start + "HAha - 0 1", db.game(quiet).startFen());

            // a tag of its own stays what it is
            int fromPosition = db.addGame("[White \"A\"]\n[Black \"B\"]\n[Variant \"From Position\"]\n[SetUp \"1\"]\n[FEN \"" + start
                    + "HAha - 0 1\"]\n\n1. e4 e5 *");
            assertTrue(db.info(fromPosition).chess960());
            assertEquals("From Position", db.game(fromPosition).tags().get("Variant"));

            // another variant from a Chess960 start position: its own moves are not chess, and its tag stays
            assertThrows(InvalidGameException.class, () -> db.addGame("[White \"A\"]\n[Black \"B\"]\n[Variant \"Crazyhouse960\"]\n[SetUp \"1\"]\n[FEN \""
                    + start + "KQkq - 0 1\"]\n\n1. e4 d5 2. exd5 Qxd5 3. P@e4 *"));
            int played = db.addGame("[White \"A\"]\n[Black \"B\"]\n[Variant \"Crazyhouse960\"]\n[SetUp \"1\"]\n[FEN \""
                    + start + "KQkq - 0 1\"]\n\n1. e4 d5 *");
            assertEquals("Crazyhouse960", db.game(played).tags().get("Variant"));

            // the standard position with the rights written by the files of the rooks is a standard game
            int standard = db.addGame("[White \"A\"]\n[Black \"B\"]\n[SetUp \"1\"]\n[FEN \"rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w HAha - 0 1\"]\n\n"
                    + "1. e4 e5 2. Nf3 Nf6 3. Bc4 Bc5 4. O-O O-O *");
            assertFalse(db.info(standard).chess960());
            assertEquals(Board.START_FEN, db.game(standard).startFen());
            assertTrue(db.game(standard).pgn().contains("4. O-O O-O"));

            // where the king goes when it castles, also in Chess960, where the move is stored as king takes rook
            int castles = db.addGame("[White \"A\"]\n[Black \"B\"]\n[Variant \"Chess960\"]\n[SetUp \"1\"]\n[FEN \"" + start
                    + "KQkq - 0 1\"]\n\n1. e4 e5 2. Nf3 Nf6 3. Bc4 Bc5 4. Qe2 Qe7 5. O-O *");
            GameMove castling = db.game(castles).mainLine().moves().get(8);
            assertEquals("O-O", castling.san());
            assertEquals("d1", castling.from());
            assertEquals("g1", castling.to());
        }
        // a start position stored by an earlier version with rights it did not understand: they still do not exist
        assertEquals(0, Board.fromStoredFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w HAha - 0 1", false).castling());
        assertEquals(15, Board.fromStoredFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w HAha - 0 1", true).castling());
        assertEquals(15, Board.fromStoredFen(Board.START_FEN, false).castling());
        assertEquals(3, Board.fromStoredFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQha - 0 1", false).castling());
    }
}
