package cz.openchessdb.cloud.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/**
 * The limits of the lessons, under {@code openchessdb.lessons} in the settings of the service.
 *
 * @param maxPeople so many people in a lesson, the trainer among them
 * @param maxLessons so many lessons at a time
 * @param maxConnections so many connections at a time, in a lesson or on the way into one
 * @param maxLessonsPerAddress so many lessons at a time begun from one address of the internet
 * @param maxConnectionsPerAddress so many connections at a time from one address: a classroom behind one is that many
 * @param withoutTrainer a lesson waits so long for a trainer whose connection broke
 * @param idle a lesson in which nothing happens is over after so long
 * @param burst so many messages from one client within {@code burstWindow}, and no more
 * @param burstWindow the time the burst is counted in
 * @param maxMessageSize the longest message a client may send
 * @param sendQueue so many messages may wait for a client that reads slowly; one more ends its connection
 * @param ping how often a connection is asked whether it is alive
 * @param silence a connection that says nothing for so long, not even to a ping, is gone
 */
@Validated
@ConfigurationProperties("openchessdb.lessons")
public record LessonProperties(
        @DefaultValue("50") @Min(2) @Max(1000) int maxPeople,
        @DefaultValue("500") @Min(1) int maxLessons,
        @DefaultValue("3000") @Min(1) int maxConnections,
        @DefaultValue("5m") @NotNull Duration withoutTrainer,
        @DefaultValue("12h") @NotNull Duration idle,
        @DefaultValue("60") @Min(1) int burst,
        @DefaultValue("3s") @NotNull Duration burstWindow,
        @DefaultValue("256KB") @NotNull DataSize maxMessageSize,
        @DefaultValue("256") @Min(8) int sendQueue,
        @DefaultValue("25s") @NotNull Duration ping,
        @DefaultValue("75s") @NotNull Duration silence,
        @DefaultValue("10") @Min(1) int maxLessonsPerAddress,
        @DefaultValue("100") @Min(1) int maxConnectionsPerAddress) {
}
