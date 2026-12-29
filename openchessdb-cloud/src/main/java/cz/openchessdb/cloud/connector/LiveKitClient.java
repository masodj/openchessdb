package cz.openchessdb.cloud.connector;

import cz.openchessdb.cloud.config.VideoProperties;
import cz.openchessdb.cloud.service.LessonEvent;
import cz.openchessdb.cloud.service.VideoAccess;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * The LiveKit server of the video of the lessons: a lesson has the room of its name, and
 * everybody in the lesson gets a way in - a token signed here with the key shared with the
 * LiveKit server. The room is made when the first one comes; when the lesson is over, or
 * somebody is sent away, the LiveKit server is told - without waiting for its answer.
 */
@Component
public class LiveKitClient implements VideoAccess {
    private static final Logger LOG = LoggerFactory.getLogger(LiveKitClient.class);
    private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();

    private final VideoProperties video;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public LiveKitClient(VideoProperties video) {
        this.video = video;
        if (video.on()) {
            LOG.info("Video is on: LiveKit at {} for the people of a lesson, at {} for this service", video.url(), video.api());
        } else {
            LOG.info("Video is off (no LiveKit server is set): a lesson has the link to a room of Jitsi Meet");
        }
    }

    @Override
    public boolean on() {
        return video.on();
    }

    @Override
    public String url() {
        return video.url();
    }

    @Override
    public String token(String room, String identity, String name, boolean publish, long now) {
        return sign("{\"iss\":" + quote(video.apiKey()) + ",\"sub\":" + quote(identity) + ",\"name\":" + quote(name)
                + ",\"nbf\":" + (now / 1000 - 10) + ",\"exp\":" + (now / 1000 + video.ttl().toSeconds())
                + ",\"video\":{\"room\":" + quote(room) + ",\"roomJoin\":true,\"canSubscribe\":true,\"canPublish\":" + publish
                + ",\"canPublishData\":false}}");
    }

    @Override
    public boolean studentsPublish() {
        return video.studentsPublish();
    }

    /** Somebody was sent away from the lesson: from its video room too. */
    @EventListener
    public void on(LessonEvent.ParticipantRemoved removed) {
        call("RemoveParticipant", "{\"room\":" + quote(removed.room()) + ",\"identity\":" + quote(removed.identity()) + "}",
                "\"roomAdmin\":true,\"room\":" + quote(removed.room()), removed.room());
    }

    /** The lesson is over: so is its video room. */
    @EventListener
    public void on(LessonEvent.RoomClosed closed) {
        call("DeleteRoom", "{\"room\":" + quote(closed.room()) + "}", "\"roomCreate\":true", closed.room());
    }

    private void call(String method, String body, String grant, String room) {
        if (!on()) {
            return;
        }
        long now = System.currentTimeMillis();
        String token = sign("{\"iss\":" + quote(video.apiKey()) + ",\"nbf\":" + (now / 1000 - 10) + ",\"exp\":" + (now / 1000 + 60)
                + ",\"video\":{" + grant + "}}");
        String base = video.api().endsWith("/") ? video.api().substring(0, video.api().length() - 1) : video.api();
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/twirp/livekit.RoomService/" + method))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((answer, problem) -> {
            // a room nobody came into is not there: nothing to remove from, nothing to close
            if (problem != null) {
                LOG.warn("The LiveKit server could not be told {} for the room {}: {}", method, room, problem.toString());
            } else if (answer.statusCode() >= 300 && answer.statusCode() != 404) {
                LOG.warn("The LiveKit server answered {} to {} for the room {}: {}", answer.statusCode(), method, room, answer.body());
            } else {
                LOG.debug("LiveKit: {} for the room {}: {}", method, room, answer.statusCode());
            }
        });
    }

    /** A token as the LiveKit server takes it: what is claimed, signed with the key (JWT, HS256). */
    private String sign(String claims) {
        String signed = BASE64.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8)) + "."
                + BASE64.encodeToString(claims.getBytes(StandardCharsets.UTF_8));
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(video.apiSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return signed + "." + BASE64.encodeToString(mac.doFinal(signed.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A text as JSON has it. */
    static String quote(String text) {
        StringBuilder quoted = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char sign = text.charAt(i);
            switch (sign) {
                case '"' -> quoted.append("\\\"");
                case '\\' -> quoted.append("\\\\");
                default -> {
                    if (sign < 0x20) {
                        quoted.append(String.format("\\u%04x", (int) sign));
                    } else {
                        quoted.append(sign);
                    }
                }
            }
        }
        return quoted.append('"').toString();
    }
}
