package cz.openchessdb.cloud.connector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import cz.openchessdb.cloud.config.VideoProperties;
import cz.openchessdb.cloud.service.LessonEvent;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The connector of the video: the tokens it signs, and what it tells a LiveKit server - here one that only listens. */
class LiveKitClientTest {
    private static final String SECRET = "a-secret-of-at-least-32-characters!!";

    /** What the server that stands for LiveKit was asked: the path, the token and the body. */
    private record Asked(String path, String token, String type, String body) {
    }

    private final BlockingQueue<Asked> asked = new LinkedBlockingQueue<>();
    private HttpServer server;
    private int answer = 200;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            asked.add(new Asked(exchange.getRequestURI().getPath(), authorization == null ? null : authorization.replaceFirst("^Bearer ", ""),
                    exchange.getRequestHeaders().getFirst("Content-Type"), new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            exchange.sendResponseHeaders(answer, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private LiveKitClient client(String url, boolean studentsPublish) {
        return new LiveKitClient(new VideoProperties(url, "http://127.0.0.1:" + server.getAddress().getPort() + "/", "APIkey", SECRET,
                Duration.ofMinutes(10), studentsPublish));
    }

    private static String claims(String token) {
        return new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
    }

    private static void assertSigned(String token) throws Exception {
        String[] parts = token.split("\\.");
        assertEquals(3, parts.length, token);
        assertEquals("{\"alg\":\"HS256\",\"typ\":\"JWT\"}", new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8));
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8))),
                parts[2], "signed with the key");
        assertFalse(token.contains("=") || token.contains("+") || token.contains("/"), "as it goes into an address");
    }

    @Test
    void aWayIntoARoomIsATokenSignedWithTheKey() throws Exception {
        LiveKitClient video = client("livekit", true);
        assertTrue(video.on());
        assertEquals("livekit", video.url());
        assertTrue(video.studentsPublish());
        String token = video.token("OpenChessDB-ROOM", "p1", "Anna \"Q\" \\ N\u00e1dvorn\u00ed\tx", true, 7_000_000);
        assertSigned(token);
        assertEquals("{\"iss\":\"APIkey\",\"sub\":\"p1\",\"name\":\"Anna \\\"Q\\\" \\\\ N\u00e1dvorn\u00ed\\u0009x\",\"nbf\":6990,\"exp\":7600,"
                + "\"video\":{\"room\":\"OpenChessDB-ROOM\",\"roomJoin\":true,\"canSubscribe\":true,\"canPublish\":true,\"canPublishData\":false}}",
                claims(token));
        assertTrue(claims(video.token("OpenChessDB-ROOM", "p2", "Petr", false, 7_000_000)).contains("\"canPublish\":false"));
        assertTrue(asked.isEmpty(), "a token is signed, not asked for");
    }

    @Test
    void withoutAnAddressOrAKeyThereIsNoVideo() throws Exception {
        for (VideoProperties none : new VideoProperties[] {
                new VideoProperties("", "http://127.0.0.1:" + server.getAddress().getPort(), "APIkey", SECRET, Duration.ofMinutes(10), true),
                new VideoProperties("livekit", "http://127.0.0.1:" + server.getAddress().getPort(), " ", SECRET, Duration.ofMinutes(10), true),
                new VideoProperties("livekit", "http://127.0.0.1:" + server.getAddress().getPort(), "APIkey", "", Duration.ofMinutes(10), true)}) {
            LiveKitClient video = new LiveKitClient(none);
            assertFalse(video.on());
            video.on(new LessonEvent.RoomClosed("OpenChessDB-ROOM"));
            video.on(new LessonEvent.ParticipantRemoved("OpenChessDB-ROOM", "p2"));
        }
        assertNull(asked.poll(500, TimeUnit.MILLISECONDS), "and nobody is told a thing");
    }

    @Test
    void theServerIsToldWhoIsSentAwayAndWhichRoomIsOver() throws Exception {
        LiveKitClient video = client("livekit", false);
        assertFalse(video.studentsPublish());
        video.on(new LessonEvent.ParticipantRemoved("OpenChessDB-ROOM", "p2"));
        Asked removed = asked.poll(10, TimeUnit.SECONDS);
        assertNotNull(removed);
        assertEquals("/twirp/livekit.RoomService/RemoveParticipant", removed.path());
        assertEquals("application/json", removed.type());
        assertEquals("{\"room\":\"OpenChessDB-ROOM\",\"identity\":\"p2\"}", removed.body());
        assertSigned(removed.token());
        assertTrue(claims(removed.token()).contains("\"iss\":\"APIkey\"")
                && claims(removed.token()).endsWith("\"video\":{\"roomAdmin\":true,\"room\":\"OpenChessDB-ROOM\"}}"), claims(removed.token()));

        video.on(new LessonEvent.RoomClosed("OpenChessDB-ROOM"));
        Asked closed = asked.poll(10, TimeUnit.SECONDS);
        assertNotNull(closed);
        assertEquals("/twirp/livekit.RoomService/DeleteRoom", closed.path());
        assertEquals("{\"room\":\"OpenChessDB-ROOM\"}", closed.body());
        assertSigned(closed.token());
        assertTrue(claims(closed.token()).endsWith("\"video\":{\"roomCreate\":true}}"), claims(closed.token()));
    }

    @Test
    void aServerThatRefusesOrIsNotThereStopsNothing() throws Exception {
        answer = 500;
        LiveKitClient video = client("livekit", true);
        video.on(new LessonEvent.RoomClosed("OpenChessDB-ROOM"));
        assertNotNull(asked.poll(10, TimeUnit.SECONDS));
        // nobody listens at the address: the lesson goes on, the log says so
        LiveKitClient nowhere = new LiveKitClient(new VideoProperties("livekit", "http://127.0.0.1:1", "APIkey", SECRET, Duration.ofMinutes(10), true));
        nowhere.on(new LessonEvent.ParticipantRemoved("OpenChessDB-ROOM", "p2"));
        nowhere.on(new LessonEvent.RoomClosed("OpenChessDB-ROOM"));
        assertNull(asked.poll(300, TimeUnit.MILLISECONDS));
    }
}
