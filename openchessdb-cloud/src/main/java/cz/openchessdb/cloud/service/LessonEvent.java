package cz.openchessdb.cloud.service;

/**
 * What follows from the work of the service of the lessons outside of it: a message to somebody,
 * a connection to end, a video room to tidy. The service only says so; those who hold the
 * connections and who talk to the video server listen.
 *
 * <p>With a database, they are to listen after the transaction is through
 * ({@code @TransactionalEventListener}): nothing goes out for what was not kept.
 */
public sealed interface LessonEvent {
    /** A message for the one of the connection. */
    record Mail(String connection, LessonMessage message) implements LessonEvent {
    }

    /** The connection is to end, once what was sent to it has gone out. */
    record Dismissed(String connection) implements LessonEvent {
    }

    /** Somebody was sent away from the lesson: from its video room too. */
    record ParticipantRemoved(String room, String identity) implements LessonEvent {
    }

    /** The lesson is over: so is its video room. */
    record RoomClosed(String room) implements LessonEvent {
    }
}
