package cz.openchessdb.cloud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The service of the lessons as a whole, talked to over real connections the way the application
 * and a browser do. What each of its layers does by itself is tested in the package of the layer.
 */
class LessonServerTest {
    private LessonServer server;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void start() throws Exception {
        server = new LessonServer("127.0.0.1", 0);
    }

    @AfterEach
    void stop() throws Exception {
        server.close();
    }

    /** A client: what the service sent it waits in a queue. */
    private final class Client implements WebSocket.Listener {
        final BlockingQueue<String> got = new LinkedBlockingQueue<>();
        /** Who is who, as it was said last; kept apart from the rest, which the tests read in its order. */
        final BlockingQueue<String> seats = new LinkedBlockingQueue<>();
        private final StringBuilder part = new StringBuilder();
        final WebSocket socket;

        Client() throws Exception {
            socket = http.newWebSocketBuilder().buildAsync(URI.create("ws://127.0.0.1:" + server.port() + "/ws"), this).get(10, TimeUnit.SECONDS);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            part.append(data);
            if (last) {
                (part.toString().startsWith("seats ") ? seats : got).add(part.toString());
                part.setLength(0);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            got.add("<closed>");
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            got.add("<closed>");
        }

        void say(String message) throws Exception {
            socket.sendText(message, true).get(10, TimeUnit.SECONDS);
        }

        String next() throws Exception {
            String message = got.poll(10, TimeUnit.SECONDS);
            assertTrue(message != null, "the service answers");
            return message;
        }

        /** Waits for the seats to be said so. */
        void seats(String wanted) throws Exception {
            String last = null;
            for (String said = seats.poll(10, TimeUnit.SECONDS); said != null; said = seats.poll(10, TimeUnit.SECONDS)) {
                last = said;
                if (said.equals(wanted)) {
                    return;
                }
            }
            assertEquals(wanted, last);
        }

        void nothing() throws Exception {
            assertNull(got.poll(300, TimeUnit.MILLISECONDS));
        }
    }

    @Test
    void aTrainerLeadsALessonThatOthersJoinByItsCode() throws Exception {
        Client trainer = new Client();
        trainer.say("create Anna\tNov\u00e1kov\u00e1 ");
        String[] created = trainer.next().split(" ");
        assertEquals("created", created[0]);
        String code = created[1], key = created[2], room = created[3];
        assertTrue(code.matches("[A-Z2-9]{6}") && key.length() >= 20 && room.startsWith("OpenChessDB-"), String.join(" ", created));
        assertEquals("people *Anna Nov\u00e1kov\u00e1", trainer.next(), "a name is one line");
        assertEquals(1, server.lessons());

        trainer.say("state {\"fen\":\"start\"}");
        // one who comes later gets the board as it is, and everybody hears who is there
        Client first = new Client();
        first.say("join " + code.toLowerCase() + " Petr");
        assertEquals("joined " + code + " " + room, first.next());
        assertTrue(first.next().matches("pass [A-Z0-9]{24}"), "what to come back with");
        assertEquals("state {\"fen\":\"start\"}", first.next());
        assertEquals("people *Anna Nov\u00e1kov\u00e1\tPetr", first.next());
        assertEquals("people *Anna Nov\u00e1kov\u00e1\tPetr", trainer.next());

        // what the trainer does reaches the others, not the trainer
        trainer.say("state {\"fen\":\"after e4\"}");
        assertEquals("state {\"fen\":\"after e4\"}", first.next());
        trainer.nothing();
        // a long state too: a game with its variations and comments
        String game = "x".repeat(100_000);
        trainer.say("state " + game);
        assertEquals("state " + game, first.next());
        // only the trainer moves the board
        first.say("state mine");
        assertEquals("error nottrainer", first.next());

        // the talk goes to everybody, in one order
        first.say("chat   Dobr\u00fd den\n  ");
        assertEquals("chat Petr\tDobr\u00fd den", first.next());
        assertEquals("chat Petr\tDobr\u00fd den", trainer.next());
        first.say("chat    ");
        first.nothing();

        // a code that is none, and a second lesson that is another one
        Client lost = new Client();
        lost.say("join XXXXXX Eva");
        assertEquals("error nolesson", lost.next());
        lost.say("create Eva");
        String other = lost.next().split(" ")[1];
        assertNotEquals(code, other);
        assertEquals("people *Eva", lost.next());
        assertEquals(2, server.lessons());
        lost.say("nonsense");
        assertEquals("error unknown", lost.next());

        // one who leaves is no longer among the people
        Client second = new Client();
        second.say("join " + code + " *Jana");
        assertEquals("joined " + code + " " + room, second.next());
        assertTrue(second.next().startsWith("pass "));
        assertTrue(second.next().startsWith("state "));
        assertEquals("people *Anna Nov\u00e1kov\u00e1\tPetr\tJana", second.next(), "nobody but the trainer has the star");
        trainer.next();
        first.next();
        // a hand goes up; the trainer gives the word, and only who has it moves on the trainer's board
        trainer.seats("seats 1 1:t 2:- 3:-");
        second.say("move e2e4");
        assertEquals("error noword", second.next());
        second.say("hand on");
        trainer.seats("seats 1 1:t 2:- 3:h");
        second.seats("seats 3 1:t 2:- 3:h");
        first.say("word 3");
        assertEquals("error nottrainer", first.next());
        trainer.say("word 3");
        second.seats("seats 3 1:t 2:- 3:w");
        second.say("move 0,1 e7e5");
        assertEquals("move 3 0,1 e7e5", trainer.next());
        first.nothing();
        trainer.say("word 0");
        second.seats("seats 3 1:t 2:- 3:-");
        second.say("move 0,1 e7e5");
        assertEquals("error noword", second.next());
        // the trainer asks everybody for a move: each answers alone, and only the trainer learns what
        first.say("answer 0 e7e5");
        assertEquals("error noquestion", first.next());
        first.say("ask on");
        assertEquals("error nottrainer", first.next());
        trainer.say("ask on");
        assertEquals("asking on", trainer.next());
        assertEquals("asking on", first.next());
        assertEquals("asking on", second.next());
        first.say("answer 0 e7e5");
        assertEquals("answer 2 0 e7e5", trainer.next());
        second.seats("seats 3 1:t 2:a 3:-");
        second.say("answer 0 c7c5");
        assertEquals("answer 3 0 c7c5", trainer.next());
        second.say("answer 0 c7c6");
        assertEquals("answer 3 0 c7c6", trainer.next(), "an answer can be changed");
        first.nothing();
        // one who comes during a question is asked too
        Client late = new Client();
        late.say("join " + code + " Ota");
        assertEquals("joined " + code + " " + room, late.next());
        assertTrue(late.next().startsWith("pass "));
        assertTrue(late.next().startsWith("state "));
        assertEquals("asking on", late.next());
        late.next();
        trainer.next();
        first.next();
        second.next();
        trainer.say("ask off");
        assertEquals("asking off", late.next());
        assertEquals("asking off", trainer.next());
        assertEquals("asking off", first.next());
        assertEquals("asking off", second.next());
        late.seats("seats 4 1:t 2:- 3:- 4:-");

        // the trainer sends somebody away, and locks the lesson: nobody joins it then
        first.say("kick 4");
        assertEquals("error nottrainer", first.next());
        trainer.say("kick 4");
        assertEquals("error kicked", late.next());
        assertEquals("<closed>", late.next());
        assertEquals("people *Anna Nov\u00e1kov\u00e1\tPetr\tJana", trainer.next());
        first.next();
        second.next();
        trainer.say("lock on");
        assertEquals("locked on", trainer.next());
        Client out = new Client();
        out.say("join " + code + " Ota");
        assertEquals("error locked", out.next());
        trainer.say("lock off");
        assertEquals("locked off", trainer.next());
        out.say("join " + code + " Ota");
        assertEquals("joined " + code + " " + room, out.next());
        out.socket.sendClose(WebSocket.NORMAL_CLOSURE, "").get(10, TimeUnit.SECONDS);
        assertEquals("people *Anna Nov\u00e1kov\u00e1\tPetr\tJana\tOta", trainer.next());
        assertEquals("people *Anna Nov\u00e1kov\u00e1\tPetr\tJana", trainer.next());
        first.next();
        first.next();
        second.next();
        second.next();

        // the word goes with the one who leaves
        trainer.say("word 3");
        first.seats("seats 2 1:t 2:- 3:w");

        second.socket.sendClose(WebSocket.NORMAL_CLOSURE, "").get(10, TimeUnit.SECONDS);
        assertEquals("people *Anna Nov\u00e1kov\u00e1\tPetr", trainer.next());
        assertEquals("people *Anna Nov\u00e1kov\u00e1\tPetr", first.next());
        first.seats("seats 2 1:t 2:-");

        // the trainer's connection breaks: the lesson waits, and the key takes it up again
        trainer.socket.abort();
        assertEquals("people Petr", first.next());
        Client back = new Client();
        back.say("resume " + code + " wrong Anna");
        assertEquals("error nolesson", back.next());
        back.say("resume " + code + " " + key + " Anna");
        assertEquals("created " + code + " " + key + " " + room, back.next());
        assertEquals("people *Anna\tPetr", back.next());
        assertEquals("people *Anna\tPetr", first.next());

        // and when the trainer ends it, it is over for everybody
        back.say("end");
        assertEquals("ended", first.next());
        assertEquals("ended", back.next());
        assertEquals("<closed>", first.next());
        assertEquals(1, server.lessons());
    }

    @Test
    void theServiceHandsOutThePageForABrowser() throws Exception {
        HttpResponse<String> page = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, page.statusCode());
        assertTrue(page.body().contains("<title>OpenChessDB") && page.headers().firstValue("content-type").orElse("").startsWith("text/html"));
        // with its code after a question mark, as the application gives the link
        HttpResponse<String> linked = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/?ABCDEF")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(page.body(), linked.body());
        HttpResponse<String> script = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/lesson.js")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertTrue(script.statusCode() == 200 && script.body().contains("squaresOf")
                && script.headers().firstValue("content-type").orElse("").startsWith("text/javascript"));
        assertTrue(page.body().contains("lesson.js") && page.headers().firstValue("content-security-policy").isPresent());
        // the rules of chess for one who has the word, with their license
        HttpResponse<String> rules = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/chess.js")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertTrue(rules.statusCode() == 200 && rules.body().contains("export {") && rules.body().startsWith("/*! chess.js")
                && rules.headers().firstValue("content-type").orElse("").startsWith("text/javascript"));
        assertEquals(200, http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/chess.js.LICENSE.txt")).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode());
        // the video of a lesson: its panel, the page of the video alone, and the library of LiveKit with its license
        for (String file : new String[] {"video.js", "video-page.js", "video.html", "livekit-client.umd.js", "livekit-client.LICENSE.txt"}) {
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/" + file)).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode(), file);
        }
        assertTrue(page.headers().firstValue("permissions-policy").orElse("").contains("camera=(self)"));
        // the pieces of its board and its icon
        for (String piece : new String[] {"wk", "wq", "wr", "wb", "wn", "wp", "bk", "bq", "br", "bb", "bn", "bp"}) {
            HttpResponse<String> drawn = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/" + piece + ".svg")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertTrue(drawn.statusCode() == 200 && drawn.body().contains("<svg")
                    && drawn.headers().firstValue("content-type").orElse("").equals("image/svg+xml"), piece);
        }
        assertEquals(200, http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/icon.png")).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode());
        HttpResponse<String> none = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/../../secret.txt")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertTrue(none.statusCode() == 400 || none.statusCode() == 404, "nothing outside the page: " + none.statusCode());
        assertEquals(404, http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/application.yaml")).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode(), "nor the settings of the service");
        // a message that is too long ends the connection
        Client client = new Client();
        client.say("create A");
        client.next();
        client.next();
        client.socket.sendText("state " + "x".repeat(256 * 1024 + 10), true);
        assertEquals("<closed>", client.next());
        // one who floods the service is told so and let go, and what is not understood is said so
        Client loud = new Client();
        loud.say("dance");
        assertEquals("error unknown", loud.next());
        try {
            for (int i = 0; i < 80; i++) {
                loud.socket.sendText("chat x", true).get(10, TimeUnit.SECONDS);
            }
        } catch (java.util.concurrent.ExecutionException | IllegalStateException closed) {
            // let go already, before all of it was sent
        }
        assertEquals("error flood", loud.next());
        assertEquals("<closed>", loud.next());
    }
}
