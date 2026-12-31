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

/**
 * What one address of the internet may have of the service, with the service behind a web server
 * on the same machine that says whom it passes on - the way it runs.
 */
class LessonServerLimitsTest {
    private final HttpClient http = HttpClient.newHttpClient();

    private final class Client implements WebSocket.Listener {
        final BlockingQueue<String> got = new LinkedBlockingQueue<>();
        final WebSocket socket;

        /** A connection the web server passes on from the address; from the machine itself with none. */
        Client(LessonServer server, String address) throws Exception {
            WebSocket.Builder builder = http.newWebSocketBuilder();
            if (address != null) {
                builder.header("X-Forwarded-For", address);
            }
            socket = builder.buildAsync(URI.create("ws://127.0.0.1:" + server.port() + "/ws"), this).get(10, TimeUnit.SECONDS);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            String text = data.toString();
            if (text.startsWith("created ") || text.startsWith("error ") || text.equals("ended")) {
                got.add(text.startsWith("created ") ? "created" : text);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            got.add("<closed " + statusCode + ">");
            return null;
        }

        String next() throws Exception {
            String message = got.poll(10, TimeUnit.SECONDS);
            assertTrue(message != null, "the service answers");
            return message;
        }

        String begin() throws Exception {
            socket.sendText("create Anna", true).get(10, TimeUnit.SECONDS);
            return next();
        }
    }

    @Test
    void oneAddressHasOnlySoMuchOfTheService() throws Exception {
        try (LessonServer server = new LessonServer("127.0.0.1", 0, "--openchessdb.lessons.max-lessons-per-address=2",
                "--openchessdb.lessons.max-connections-per-address=4")) {
            String one = "203.0.113.7", other = "198.51.100.1";
            assertEquals("created", new Client(server, one).begin());
            Client second = new Client(server, one);
            assertEquals("created", second.begin());
            assertEquals("error busy", new Client(server, one).begin(), "a third lesson from the address");
            assertEquals("created", new Client(server, other).begin(), "but one from another");
            assertEquals(3, server.lessons());
            // the address has three connections; a fourth is taken, a fifth is not
            new Client(server, one);
            assertEquals("<closed 1008>", new Client(server, one).next());
            assertEquals("created", new Client(server, other).begin());
            // one of them goes, and there is room again - for a connection and for a lesson
            second.socket.sendText("end", true).get(10, TimeUnit.SECONDS);
            assertEquals("ended", second.next());
            assertEquals("<closed 1000>", second.next());
            assertEquals("created", new Client(server, one).begin());
            // IPv6: who has a network has all its addresses
            assertEquals("created", new Client(server, "2001:db8:1:2::1").begin());
            assertEquals("created", new Client(server, "2001:db8:1:2:aaaa::2").begin());
            assertEquals("error busy", new Client(server, "2001:db8:1:2:ffff:ffff:ffff:ffff").begin());
            assertEquals("created", new Client(server, "2001:db8:1:3::1").begin());
            // straight from the machine itself nothing is counted: there the service is somebody's own
            for (int i = 0; i < 6; i++) {
                assertEquals("created", new Client(server, null).begin());
            }
        }
    }
}
