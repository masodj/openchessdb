package cz.openchessdb.cloud.config;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * The video of the lessons, under {@code openchessdb.video}: a LiveKit server of one's own. Without
 * an address and a key there is none, and a lesson has the link to a room of Jitsi Meet only.
 *
 * @param url where the people of a lesson reach the LiveKit server: an address ({@code wss://...}),
 *        or a path beside the page of the lessons ({@code livekit}) that the web server passes on
 * @param api where this service reaches it, to send somebody away and to close a room
 * @param apiKey the name of the key of the LiveKit server
 * @param apiSecret the key itself; it never leaves this service
 * @param ttl how long a way in is good for, to join with; who is in stays in. Short, so that
 *        one who was sent away from the lesson cannot come back to its video with an old one
 * @param studentsPublish whether those who follow may switch on a camera and a microphone, or only watch and listen
 */
@Validated
@ConfigurationProperties("openchessdb.video")
public record VideoProperties(
        @DefaultValue("") @NotNull String url,
        @DefaultValue("http://127.0.0.1:7880") @NotNull String api,
        @DefaultValue("") @NotNull String apiKey,
        @DefaultValue("") @NotNull String apiSecret,
        @DefaultValue("10m") @NotNull Duration ttl,
        @DefaultValue("true") boolean studentsPublish) {

    public boolean on() {
        return !url.isBlank() && !apiKey.isBlank() && !apiSecret.isBlank();
    }
}
