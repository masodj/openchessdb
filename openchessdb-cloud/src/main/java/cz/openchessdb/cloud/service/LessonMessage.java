package cz.openchessdb.cloud.service;

import java.util.List;

/**
 * What the service of the lessons has for somebody in a lesson. How it goes over the wire is the
 * matter of the layer that holds the connections.
 */
public sealed interface LessonMessage {
    /** The lesson began, or its trainer is back in it: its code, the key to come back with, its video room. */
    record Created(String code, String key, String room) implements LessonMessage {
    }

    record Joined(String code, String room) implements LessonMessage {
    }

    /** What the one who joined comes back with if their connection breaks. */
    record Pass(String pass) implements LessonMessage {
    }

    /** The trainer's board. */
    record State(String payload) implements LessonMessage {
    }

    record Chat(String name, String text) implements LessonMessage {
    }

    /** The lesson is over. */
    record Ended() implements LessonMessage {
    }

    /** The people of the lesson, in their order. */
    record People(List<Person> people) implements LessonMessage {
    }

    record Person(String name, boolean trainer) {
    }

    /** Who is who by number and what they are doing, in the order of the people; with the number of the one it is for. */
    record Seats(int me, List<Seat> seats) implements LessonMessage {
    }

    record Seat(int id, boolean trainer, boolean hand, boolean word, boolean answered) {
    }

    /** A move of the one who has the word, for the trainer. */
    record Move(int from, String payload) implements LessonMessage {
    }

    /** The trainer asks everybody for a move, or the question is over. */
    record Asking(boolean on) implements LessonMessage {
    }

    /** An answer to the trainer's question, for the trainer. */
    record Answer(int from, String payload) implements LessonMessage {
    }

    record Locked(boolean on) implements LessonMessage {
    }

    /** A way into the video of the lesson. */
    record Video(String url, String token) implements LessonMessage {
    }

    /** Something was not done, and why: a word of the protocol. */
    record Refused(String reason) implements LessonMessage {
    }
}
