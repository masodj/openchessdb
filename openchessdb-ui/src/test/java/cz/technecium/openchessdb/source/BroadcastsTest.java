package cz.technecium.openchessdb.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The broadcasts of Lichess, asked of a server of the test's own. */
class BroadcastsTest {
    private static final String ROUND = "abcdEFG1";
    private HttpServer server;
    private String lichess;
    private int second;
    private final Map<String, String> pages = new ConcurrentHashMap<>();
    private final Map<String, Integer> refused = new ConcurrentHashMap<>();
    private final List<String> tokens = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            tokens.add(path + " " + exchange.getRequestHeaders().getFirst("Authorization") + " "
                    + exchange.getRequestHeaders().getFirst("User-Agent"));
            String page = pages.get(path);
            int status = refused.getOrDefault(path, page == null ? 404 : 200);
            byte[] body = (status == 200 ? page : "no").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        lichess = SourceDownload.lichess;
        second = BroadcastFollower.secondMillis;
        SourceDownload.lichess = "http://127.0.0.1:" + server.getAddress().getPort();
        BroadcastFollower.secondMillis = 10;
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        SourceDownload.lichess = lichess;
        BroadcastFollower.secondMillis = second;
    }

    static String game(String white, String black, String moves, String result) {
        return "[Event \"Open 2026\"]\n[Round \"3\"]\n[White \"" + white + "\"]\n[Black \"" + black + "\"]\n[Result \"" + result
                + "\"]\n\n" + moves + (moves.isEmpty() ? "" : " ") + result + "\n\n\n";
    }

    @Test
    void anAddressOfTheBrowserLeadsToARoundOrATournament() {
        assertEquals(new Broadcasts.Address(null, ROUND), Broadcasts.parse(" " + ROUND + " "));
        assertEquals(new Broadcasts.Address(null, ROUND),
                Broadcasts.parse("https://lichess.org/broadcast/open-2026/round-3/" + ROUND));
        assertEquals(new Broadcasts.Address(null, ROUND),
                Broadcasts.parse("https://lichess.org/broadcast/open-2026/round-3/" + ROUND + "/gameGAME#12"), "a game of the round");
        assertEquals(new Broadcasts.Address(null, ROUND), Broadcasts.parse("lichess.org/broadcast/-/-/" + ROUND + "?x=1"));
        assertEquals(new Broadcasts.Address("tourTOUR", null), Broadcasts.parse("https://lichess.org/broadcast/open-2026/tourTOUR"));
        assertEquals(new Broadcasts.Address(null, ROUND), Broadcasts.parse("https://lichess.org/api/broadcast/round/" + ROUND + ".pgn"));
        assertEquals(new Broadcasts.Address(null, ROUND),
                Broadcasts.parse("https://lichess.org/api/stream/broadcast/round/" + ROUND + ".pgn"));
        assertEquals(new Broadcasts.Address("tourTOUR", null), Broadcasts.parse("https://lichess.org/api/broadcast/tourTOUR.pgn"));
        for (String wrong : new String[] {null, "", "abc", "https://lichess.org/abcdEFG1", "https://lichess.org/broadcast/",
                "https://lichess.org/broadcast/open-2026/round-3/short", "https://lichess.org/broadcast/open-2026/not an id"}) {
            assertNull(Broadcasts.parse(wrong), String.valueOf(wrong));
        }
    }

    @Test
    void gamesThatComeLineByLineAreHandedOnOneByOne() {
        List<String> games = new ArrayList<>();
        Broadcasts.Splitter splitter = new Broadcasts.Splitter(games::add);
        String first = game("Carlsen, Magnus", "Nakamura, Hikaru", "1. e4 e5", "*");
        for (String line : first.split("\n", -1)) {
            splitter.line(line);
        }
        assertEquals(1, games.size(), "whole with the empty line after its moves: the next game may be long in coming");
        assertEquals("Carlsen, Magnus", Broadcasts.tags(games.get(0)).get("White"));
        assertTrue(games.get(0).contains("\n\n1. e4 e5 *"), games.get(0));
        // a game without a move yet, and two games with no empty line between them
        for (String line : ("[White \"A\"]\n[Black \"B\"]\n\n*\n[White \"C\"]\n[Black \"D\"]\n\n1. d4 { [%clk 1:30:00] } d5\n2. c4 1/2-1/2").split("\n")) {
            splitter.line(line);
        }
        assertEquals(2, games.size());
        splitter.end();
        assertEquals(3, games.size());
        assertEquals(List.of("A", "C"), List.of(Broadcasts.tags(games.get(1)).get("White"), Broadcasts.tags(games.get(2)).get("White")));
        assertTrue(games.get(2).contains("2. c4 1/2-1/2"), games.get(2));
        splitter.end();
        assertEquals(3, games.size(), "nothing is handed on twice");

        // the same game is known when it comes again: by its address at Lichess, or by who plays it
        assertEquals(Broadcasts.key(first), Broadcasts.key(game("Carlsen, Magnus", "Nakamura, Hikaru", "1. e4 e5 2. Nf3", "*")));
        assertFalse(Broadcasts.key(first).equals(Broadcasts.key(game("Nakamura, Hikaru", "Carlsen, Magnus", "1. e4", "*"))));
        assertEquals("https://lichess.org/broadcast/-/-/r/g", Broadcasts.key("[White \"A\"]\n[GameURL \"https://lichess.org/broadcast/-/-/r/g\"]\n\n*"));
    }

    @Test
    void theBroadcastsOfLichessAreListedWithTheirRounds() throws IOException {
        pages.put("/api/broadcast", "{\"tour\":{\"id\":\"tourSOON\",\"name\":\"Coming\"},\"rounds\":["
                + "{\"id\":\"roundS01\",\"name\":\"Round 1\",\"startsAt\":1700300000000}]}\n"
                + "{\"tour\":{\"id\":\"tourTOUR\",\"name\":\"Open 2026\",\"slug\":\"open-2026\"},\"rounds\":["
                + "{\"id\":\"round001\",\"name\":\"Round 1\",\"finishedAt\":1700000000000},"
                + "{\"id\":\"round002\",\"name\":\"Round 2\",\"ongoing\":true,\"startsAt\":1700100000000},"
                + "{\"id\":\"round003\",\"name\":\"Round 3\",\"startsAt\":1700200000000}]}\n"
                + "{\"tour\":{\"id\":\"tourOLD1\",\"name\":\"Masters\"},\"rounds\":["
                + "{\"id\":\"roundA01\",\"name\":\"Round 1\",\"finishedAt\":1600000000000},"
                + "{\"id\":\"roundA02\",\"name\":\"Round 2\",\"finishedAt\":1600100000000}],\"defaultRoundId\":\"roundA01\"}\n"
                + "{\"tour\":{\"id\":\"tourNONE\",\"name\":\"No rounds yet\"},\"rounds\":[]}\n"
                + "{\"tour\":{\"id\":\"tourLIVE\",\"name\":\"Blitz\"},\"rounds\":[{\"id\":\"roundL01\",\"name\":\"Round 1\",\"ongoing\":true}]}\n\n");
        List<Broadcasts.Broadcast> list = Broadcasts.list("1.2.3");
        assertEquals(List.of("Open 2026", "Blitz", "Coming", "Masters"), list.stream().map(Broadcasts.Broadcast::name).toList(),
                "what is being played right now comes first, the rest as Lichess has it");
        list = List.of(list.get(0), list.get(3));
        assertTrue(list.get(0).live());
        assertEquals("round002", list.get(0).round().id(), "the round that is being played");
        assertFalse(list.get(1).live());
        assertEquals("roundA01", list.get(1).round().id(), "the one Lichess names");
        assertTrue(list.get(1).rounds().get(1).finished());
        assertEquals("Open 2026 – Round 2", Broadcasts.name(list.get(0).name(), list.get(0).round().name()));
        assertEquals(List.of("/api/broadcast null OpenChessDB/1.2.3"), tokens, "the list is open to everybody: no token goes with it");

        // a tournament by its id, and the name of a round, are asked for with the token
        pages.put("/api/broadcast/tourOLD1", "{\"tour\":{\"id\":\"tourOLD1\",\"name\":\"Masters\"},\"rounds\":["
                + "{\"id\":\"roundA01\",\"name\":\"Round 1\",\"finishedAt\":1600000000000},"
                + "{\"id\":\"roundA02\",\"name\":\"Round 2\",\"finishedAt\":1600100000000}]}");
        assertEquals("roundA02", Broadcasts.tournament("tourOLD1", "tok", null).round().id(), "none is played: the last one");
        pages.put("/api/broadcast/-/-/roundA02", "{\"round\":{\"id\":\"roundA02\",\"name\":\"Round 2\"},\"tour\":{\"name\":\"Masters\"},\"games\":[]}");
        assertEquals("Masters – Round 2", Broadcasts.roundName("roundA02", "tok", null));
        assertEquals("/api/broadcast/-/-/roundA02 Bearer tok OpenChessDB", tokens.get(tokens.size() - 1));
        assertThrows(Broadcasts.MissingException.class, () -> Broadcasts.tournament("tourGONE", "tok", null));
    }

    @Test
    void aRoundIsReadWithTheTokenAndWhatLichessRefusesIsTold() throws IOException {
        String path = "/api/stream/broadcast/round/" + ROUND + ".pgn";
        pages.put(path, game("Carlsen, Magnus", "Nakamura, Hikaru", "1. e4 e5", "*") + game("Caruana, Fabiano", "So, Wesley", "1. d4 d5", "1/2-1/2"));
        List<String> games = new ArrayList<>();
        Broadcasts.follow(ROUND, " tok ", "1.2.3", games::add);
        assertEquals(List.of("Carlsen, Magnus", "Caruana, Fabiano"), games.stream().map(g -> Broadcasts.tags(g).get("White")).toList());
        assertEquals(List.of(path + " Bearer tok OpenChessDB/1.2.3"), tokens);

        refused.put(path, 401);
        assertThrows(Broadcasts.TokenException.class, () -> Broadcasts.follow(ROUND, "", null, games::add));
        refused.put(path, 429);
        assertThrows(OpeningExplorer.BusyException.class, () -> Broadcasts.follow(ROUND, "tok", null, games::add));
        assertThrows(Broadcasts.MissingException.class, () -> Broadcasts.follow("otherRND", "tok", null, games::add));
        assertThrows(Broadcasts.MissingException.class, () -> Broadcasts.follow("not an id", "tok", null, games::add));
        assertEquals(2, games.size());
    }

    @Test
    void aRoundIsFollowedUntilAllItsGamesAreOver() throws Exception {
        String path = "/api/stream/broadcast/round/" + ROUND + ".pgn";
        pages.put(path, game("Carlsen, Magnus", "Nakamura, Hikaru", "1. e4 e5", "*") + game("Caruana, Fabiano", "So, Wesley", "1. d4 d5", "1/2-1/2"));
        String info = "/api/broadcast/-/-/" + ROUND;
        pages.put(info, "{\"round\":{\"id\":\"" + ROUND + "\",\"ongoing\":true}}");
        List<String> told = new CopyOnWriteArrayList<>();
        BroadcastFollower follower = new BroadcastFollower(ROUND, "tok", null, new BroadcastFollower.Listener() {
            @Override
            public void game(String pgn) {
                told.add(Broadcasts.tags(pgn).get("White") + " " + pgn.strip().replaceAll("(?s).*\n", ""));
            }

            @Override
            public void waiting(int seconds, IOException why) {
                told.add("waiting " + seconds + " " + (why == null ? "" : why.getMessage()));
            }

            @Override
            public void stopped(IOException why) {
                told.add("stopped " + (why == null ? "" : why.getClass().getSimpleName()));
            }
        });
        follower.start();
        await(() -> told.size() >= 3);
        assertEquals(List.of("Carlsen, Magnus 1. e4 e5 *", "Caruana, Fabiano 1. d4 d5 1/2-1/2", "waiting 15 "), told.subList(0, 3),
                "the answer ended while a game is played: asked again");
        assertFalse(follower.allOver());
        // the game goes on, and ends - but Lichess does not call the round finished: another game may come
        assertFalse(Broadcasts.finished(ROUND, "tok", null));
        pages.put(path, game("Carlsen, Magnus", "Nakamura, Hikaru", "1. e4 e5 2. Nf3", "1-0") + game("Caruana, Fabiano", "So, Wesley", "1. d4 d5", "1/2-1/2"));
        await(() -> told.stream().filter("Carlsen, Magnus 1. e4 e5 2. Nf3 1-0"::equals).count() >= 3);
        assertTrue(follower.allOver());
        assertFalse(told.contains("stopped "), "followed still");
        pages.put(info, "{\"round\":{\"id\":\"" + ROUND + "\",\"finishedAt\":1797196540382,\"finished\":true}}");
        assertTrue(Broadcasts.finished(ROUND, "tok", null));
        await(() -> told.contains("stopped "));
        assertTrue(told.contains("Carlsen, Magnus 1. e4 e5 2. Nf3 1-0"), told.toString());
        assertTrue(follower.allOver());
        assertEquals("stopped ", told.get(told.size() - 1));

        // a token Lichess does not take ends it at once
        told.clear();
        refused.put(path, 403);
        new BroadcastFollower(ROUND, "bad", null, new BroadcastFollower.Listener() {
            @Override
            public void game(String pgn) {
                told.add("game");
            }

            @Override
            public void waiting(int seconds, IOException why) {
                told.add("waiting");
            }

            @Override
            public void stopped(IOException why) {
                told.add("stopped " + why.getClass().getSimpleName());
            }
        }).start();
        await(() -> !told.isEmpty());
        assertEquals(List.of("stopped TokenException"), told);
    }

    private static void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long end = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            assertTrue(System.currentTimeMillis() < end, "timed out");
            Thread.sleep(10);
        }
    }

    @Test
    void theEmptyChapterOfARoundIsNoGame() {
        String chapter = "[Event \"Round 5: Chapter 1\"]\n[Site \"https://lichess.org/broadcast/open/round-5/ICt9IAgr/sNVsTOo1\"]\n"
                + "[Result \"*\"]\n[Variant \"Standard\"]\n[ECO \"?\"]\n\n *\n";
        assertTrue(Broadcasts.placeholder(chapter));
        assertTrue(Broadcasts.placeholder("[White \"?\"]\n[Black \"?\"]\n[Result \"*\"]\n\n*\n"));
        assertFalse(Broadcasts.placeholder("[White \"Carlsen, Magnus\"]\n[Black \"So, Wesley\"]\n[Result \"*\"]\n\n *\n"),
                "a game that has not begun has its players");
        assertFalse(Broadcasts.placeholder("[Event \"Analysis\"]\n[Result \"*\"]\n\n1. e4 e5 *\n"), "and moves are a game, whoever plays them");
        // as Lichess sends it: the chapter, two empty lines, the first game
        List<String> games = new java.util.ArrayList<>();
        Broadcasts.Splitter splitter = new Broadcasts.Splitter(games::add);
        (chapter + "\n\n[White \"A\"]\n[Black \"B\"]\n\n1. e4 *\n\n\n").lines().forEach(splitter::line);
        splitter.end();
        assertEquals(2, games.size());
        assertTrue(Broadcasts.placeholder(games.get(0)));
        assertFalse(Broadcasts.placeholder(games.get(1)));
    }
}
