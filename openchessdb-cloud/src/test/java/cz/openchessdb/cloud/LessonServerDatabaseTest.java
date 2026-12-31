package cz.openchessdb.cloud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The whole service with a database: a lesson goes on after the service was stopped and started again. */
@Testcontainers
class LessonServerDatabaseTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    private final HttpClient http = HttpClient.newHttpClient();

    private LessonServer start() {
        return new LessonServer("127.0.0.1", 0, "--spring.profiles.active=database", "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(), "--spring.datasource.password=" + POSTGRES.getPassword());
    }

    private final class Client implements WebSocket.Listener {
        final BlockingQueue<String> got = new LinkedBlockingQueue<>();
        private final StringBuilder part = new StringBuilder();
        final WebSocket socket;

        Client(LessonServer server) throws Exception {
            socket = http.newWebSocketBuilder().buildAsync(URI.create("ws://127.0.0.1:" + server.port() + "/ws"), this).get(10, TimeUnit.SECONDS);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            part.append(data);
            if (last) {
                if (!part.toString().startsWith("seats ") && !part.toString().startsWith("people ") && !part.toString().startsWith("video ")) {
                    got.add(part.toString());
                }
                part.setLength(0);
            }
            webSocket.request(1);
            return null;
        }

        void say(String message) throws Exception {
            socket.sendText(message, true).get(10, TimeUnit.SECONDS);
        }

        String next() throws Exception {
            String message = got.poll(10, TimeUnit.SECONDS);
            assertTrue(message != null, "the service answers");
            return message;
        }
    }

    @Test
    void aLessonGoesOnAfterTheServiceWasStartedAgain() throws Exception {
        String code, key, room, pass;
        try (LessonServer server = start()) {
            Client trainer = new Client(server);
            trainer.say("create Anna");
            String[] created = trainer.next().split(" ");
            assertEquals("created", created[0]);
            code = created[1];
            key = created[2];
            room = created[3];
            Client petr = new Client(server);
            petr.say("join " + code + " Petr");
            assertEquals("joined " + code + " " + room, petr.next());
            pass = petr.next().substring("pass ".length());
            trainer.say("lock on");
            assertEquals("locked on", trainer.next());
            assertEquals(1, server.lessons());
        }
        // the service is gone, and with it everything it had in memory; a new one starts
        try (LessonServer server = start()) {
            assertEquals(1, server.lessons(), "the lesson is there again");
            // the student is back first, with the pass, into the locked lesson that has no trainer yet
            Client petr = new Client(server);
            petr.say("rejoin " + code + " " + pass + " Petr");
            assertEquals("joined " + code + " " + room, petr.next());
            assertTrue(petr.next().startsWith("pass "));
            assertEquals("asking off", petr.next());
            // a stranger is not let in: it is still locked
            Client stranger = new Client(server);
            stranger.say("join " + code + " Mallory");
            assertEquals("error locked", stranger.next());
            // the trainer comes back with the key and leads on
            Client wrong = new Client(server);
            wrong.say("resume " + code + " " + key + "X Anna");
            assertEquals("error nolesson", wrong.next());
            Client trainer = new Client(server);
            trainer.say("resume " + code + " " + key + " Anna");
            assertEquals("created " + code + " " + key + " " + room, trainer.next());
            assertEquals("asking off", trainer.next(), "a question that was asked before is asked no more");
            assertEquals("locked on", trainer.next());
            trainer.say("state {\"fen\":\"after the start anew\"}");
            String state;
            do {
                state = petr.next();
            } while (!state.startsWith("state "));
            assertEquals("state {\"fen\":\"after the start anew\"}", state);
            trainer.say("end");
            Thread.sleep(300);
            assertEquals(0, server.lessons());
        }
        // ended, it is not there the next time
        try (LessonServer server = start()) {
            assertEquals(0, server.lessons());
        }
    }
}
