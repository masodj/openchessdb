package cz.openchessdb.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import cz.openchessdb.db.ChessDatabase;
import cz.openchessdb.db.GameFilter;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Downloads from a server of the test's own that answers like Lichess and Chess.com do. */
public class SourceDownloadTest {
    @TempDir
    Path tmp;
    private HttpServer server;
    /** What the server answers, by path; a missing path is a 404. */
    private final Map<String, String> pages = new ConcurrentHashMap<>();
    /** Files the server has, by path, byte for byte. */
    private final Map<String, byte[]> files = new ConcurrentHashMap<>();
    private final List<String> requests = java.util.Collections.synchronizedList(new ArrayList<>());
    /** The forms sent, as they came. */
    private final List<String> forms = java.util.Collections.synchronizedList(new ArrayList<>());
    private final List<String> agents = java.util.Collections.synchronizedList(new ArrayList<>());
    /** So many of the next requests are answered with 429. */
    private final AtomicInteger busy = new AtomicInteger();

    private static final SourceDownload.Listener QUIET = new SourceDownload.Listener() {
        @Override
        public void received(int games) { }

        @Override
        public void stored() { }

        @Override
        public void waiting(int seconds) { }
    };

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String uri = exchange.getRequestURI().toString();
            requests.add(uri);
            agents.add(String.valueOf(exchange.getRequestHeaders().getFirst("User-Agent")));
            String path = exchange.getRequestURI().getPath();
            boolean form = exchange.getRequestMethod().equals("POST");
            if (form) {
                // a form: what it asks for is in what it sends, and the answer is a file to save
                String sent = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                forms.add(sent);
                java.util.regex.Matcher round = java.util.regex.Pattern.compile("txt_rdvon=(\\d+)").matcher(sent);
                path += "?round=" + (round.find() ? round.group(1) : "");
                exchange.getResponseHeaders().add("Content-Disposition", "attachment; filename= \"games.pgn\"");
            }
            byte[] page = files.containsKey(path) ? files.get(path)
                    : pages.containsKey(path) ? pages.get(path).getBytes(StandardCharsets.UTF_8) : null;
            int status = busy.getAndUpdate(n -> Math.max(0, n - 1)) > 0 ? 429 : page == null ? 404 : 200;
            // like a web server does for files: the content has a name, and who has that content already gets none
            String etag = page == null ? null : "\"" + java.util.Arrays.hashCode(page) + "\"";
            if (status == 200 && etag.equals(exchange.getRequestHeaders().getFirst("If-None-Match"))) {
                exchange.sendResponseHeaders(304, -1);
                exchange.close();
                return;
            }
            if (status == 200) {
                exchange.getResponseHeaders().add("ETag", etag);
            }
            byte[] body = status == 200 ? page : "no".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        use(this, tmp.resolve("sources"));
    }

    /** Points the downloads at the test's server and the given directory; also for tests of the user interface. */
    public static void use(SourceDownloadTest test, Path directory) {
        String address = "http://127.0.0.1:" + test.server.getAddress().getPort();
        SourceDownload.lichess = address;
        SourceDownload.chessCom = address;
        SourceDownload.twic = address;
        ChessCz.site = address;
        ChessResults.site = address;
        OpeningExplorer.site = address;
        Tablebase.site = address;
        UpdateCheck.site = address;
        SourceDownload.pauseSeconds = 1;
        BroadcastFollower.secondMillis = 20; // a round is asked for again in a third of a second
        System.setProperty(SourceList.DIRECTORY_PROPERTY, directory.toString());
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        System.clearProperty(SourceList.DIRECTORY_PROPERTY);
    }

    public void page(String path, String content) {
        pages.put(path, content);
    }

    public static String lichessGame(String id, String time, String variant, String moves) {
        return "[Event \"Rated blitz game\"]\n[Site \"https://lichess.org/" + id + "\"]\n[White \"tester\"]\n[Black \"rival\"]\n"
                + "[Result \"1-0\"]\n[UTCDate \"2024.05.17\"]\n[UTCTime \"" + time + "\"]\n[Variant \"" + variant + "\"]\n\n"
                + moves + " 1-0\n\n\n";
    }

    private static String chessComGame(String id, String variant, String moves) {
        return "[Event \"Live Chess\"]\n[Site \"Chess.com\"]\n[White \"Tester\"]\n[Black \"rival\"]\n[Result \"0-1\"]\n"
                + (variant == null ? "" : "[Variant \"" + variant + "\"]\n")
                + "[Link \"https://www.chess.com/game/live/" + id + "\"]\n\n" + moves + " 0-1\n\n";
    }

    private SourceDownload.Result download(GameSource source) throws IOException {
        Files.createDirectories(SourceList.directory());
        Path dir = SourceList.database(source);
        try (ChessDatabase db = ChessDatabase.isDatabase(dir) ? ChessDatabase.open(dir) : ChessDatabase.create(dir)) {
            return new SourceDownload(source, db, "1.2.3", QUIET).run();
        }
    }

    private static int games(GameSource source) throws IOException {
        try (ChessDatabase db = ChessDatabase.open(SourceList.database(source))) {
            return db.gameCount();
        }
    }

    @Test
    void lichessGamesAreDownloadedAndOnlyNewOnesNextTime() throws IOException {
        GameSource source = new GameSource(GameSource.Service.LICHESS, "Tester");
        page("/api/games/user/Tester", lichessGame("aaaaaaaa", "10:00:00", "Standard", "1. e4 e5 2. Nf3 { [%clk 0:02:58] } Nc6")
                + lichessGame("bbbbbbbb", "11:00:00", "Crazyhouse", "1. e4 e5 2. N@f3")
                + lichessGame("cccccccc", "12:30:00", "Standard", "1. d4 d5"));
        SourceDownload.Result first = download(source);
        assertEquals(new SourceDownload.Result(2, 1, 0, false), first);
        assertEquals(2, games(source));
        assertEquals("/api/games/user/Tester?sort=dateAsc&opening=true", requests.get(0));
        assertEquals("OpenChessDB/1.2.3", agents.get(0), "the server is told the application, nothing about the user");

        // the server is asked for games from the newest one on, and what it repeats is not added twice
        page("/api/games/user/Tester", lichessGame("cccccccc", "12:30:00", "Standard", "1. d4 d5")
                + lichessGame("dddddddd", "13:00:00", "Standard", "1. c4 c5"));
        SourceDownload.Result second = download(source);
        assertEquals(new SourceDownload.Result(1, 0, 0, false), second);
        assertEquals(3, games(source));
        long since = java.time.LocalDateTime.of(2024, 5, 17, 12, 30).toEpochSecond(java.time.ZoneOffset.UTC) * 1000;
        long day = 24L * 60 * 60 * 1000;
        assertEquals("/api/games/user/Tester?sort=dateAsc&opening=true&since=" + (since - day), requests.get(1),
                "a day back, for games that were being played the last time");
        assertEquals("/api/games/user/Tester?sort=dateAsc&opening=true&perfType=correspondence&since=" + (since - 400 * day),
                requests.get(2), "and far back for correspondence games that ended since");

        try (ChessDatabase db = ChessDatabase.open(SourceList.database(source))) {
            assertEquals(1, db.find(GameFilter.all().position("rnbqkbnr/pp1ppppp/8/2p5/2P5/8/PP1PPPPP/RNBQKBNR w KQkq c6 0 2")).size());
        }
    }

    @Test
    void chessComGamesComeMonthByMonth() throws IOException {
        GameSource source = new GameSource(GameSource.Service.CHESS_COM, "Tester");
        String player = "/pub/player/tester/games/";
        page(player + "archives", "{\"archives\":[\"https://api.chess.com/pub/player/tester/games/2024/03\","
                + "\"https://api.chess.com/pub/player/tester/games/2024/04\"]}");
        page(player + "2024/03/pgn", chessComGame("1", null, "1. e4 e5") + chessComGame("2", "Bughouse", "1. e4 e5"));
        page(player + "2024/04/pgn", chessComGame("3", "Chess960", "1. e4 e5"));
        assertEquals(new SourceDownload.Result(2, 1, 0, false), download(source));
        assertEquals(List.of(player + "archives", player + "2024/03/pgn", player + "2024/04/pgn"), List.copyOf(requests));

        // next time only the last month and what came after it are asked for
        requests.clear();
        page(player + "archives", "{\"archives\":[\"https://api.chess.com/pub/player/tester/games/2024/03\","
                + "\"https://api.chess.com/pub/player/tester/games/2024/04\",\"https://api.chess.com/pub/player/tester/games/2024/05\"]}");
        page(player + "2024/04/pgn", chessComGame("3", "Chess960", "1. e4 e5") + chessComGame("4", null, "1. d4 d5"));
        page(player + "2024/05/pgn", chessComGame("5", null, "1. c4 c5"));
        assertEquals(new SourceDownload.Result(2, 0, 0, false), download(source));
        assertEquals(List.of(player + "archives", player + "2024/04/pgn", player + "2024/05/pgn"), List.copyOf(requests));
        assertEquals(4, games(source));
    }

    private static String leagueGame(String round, String white, String moves) {
        return "[Event \"Krajský přebor\"]\r\n[Site \"https://www.chess.cz\"]\r\n[Date \"2026.10.31\"]\r\n[Round \"" + round + "\"]\r\n"
                + "[White \"" + white + "\"]\r\n[Black \"Dvořák, Jiří\"]\r\n[Result \"1-0\"]\r\n\r\n" + moves + " 1-0\r\n\r\n";
    }

    /** The page of a tournament's games on chess-results.com: the form and the table of the rounds with games. */
    private static String gamesPage(int... gamesOfRounds) {
        StringBuilder sb = new StringBuilder("<html><form method=\"post\" action=\"./PartieSuche.aspx?lan=1&amp;tnr=1452291\">"
                + "<input type=\"hidden\" name=\"__VIEWSTATE\" id=\"__VIEWSTATE\" value=\"abc+/=\" />"
                + "<input type=\"submit\" name=\"ctl00$P1$cb_SuchenPartie\" value=\"Search\" />"
                + "<input type=\"submit\" name=\"ctl00$P1$cb_DownLoadPGN\" value=\"Download as PGN-File\" id=\"P1_cb_DownLoadPGN\" />"
                + "<input name=\"ctl00$P1$txt_rdbis\" type=\"text\" /><input name=\"ctl00$P1$txt_rdvon\" type=\"text\" />"
                + "<input name=\"ctl00$P1$txt_dbkey\" type=\"text\" value=\"1452291\" />"
                + "<select name=\"ctl00$P1$combo_ergebnis\"><option selected=\"selected\" value=\"-\">-</option><option value=\"1\">White wins</option></select>"
                + "<table><tr class=\"CRg1b\"><td class=\"CR\">dbkey</td><td class=\"CR\">Turniername</td><td class=\"CRc\">Rd</td><td class=\"CRc\">Partien</td></tr>");
        for (int round = 1; round <= gamesOfRounds.length; round++) {
            sb.append("<tr class=\"CRg2\"> <td class=\"CRc\">1452291</td><td class=\"CR\"><a href=\"partiesuche.aspx?lan=1&amp;art=4&amp;tnr=1452291&amp;rd=")
                    .append(round).append("\">Extraliga 2026/2027</a></td><td class=\"CRc\">").append(round)
                    .append("</td><td class=\"CRc\">").append(gamesOfRounds[round - 1]).append("</td></tr>\n");
        }
        return sb.append("</table></form></html>").toString();
    }

    @Test
    void tournamentOnChessResultsRoundByRound() throws IOException {
        assertEquals("1452291", ChessResults.number("https://s2.chess-results.com/tnr1452291.aspx?lan=4&SNode=S0"));
        assertEquals("1452291", ChessResults.number("https://chess-results.com/PartieSuche.aspx?lan=1&id=50023&tnr=1452291&art=3"));
        assertEquals("1452291", ChessResults.number(" 1452291 "));
        assertTrue(GameSource.isValid(GameSource.Service.CHESS_RESULTS, "1452291"));
        assertFalse(GameSource.isValid(GameSource.Service.CHESS_RESULTS, "extraliga"));

        GameSource source = new GameSource(GameSource.Service.CHESS_RESULTS, "1452291", "");
        page("/tnr1452291.aspx", "<html><h2>Slovensk&#225; &#353;achov&#225; extraliga 2026/2027 </h2><h2>Ranking crosstable</h2></html>");
        page("/PartieSuche.aspx", gamesPage(2));
        files.put("/PartieSuche.aspx?round=1", (leagueGame("1.1", "Šťastný, Petr", "1. e4 e5 2. Nf3 Nc6") + leagueGame("1.2", "Novák, Jan", "1. d4 d5"))
                .getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(SourceList.directory());
        try (ChessDatabase db = ChessDatabase.create(SourceList.database(source))) {
            SourceDownload download = new SourceDownload(source, db, "1.2.3", QUIET);
            assertEquals(new SourceDownload.Result(2, 0, 0, false), download.run());
            assertEquals("Slovenská šachová extraliga 2026/2027", download.title());
        }
        assertEquals(1, forms.size());
        String sent = forms.get(0);
        assertTrue(sent.contains("__VIEWSTATE=abc%2B%2F%3D"), "the hidden fields of the page go back as they came: " + sent);
        assertTrue(sent.contains("ctl00%24P1%24cb_DownLoadPGN=Download+as+PGN-File"), "the button, with its text");
        assertFalse(sent.contains("cb_SuchenPartie"), "and no other button");
        assertTrue(sent.contains("ctl00%24P1%24txt_rdvon=1") && sent.contains("ctl00%24P1%24txt_rdbis=1"), "one round");
        assertTrue(sent.contains("ctl00%24P1%24combo_ergebnis=-") && sent.contains("ctl00%24P1%24txt_dbkey=1452291"));

        // nothing new: the rounds have as many games as they had, and no file is asked for
        assertEquals(new SourceDownload.Result(0, 0, 0, false), download(source));
        assertEquals(1, forms.size());

        // the second round was played: only that one is asked for
        page("/PartieSuche.aspx", gamesPage(2, 1));
        files.put("/PartieSuche.aspx?round=2", leagueGame("2.1", "Novák, Jan", "1. c4 e5").getBytes(StandardCharsets.UTF_8));
        assertEquals(new SourceDownload.Result(1, 0, 0, false), download(source));
        assertEquals(2, forms.size());
        assertTrue(forms.get(1).contains("ctl00%24P1%24txt_rdvon=2"));

        // a game of the first round was added later: the round comes again, and only the new game is kept
        page("/PartieSuche.aspx", gamesPage(3, 1));
        files.put("/PartieSuche.aspx?round=1", (leagueGame("1.1", "Šťastný, Petr", "1. e4 e5 2. Nf3 Nc6") + leagueGame("1.2", "Novák, Jan", "1. d4 d5")
                + leagueGame("1.3", "Malý, Karel", "1. Nf3 d5")).getBytes(StandardCharsets.UTF_8));
        assertEquals(new SourceDownload.Result(1, 0, 0, false), download(source));
        assertEquals(4, games(source));

        // a file short of the games the page lists: what came is kept, and the round is asked for again
        page("/PartieSuche.aspx", gamesPage(3, 1, 2));
        files.put("/PartieSuche.aspx?round=3", leagueGame("3.1", "Novák, Jan", "1. b3 e5").getBytes(StandardCharsets.UTF_8));
        assertEquals(new SourceDownload.Result(1, 0, 0, false), download(source));
        int asked = forms.size();
        assertEquals(new SourceDownload.Result(0, 0, 0, false), download(source));
        assertEquals(asked + 1, forms.size(), "the third round again, and only that one");
        assertFalse(GameSource.isValid(GameSource.Service.CHESS_RESULTS, ChessResults.number("https://chess-results.com/tnr12345678901.aspx")),
                "too long a number is not cut to another tournament's");
    }

    @Test
    void tournamentOnChessResultsWithoutGamesOrNotThereAtAll() throws IOException {
        // its games were not published: nothing comes, and that is no error
        GameSource quiet = new GameSource(GameSource.Service.CHESS_RESULTS, "700000", "");
        page("/tnr700000.aspx", "<html><h2>Club championship</h2></html>");
        page("/PartieSuche.aspx", "<html><form><input type=\"submit\" name=\"ctl00$P1$cb_DownLoadPGN\" value=\"Download as PGN-File\" /></form></html>");
        assertEquals(new SourceDownload.Result(0, 0, 0, false), download(quiet));
        assertTrue(forms.isEmpty());

        // a page of games that is not what it used to be is an error, not a tournament without games
        page("/PartieSuche.aspx", "<html><p>Something else</p></html>");
        assertThrows(IOException.class, () -> download(quiet));
        page("/PartieSuche.aspx", "<html><form><input type=submit name=ctl00$P1$cb_DownLoadPGN value=Download /></form></html>");
        assertEquals(new SourceDownload.Result(0, 0, 0, false), download(quiet), "attributes without quotes are read too");

        // a number no tournament has: a page without a name and without games
        GameSource none = new GameSource(GameSource.Service.CHESS_RESULTS, "999999999", "");
        page("/tnr999999999.aspx", "<html><p>The tournament was not found</p></html>");
        assertThrows(SourceDownload.UnknownPlayerException.class, () -> download(none));
    }

    @Test
    void competitionFilesByRoundAndAsOneGrowingFile() throws IOException {
        GameSource source = new GameSource(GameSource.Service.CHESS_CZ, "3458", "");
        Charset windows = Charset.forName("windows-1250");
        String round1 = leagueGame("1.1", "Šťastný, Petr", "1. e4 e5 2. Nf3 Nc6") + leagueGame("1.2", "Novák, Jan", "1. d4 d5");
        page("/soutez/3458/", "<html><h1>Krajský přebor I.třídy</h1><h3>Soubory:</h3>"
                + "<a href=\"/files/3458/kp1.pdf\">kp1.pdf</a><a href=\"/files/3458/kolo 1.PGN\" download>kolo 1.PGN</a></html>");
        files.put("/files/3458/kolo 1.PGN", round1.getBytes(windows));
        SourceDownload.Result first = download(source);
        assertEquals(new SourceDownload.Result(2, 0, 0, false), first);
        try (ChessDatabase db = ChessDatabase.open(SourceList.database(source))) {
            assertEquals(1, db.find(GameFilter.all().white("Šťastný")).size(), "the file is in the Windows encoding of Czech");
        }

        // nothing changed: the file is not read again
        requests.clear();
        assertEquals(new SourceDownload.Result(0, 0, 0, false), download(source));
        assertEquals(2, requests.size());
        assertEquals("/files/3458/kolo%201.PGN", requests.get(1));

        // then the leader attaches one file with everything so far - the first round in it written down a little differently
        String all = leagueGame("1.1", "Šťastný, Petr", "1. e4 {best by test} e5 2. Nf3\r\nNc6") + leagueGame("1.2", "Novák, Jan", "1.d4 d5")
                + leagueGame("2.1", "Šťastný, Petr", "1. c4 c5");
        page("/soutez/3458/", "<html><h1>Krajský přebor I.třídy</h1>"
                + "<a href=\"/files/3458/smazáno.pgn\">a file that is gone does not stop the others</a>"
                + "<a href=\"/files/3458/kolo 1.PGN\">kolo 1.PGN</a><a href=\"/files/3458/vše [2].pgn\">vše [2].pgn</a></html>");
        files.put("/files/3458/vše [2].pgn", all.getBytes(StandardCharsets.UTF_8));
        assertEquals(new SourceDownload.Result(1, 0, 0, false), download(source));
        assertEquals(3, games(source));

        assertThrows(SourceDownload.UnknownPlayerException.class,
                () -> download(new GameSource(GameSource.Service.CHESS_CZ, "999999", "")));
    }

    @Test
    void pagesOfChessCzAreRead() {
        ChessCz.Overview overview = ChessCz.parseOverview("<a href=\"https://www.chess.cz/soutez/3379/\">šachy.cz Extraliga</a>"
                + "<a href=\"https://www.chess.cz/soutez/3382/\">2. liga &#039;A&#039;</a>"
                + "<a href=\"https://www.chess.cz/souteze/kraj-22/rocnik-2026/\">JmŠS</a>"
                + "<a href=\"https://www.chess.cz/souteze/kraj-13/rocnik-2026/\">JŠS</a>"
                + "<a href=\"/soutez/3379/\">Tabulka, výsledky, &#8230;</a><a href=\"https://www.chess.cz/souteze/\">Soutěže</a>");
        assertEquals("2026", overview.season());
        assertEquals(List.of(new ChessCz.Competition("3379", "šachy.cz Extraliga"), new ChessCz.Competition("3382", "2. liga 'A'")),
                overview.national());
        assertEquals(List.of(new ChessCz.Region("22", "JmŠS"), new ChessCz.Region("13", "JŠS")), overview.regions());

        ChessCz.RegionPage region = ChessCz.parseRegion(
                "<option value=\"https://www.chess.cz/souteze/kraj-22/rocnik-2025/\">2025/2026</option>"
                + "<option value=\"https://www.chess.cz/souteze/kraj-22/rocnik-2026/\">2026/2027</option>"
                + "<h2 class=\"sr-only\">Primární navigace</h2><ul><li>Elo</li></ul>"
                + "<div class=\"region-table-title\"><h2>Krajský přebor I.třídy</h2>\n\t<a class=\"btn\"\n href=\"https://www.chess.cz/soutez/3458/\">Detail\n soutěže</a></div>"
                + "<h2>Krajská soutěž &amp; pohár</h2> <a href=\"https://www.chess.cz/soutez/3435/\">Detail</a>");
        assertEquals(List.of("2026", "2025"), region.seasons());
        assertEquals(List.of(new ChessCz.Competition("3458", "Krajský přebor I.třídy"), new ChessCz.Competition("3435", "Krajská soutěž & pohár")),
                region.competitions());
        assertEquals("2026/2027", ChessCz.seasonName("2026"));
        // a league of the federation names its other years on its own page
        assertEquals(List.of(new ChessCz.Season("2026", "3381"), new ChessCz.Season("2025", "3244"), new ChessCz.Season("2005", "201")),
                ChessCz.parseSeasons("<a href=\"/soutez/3379/\">Tabulka, výsledky, &#8230;</a>"
                        + "<a href=\"/soutez/3243/\">Extraliga 2025/2026</a><h3>Sezóny</h3>"
                        + "<a href=\"https://www.chess.cz/soutez/201/\"\r\n   class=\"label label-warning\">\r\n\tRočník 2005/2006\t\t</a>"
                        + "<a href=\"https://www.chess.cz/soutez/3244/\" class=\"label label-warning\"> Ročník 2025/2026 </a>"
                        + "<a href=\"https://www.chess.cz/soutez/3381/\" class=\"label label-success\"> Ročník 2026/2027 </a>"
                        + "<a href=\"https://www.chess.cz/soutez/druzstvo/3381/214454/\">Tým 2025/2026</a>"
                        + "<h3>Novinky</h3><a href=\"/soutez/3110/\">Extraliga 2024/2025</a>"));
        assertEquals(List.of(), ChessCz.parseSeasons("<a href=\"/soutez/3243/\">Extraliga 2025/2026</a>"));
        assertEquals("/a%20b/%C5%A1%5B1%5D.pgn?x=1%20", ChessCz.encoded("/a b/š[1].pgn?x=1%20"));
        assertEquals(List.of("https://db2.chess.cz/Uploads/Files/3379/Extr%201.PGN"), ChessCz.pgnFiles(
                "<a href=\"https://db2.chess.cz/Uploads/Files/3379/x.pdf\">x.pdf</a><a href=\"https://db2.chess.cz/Uploads/Files/3379/Extr 1.PGN\">g</a>"
                + "<a href=\"javascript:void(0).pgn\">no</a>", "https://www.chess.cz/soutez/3379/"));
    }

    public static final String SICILIAN = "{\"white\":10,\"draws\":20,\"black\":10,\"moves\":["
            + "{\"uci\":\"g1f3\",\"san\":\"Nf3\",\"averageRating\":2389,\"white\":8,\"draws\":16,\"black\":6,\"game\":null,"
            + "\"opening\":{\"eco\":\"B27\",\"name\":\"Sicilian Defense\"}},"
            + "{\"uci\":\"b1c3\",\"san\":\"Nc3\",\"averageRating\":2368,\"white\":2,\"draws\":4,\"black\":4,\"game\":null,\"opening\":null}],"
            + "\"topGames\":[{\"uci\":\"g1f3\",\"id\":\"dfYKaW8J\",\"winner\":null,\"black\":{\"name\":\"Nakamura, Hi\",\"rating\":2816},"
            + "\"white\":{\"name\":\"Carlsen, M.\",\"rating\":2839},\"year\":2025,\"month\":\"2025-10\"},"
            + "{\"uci\":\"b1c3\",\"id\":\"fdEBFvQj\",\"winner\":\"black\",\"black\":{\"name\":\"Dvo\\u0159\\u00e1k, J.\",\"rating\":2500},"
            + "\"white\":{\"name\":\"A \\\"quoted\\\" one\",\"rating\":2400},\"year\":1999}],"
            + "\"opening\":{\"eco\":\"B20\",\"name\":\"Sicilian Defense\"}}";

    @Test
    void openingExplorerIsAskedAndItsAnswerRead() throws IOException {
        page("/masters", SICILIAN);
        OpeningExplorer.Position p = OpeningExplorer.lookup("rnbqkbnr/pp1ppppp/8/2p5/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2", "1.2.3");
        assertEquals("/masters?moves=30&topGames=15&fen=rnbqkbnr%2Fpp1ppppp%2F8%2F2p5%2F4P3%2F8%2FPPPP1PPP%2FRNBQKBNR%20w%20KQkq%20-%200%202",
                requests.get(0));
        assertEquals(40, p.total());
        assertEquals("B20 Sicilian Defense", p.opening());
        assertEquals(List.of(new OpeningExplorer.Move("Nf3", 8, 16, 6, 2389), new OpeningExplorer.Move("Nc3", 2, 4, 4, 2368)), p.moves());
        assertEquals(30, p.moves().get(0).games());
        assertEquals(List.of(new OpeningExplorer.TopGame("dfYKaW8J", "Carlsen, M.", 2839, "Nakamura, Hi", 2816, "½-½", 2025),
                new OpeningExplorer.TopGame("fdEBFvQj", "A \"quoted\" one", 2400, "Dvořák, J.", 2500, "0-1", 1999)), p.games());

        page("/masters/pgn/dfYKaW8J", "[White \"Carlsen, M.\"]\n\n1. e4 c5 *\n");
        assertTrue(OpeningExplorer.pgn("dfYKaW8J", null).contains("1. e4 c5"));
        assertThrows(IOException.class, () -> OpeningExplorer.pgn("../x", null));

        busy.set(1);
        assertThrows(OpeningExplorer.BusyException.class, () -> OpeningExplorer.lookup("8/8/8/8/8/8/8/8 w - - 0 1", null));
        page("/masters", "{\"white\":0,\"draws\":0,\"black\":0,\"moves\":[],\"topGames\":[],\"opening\":null}");
        assertEquals(new OpeningExplorer.Position(0, 0, 0, "", List.of(), List.of()), OpeningExplorer.lookup("8/8/8/8/8/8/8/8 w - - 0 1", null));
        page("/masters", "<html>not json</html>");
        assertThrows(IOException.class, () -> OpeningExplorer.lookup("8/8/8/8/8/8/8/8 w - - 0 1", null));
        assertEquals(java.util.Arrays.asList(1.5, true, null, "a\tb"), Json.parse(" [1.5, true ,null,\"a\\tb\"] "));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("[".repeat(5000)), "nonsense, not a crash");
        assertThrows(IllegalArgumentException.class, () -> Json.parse("\"a\\xb\""));
    }

    /** What the tablebase answers for a king and pawn against a king and pawn, shortened and with two moves made up. */
    public static final String PAWN_ENDING = "{\"checkmate\":false,\"stalemate\":false,\"insufficient_material\":false,\"dtz\":1,"
            + "\"precise_dtz\":1,\"dtm\":17,\"dtw\":null,\"dtc\":null,\"category\":\"win\",\"moves\":["
            + "{\"uci\":\"h7h8q\",\"san\":\"h8=Q+\",\"zeroing\":true,\"checkmate\":false,\"stalemate\":false,\"dtz\":-2,\"dtm\":-16,"
            + "\"category\":\"loss\"},"
            + "{\"uci\":\"g7g8\",\"san\":\"Kg8\",\"zeroing\":false,\"checkmate\":false,\"stalemate\":false,\"dtz\":0,\"dtm\":0,"
            + "\"category\":\"draw\"},"
            + "{\"uci\":\"g7f6\",\"san\":\"Kf6\",\"zeroing\":false,\"checkmate\":false,\"stalemate\":false,\"dtz\":-120,\"dtm\":null,"
            + "\"category\":\"blessed-loss\"},"
            + "{\"uci\":\"g7h8\",\"san\":\"Kh8\",\"zeroing\":false,\"checkmate\":false,\"stalemate\":false,\"dtz\":3,\"dtm\":15,"
            + "\"category\":\"win\"}]}";

    @Test
    void tablebaseIsAskedAndItsAnswerRead() throws IOException {
        assertTrue(Tablebase.covers("4k3/6KP/8/8/8/8/7p/8 w - - 0 1"));
        assertFalse(Tablebase.covers("r3k3/8/8/8/8/8/8/4K2R w Kq - 0 1"), "nobody may castle in the tables");
        assertFalse(Tablebase.covers("4k3/pppp4/8/8/8/8/PPPP4/4K3 w - - 0 1"), "ten men");
        assertTrue(Tablebase.covers("8/8/4kp2/8/5P2/4K3/1R4PP/5r2 w - - 0 1"), "eight men with pawns that block each other");
        assertFalse(Tablebase.covers("8/5k2/8/3p4/4P3/1nR5/1r3K1P/8 w - - 0 1"), "eight men, no pawn in the way of another");
        assertFalse(Tablebase.covers("8/8/4k3/5P2/5p2/4K3/1R4PP/5r2 w - - 0 1"), "the pawns have passed each other");
        assertFalse(Tablebase.covers("8/8/4kp2/5n2/5P2/4K3/1R4PP/5r2 w - - 0 1"), "nine men");
        assertFalse(Tablebase.covers("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"));

        page("/standard", PAWN_ENDING);
        Tablebase.Position p = Tablebase.lookup("4k3/6KP/8/8/8/8/7p/8 w - - 0 1", "1.2.3");
        assertEquals("/standard?fen=4k3%2F6KP%2F8%2F8%2F8%2F8%2F7p%2F8%20w%20-%20-%200%201", requests.get(0));
        assertEquals(Tablebase.Outcome.WIN, p.outcome());
        assertEquals(9, p.mate(), "17 half-moves");
        assertEquals(1, p.dtz());
        // what a move leads to is told for the one who plays it
        assertEquals(List.of(new Tablebase.Move("h8=Q+", Tablebase.Outcome.WIN, 9, -2, true, false, false, null),
                new Tablebase.Move("Kg8", Tablebase.Outcome.DRAW, 0, 0, false, false, false, null),
                new Tablebase.Move("Kf6", Tablebase.Outcome.CURSED_WIN, 0, -120, false, false, false, null),
                new Tablebase.Move("Kh8", Tablebase.Outcome.LOSS, 8, 3, false, false, false, null)), p.moves());

        page("/standard", "{\"checkmate\":true,\"stalemate\":false,\"dtz\":0,\"dtm\":0,\"category\":\"loss\",\"moves\":[]}");
        Tablebase.Position mate = Tablebase.lookup("7k/6Q1/6K1/8/8/8/8/8 b - - 0 1", null);
        assertTrue(mate.checkmate());
        assertEquals(List.of(), mate.moves());
        // eight men: no distance to mate, but one to the next capture or promotion
        page("/standard", "{\"category\":\"maybe-win\",\"dtz\":null,\"dtm\":null,\"dtc\":10,\"moves\":[{\"san\":\"g4\","
                + "\"category\":\"maybe-loss\",\"dtz\":null,\"dtm\":null,\"dtc\":-9,\"zeroing\":true}]}");
        Tablebase.Position eight = Tablebase.lookup("8/8/4kp2/8/5P2/4K3/1R4PP/5r2 w - - 0 1", null);
        assertEquals(Tablebase.Outcome.MAYBE_WIN, eight.outcome());
        assertEquals(10, eight.dtc());
        assertEquals(new Tablebase.Move("g4", Tablebase.Outcome.MAYBE_WIN, 0, null, true, false, false, -9), eight.moves().get(0));
        page("/standard", "{\"category\":\"unknown\",\"dtz\":null,\"dtm\":null,\"moves\":[]}");
        assertEquals(new Tablebase.Position(Tablebase.Outcome.UNKNOWN, 0, null, false, false, List.of(), null),
                Tablebase.lookup("8/8/8/8/8/8/8/8 w - - 0 1", null));
        busy.set(1);
        assertThrows(OpeningExplorer.BusyException.class, () -> Tablebase.lookup("8/8/8/8/8/8/8/8 w - - 0 1", null));
        page("/standard", "{\"error\":\"nonsense\"}");
        assertThrows(IOException.class, () -> Tablebase.lookup("8/8/8/8/8/8/8/8 w - - 0 1", null));
    }

    /** What GitHub answers when asked for the latest release, shortened. */
    public static String release(String tag) {
        return "{\"url\":\"https://api.github.com/repos/masodj/openchessdb/releases/1\","
                + "\"html_url\":\"https://github.com/masodj/openchessdb/releases/tag/" + tag + "\",\"id\":1,"
                + "\"author\":{\"login\":\"github-actions[bot]\",\"html_url\":\"https://github.com/apps/github-actions\"},"
                + "\"tag_name\":\"" + tag + "\",\"draft\":false,\"prerelease\":false,\"assets\":[]}";
    }

    public static final String LATEST_RELEASE = "/repos/masodj/openchessdb/releases/latest";

    @Test
    void latestReleaseIsAskedForAndComparedWithThisVersion() throws IOException {
        page(LATEST_RELEASE, release("v1.10.0"));
        UpdateCheck.Release latest = UpdateCheck.latest("1.2.3");
        assertEquals(new UpdateCheck.Release("1.10.0", "https://github.com/masodj/openchessdb/releases/tag/v1.10.0"), latest);
        assertEquals("OpenChessDB/1.2.3", agents.get(0));
        assertTrue(UpdateCheck.isNewer("1.10.0", "1.9.9"), "numbers, not texts");
        assertTrue(UpdateCheck.isNewer("1.2.1", "1.2"));
        assertTrue(UpdateCheck.isNewer("2.0", "1.9.9"));
        assertTrue(UpdateCheck.isNewer("1.2.1", "1.2.0-SNAPSHOT"));
        assertTrue(UpdateCheck.isNewer("1.0.0", null), "a build that does not know its version");
        assertFalse(UpdateCheck.isNewer("1.2.1", "1.2.1"));
        assertFalse(UpdateCheck.isNewer("1.2", "1.2.0"));
        assertFalse(UpdateCheck.isNewer("1.2.1", "1.3.0"));

        // only a page among the releases is ever offered to be opened
        page(LATEST_RELEASE, release("v1.3.0").replace("https://github.com/masodj/openchessdb/releases/tag/v1.3.0", "https://evil.example/x"));
        assertEquals(new UpdateCheck.Release("1.3.0", "https://github.com/masodj/openchessdb/releases/latest"), UpdateCheck.latest(null));
        page(LATEST_RELEASE, release("nightly"));
        assertThrows(IOException.class, () -> UpdateCheck.latest(null));
        page(LATEST_RELEASE, "<html>");
        assertThrows(IOException.class, () -> UpdateCheck.latest(null));
        pages.remove(LATEST_RELEASE);
        assertThrows(IOException.class, () -> UpdateCheck.latest(null), "no release yet");
    }

    public int requestCount() {
        return requests.size();
    }

    @Test
    void unknownPlayerAndBusyServer() throws IOException {
        GameSource nobody = new GameSource(GameSource.Service.LICHESS, "nobody");
        assertThrows(SourceDownload.UnknownPlayerException.class, () -> download(nobody));

        GameSource source = new GameSource(GameSource.Service.LICHESS, "tester");
        page("/api/games/user/tester", lichessGame("aaaaaaaa", "10:00:00", "Standard", "1. e4 e5"));
        busy.set(1); // the first request is refused, the download waits and asks again
        assertEquals(new SourceDownload.Result(1, 0, 0, false), download(source));
    }

    @Test
    void anEmptiedDatabaseIsFilledFromTheStart() throws IOException {
        GameSource source = new GameSource(GameSource.Service.LICHESS, "tester");
        page("/api/games/user/tester", lichessGame("aaaaaaaa", "10:00:00", "Standard", "1. e4 e5"));
        download(source);
        SourceList.delete(source);
        assertFalse(Files.exists(SourceList.database(source)));
        requests.clear();
        assertEquals(1, download(source).added());
        assertEquals("/api/games/user/tester?sort=dateAsc&opening=true", requests.get(0));
    }

    private static byte[] issue(int number, String... games) throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bytes)) {
            zip.putNextEntry(new java.util.zip.ZipEntry("twic" + number + ".pgn"));
            zip.write(String.join("", games).getBytes(StandardCharsets.ISO_8859_1));
        }
        return bytes.toByteArray();
    }

    private static String masterGame(String white, String moves) {
        return "[Event \"Open\"]\r\n[Site \"Goa IND\"]\r\n[Date \"2025.11.18\"]\r\n[Round \"1\"]\r\n[White \"" + white
                + "\"]\r\n[Black \"Other,A\"]\r\n[Result \"1/2-1/2\"]\r\n\r\n" + moves + " 1/2-1/2\r\n\r\n";
    }

    @Test
    void theWeekInChessComesIssueByIssue() throws IOException {
        GameSource source = new GameSource(GameSource.Service.TWIC, "1002");
        page("/twic", "<a href=\"https://theweekinchess.com/zips/twic1003g.zip\">PGN</a><a href=\"/zips/twic1002g.zip\">PGN</a>"
                + "<a href=\"/zips/twic1001g.zip\">PGN</a>");
        files.put("/zips/twic1001g.zip", issue(1001, masterGame("Old,A", "1. e4 e5")));
        files.put("/zips/twic1002g.zip", issue(1002, masterGame("M\u00fcller,A", "1. e4 c5"), masterGame("First,B", "1. d4 d5")));
        files.put("/zips/twic1003g.zip", issue(1003, masterGame("Second,C", "1. c4 e5")));
        assertEquals(new SourceDownload.Result(3, 0, 0, false), download(source));
        try (ChessDatabase db = ChessDatabase.open(SourceList.database(source))) {
            assertEquals(1, db.find(GameFilter.all().white("M\u00fcller")).size(), "the file is in the western encoding");
        }

        // nothing new: only the list of issues is asked for
        requests.clear();
        assertEquals(new SourceDownload.Result(0, 0, 0, false), download(source));
        assertEquals(List.of("/twic"), requests);

        // a week later; an issue the site lost does not stop the next one
        page("/twic", "<a href=\"/zips/twic1005g.zip\">PGN</a>");
        files.put("/zips/twic1005g.zip", issue(1005, masterGame("Third,D", "1. Nf3 d5")));
        requests.clear();
        assertEquals(new SourceDownload.Result(1, 0, 0, false), download(source));
        assertEquals(List.of("/twic", "/zips/twic1004g.zip", "/zips/twic1005g.zip"), requests);
        assertEquals(4, games(source));

        // the latest issue is listed before its file is there: it is asked for again the next time
        page("/twic", "<a href=\"/zips/twic1006g.zip\">PGN</a>");
        assertEquals(new SourceDownload.Result(0, 0, 0, false), download(source));
        files.put("/zips/twic1006g.zip", issue(1006, masterGame("Late,E", "1. b3 e5")));
        assertEquals(new SourceDownload.Result(1, 0, 0, false), download(source));

        // no issue named: the latest ten
        GameSource latest = new GameSource(GameSource.Service.TWIC, "0");
        requests.clear();
        assertEquals(new SourceDownload.Result(6, 0, 0, false), download(latest), "issues 997 to 1006, five of them there");
        assertEquals(1 + SourceDownload.RECENT_ISSUES, requests.size());
        assertEquals("/zips/twic997g.zip", requests.get(1));

        assertEquals("The Week in Chess", latest.toString());
        assertEquals("The Week in Chess 1002+", source.toString());
        assertEquals("twic-1002", source.fileName());
        assertFalse(GameSource.isValid(GameSource.Service.TWIC, "12"), "the site has no issue that old");
        assertFalse(GameSource.isValid(GameSource.Service.TWIC, "latest"));
        assertEquals(List.of(source, latest), SourceList.parse(SourceList.format(List.of(source, latest))));
    }

    private String address(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    private GameSource file(String path, String title) {
        return new GameSource(GameSource.Service.URL, address(path), title);
    }

    private static byte[] zipped(Map<String, byte[]> members) throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> m : members.entrySet()) {
                zip.putNextEntry(new java.util.zip.ZipEntry(m.getKey()));
                zip.write(m.getValue());
            }
        }
        return bytes.toByteArray();
    }

    @Test
    void aPgnFileAtAnAddressOfOnesOwn() throws IOException {
        GameSource source = new GameSource(GameSource.Service.URL, address("/club/games.pgn?year=2026"), "Our club", "windows-1250");
        String first = leagueGame("1.1", "Šťastný, Petr", "1. e4 e5 2. Nf3 Nc6");
        files.put("/club/games.pgn", first.getBytes(Charset.forName("windows-1250")));
        assertEquals(new SourceDownload.Result(1, 0, 0, false), download(source));
        try (ChessDatabase db = ChessDatabase.open(SourceList.database(source))) {
            assertEquals(1, db.find(GameFilter.all().white("Šťastný")).size(), "the file is in the Windows encoding of Czech");
        }
        // nothing changed: the server says so and nothing is read
        assertEquals(new SourceDownload.Result(0, 0, 0, false), download(source));
        // the file grew, and is UTF-8 with a mark in front now: only the new game is added
        files.put("/club/games.pgn", ("\ufeff" + first + leagueGame("1.2", "Novák, Jan", "1. d4 d5")).getBytes(StandardCharsets.UTF_8));
        assertEquals(new SourceDownload.Result(1, 0, 0, false), download(source));
        assertEquals(2, games(source));

        assertThrows(SourceDownload.UnknownPlayerException.class, () -> download(file("/club/none.pgn", "")));

        // studies: the same players, date and moves, another position to start from
        String study = "[Event \"Study\"]\n[White \"?\"]\n[Black \"?\"]\n[Result \"1-0\"]\n[SetUp \"1\"]\n[FEN \"%s\"]\n\n1. Qh7# 1-0\n\n";
        files.put("/club/studies.pgn", (study.formatted("6k1/8/6K1/8/8/8/8/7Q w - - 0 1") + study.formatted("5k2/8/5K2/8/8/8/8/7Q w - - 0 1")
                + study.formatted("6k1/8/6K1/8/8/8/8/7Q w - - 0 1")).getBytes(StandardCharsets.UTF_8));
        assertEquals(new SourceDownload.Result(2, 0, 0, false), download(file("/club/studies.pgn", "")));

        assertEquals("Our club", source.toString());
        assertEquals(address("/club/none.pgn"), file("/club/none.pgn", "").toString());
        assertTrue(source.fileName().matches("url-[0-9a-f]{16}"), source.fileName());
        GameSource unnamed = new GameSource(GameSource.Service.URL, address("/a.cbv"), "", "windows-1250");
        assertEquals(List.of(source, unnamed, file("/b.pgn", "")), SourceList.parse(SourceList.format(List.of(source, unnamed, file("/b.pgn", "")))));
        assertEquals("windows-1250", SourceList.parse(SourceList.format(List.of(unnamed))).get(0).charset().name());
        assertEquals("windows-1252", new GameSource(GameSource.Service.URL, address("/a.cbv"), "", "klingon").charset().name());
        assertEquals("", new GameSource(GameSource.Service.LICHESS, "someone", "", "windows-1250").encoding(), "only a file has an encoding");
        assertFalse(GameSource.isAddress("ftp://example.org/games.pgn"));
        assertFalse(GameSource.isAddress("file:///etc/passwd"));
        assertFalse(GameSource.isAddress("https://example.org/a b.pgn"));
        assertFalse(GameSource.isAddress("https:///games.pgn"));
        assertTrue(GameSource.isAddress("https://example.org/a%20b.pgn"));
    }

    @Test
    void chessBaseFilesAndZipsAtAnAddress() throws IOException {
        byte[] cbv;
        try (InputStream in = SourceDownloadTest.class.getResourceAsStream("sample.cbv")) {
            cbv = in.readAllBytes();
        }
        // the archive as it is: three games can be read, one cannot
        files.put("/db/league.cbv", cbv);
        GameSource archive = new GameSource(GameSource.Service.URL, address("/db/league.cbv"), "", "windows-1250");
        assertEquals(new SourceDownload.Result(3, 0, 1, false), download(archive));
        try (ChessDatabase db = ChessDatabase.open(SourceList.database(archive))) {
            assertEquals(2, db.find(GameFilter.all().player("Dvořák")).size(), "names in the Windows encoding of Czech");
            assertTrue(db.game(0).pgn().contains("Ruy Lopez"), "comments come along");
        }

        // the database itself: the address of its .cbh file, the other files beside it
        Path unpacked = Files.createDirectories(tmp.resolve("unpacked"));
        Path header = cz.openchessdb.db.cbh.CbvArchive.unpackDatabase(Files.write(tmp.resolve("a.cbv"), cbv), unpacked);
        try (java.util.stream.Stream<Path> all = Files.list(unpacked)) {
            for (Path f : all.toList()) {
                String name = f.getFileName().toString();
                files.put("/db/" + name.substring(0, name.length() - 3) + name.substring(name.length() - 3).toUpperCase(), Files.readAllBytes(f));
            }
        }
        String name = header.getFileName().toString();
        GameSource database = file("/db/" + name.substring(0, name.length() - 3) + "CBH", "");
        assertEquals(new SourceDownload.Result(3, 0, 1, false), download(database));
        files.remove("/db/" + name.substring(0, name.length() - 3) + "CBG");
        files.put("/db/" + name.substring(0, name.length() - 3) + "CBH", (new String(Files.readAllBytes(header), StandardCharsets.ISO_8859_1) + " ")
                .getBytes(StandardCharsets.ISO_8859_1));
        assertThrows(IOException.class, () -> download(database), "no moves without the .cbg file");

        // a zip with a PGN file, an archive in a folder and things that are no games
        Map<String, byte[]> members = new java.util.LinkedHashMap<>();
        members.put("readme.txt", "hello".getBytes(StandardCharsets.UTF_8));
        members.put("round 1.pgn", leagueGame("1.1", "Novák, Jan", "1. d4 d5").getBytes(StandardCharsets.UTF_8));
        members.put("old/../../league.cbv", cbv);
        files.put("/db/all.zip", zipped(members));
        GameSource zip = file("/db/all.zip", "");
        assertEquals(new SourceDownload.Result(4, 0, 1, false), download(zip));

        // a file longer than allowed is not taken
        long atMost = SourceDownload.fileAtMost;
        SourceDownload.fileAtMost = 100;
        try {
            files.put("/db/long.cbv", cbv);
            assertThrows(IOException.class, () -> download(file("/db/long.cbv", "")));
        } finally {
            SourceDownload.fileAtMost = atMost;
        }
    }

    @Test
    void sourcesAreKeptAsText() {
        List<GameSource> sources = List.of(new GameSource(GameSource.Service.LICHESS, "Some_One"),
                new GameSource(GameSource.Service.CHESS_COM, "other-1"));
        assertEquals(sources, SourceList.parse(SourceList.format(sources)));
        List<GameSource> league = List.of(new GameSource(GameSource.Service.CHESS_CZ, "3379", "šachy.cz Extraliga 2026/2027"),
                new GameSource(GameSource.Service.CHESS_CZ, "12", ""));
        assertEquals(league, SourceList.parse(SourceList.format(league)));
        assertEquals("Chess.cz: šachy.cz Extraliga 2026/2027", league.get(0).toString());
        assertEquals("Chess.cz: #12", league.get(1).toString());
        assertEquals("chesscz-3379", league.get(0).fileName());
        assertTrue(SourceList.parse("chesscz\tsomebody\n").isEmpty(), "a competition is a number");
        assertTrue(SourceList.parse("lichess\t../etc\nnonsense\n").isEmpty(), "what is no user name is not taken for one");
        assertEquals("lichess-some_one", sources.get(0).fileName());
        assertTrue(sources.get(0).sameAs(new GameSource(GameSource.Service.LICHESS, "some_one")));
        assertFalse(GameSource.isUserName("a b"));
        assertThrows(IllegalArgumentException.class, () -> new GameSource(GameSource.Service.LICHESS, "a/b"));
        assertNull(GameSource.Service.ofKey("fics"));
        assertEquals(Path.of("/home/u/.local/share/openchessdb/sources"),
                SourceList.defaultDirectory("Linux", "/home/u", null, null));
    }

    @Test
    void onlyChessTheDatabaseCanHoldIsStored() {
        for (String variant : new String[] {null, "", "Standard", "From Position", "Chess960", "Fischerandom"}) {
            assertTrue(SourceDownload.storable(variant), String.valueOf(variant));
        }
        for (String variant : new String[] {"Crazyhouse", "Three-check", "King of the Hill", "Atomic", "Bughouse", "Horde"}) {
            assertFalse(SourceDownload.storable(variant), variant);
        }
    }
}
