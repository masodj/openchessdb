package cz.openchessdb.cloud.web;

import cz.openchessdb.cloud.service.LessonMessage;
import cz.openchessdb.cloud.service.LessonService;
import java.util.StringJoiner;

/**
 * The lessons over the wire: lines of text, a word and what belongs to it.
 *
 * <pre>
 * from a client                         from the service
 * create NAME                           created CODE KEY ROOM
 * resume CODE KEY NAME                  created CODE KEY ROOM
 * join CODE NAME                        joined CODE ROOM, pass PASS
 * rejoin CODE PASS NAME                 the same, after a broken connection: also into a locked lesson
 * state PAYLOAD      (the trainer)      state PAYLOAD
 * chat TEXT                             chat NAME&lt;tab&gt;TEXT
 * end                (the trainer)      ended
 *                                       people NAME&lt;tab&gt;NAME...   (the trainer's with a star before it)
 *                                       seats ME ID:FLAGS ID:FLAGS...  (as the people stand; see below)
 * hand on|off                           (seats)
 * word ID            (the trainer)      (seats)
 * move PAYLOAD       (who has the word) move ID PAYLOAD            (to the trainer only)
 * ask on|off         (the trainer)      asking on|off
 * answer PAYLOAD                        answer ID PAYLOAD          (to the trainer only)
 * kick ID            (the trainer)      error kicked               (to the one who goes)
 * lock on|off        (the trainer)      locked on|off              (to the trainer only)
 * video              (anybody)          video URL TOKEN            (to each their own, where there is video;
 *                                                                   also sent unasked to one who comes)
 *                                       error WORD
 * </pre>
 *
 * <p>Everybody in a lesson has a number. The seats say, in the order of the people, whose number
 * is whose and what they are doing: {@code t} leads the lesson, {@code h} has a hand up,
 * {@code w} has the word - may make a move on the trainer's board, which the trainer's program
 * takes or not - and {@code a} has answered the trainer's question. The trainer gives the word by
 * a number and takes it back with 0.
 */
public final class LessonProtocol {
    private LessonProtocol() {
    }

    /**
     * Does what a line from a client says.
     *
     * @return false if the line says nothing that is understood
     */
    public static boolean receive(LessonService lessons, String connection, String line, long now) {
        return receive(lessons, connection, "", line, now);
    }

    /** As above, with the address of the internet the connection comes from; empty if that is not known. */
    public static boolean receive(LessonService lessons, String connection, String address, String line, long now) {
        int space = line.indexOf(' ');
        String word = space < 0 ? line : line.substring(0, space), rest = space < 0 ? "" : line.substring(space + 1);
        switch (word) {
            case "create" -> lessons.create(connection, address, rest, now);
            case "resume" -> {
                String[] parts = rest.split(" ", 3);
                lessons.resume(connection, parts[0], parts.length > 1 ? parts[1] : "", parts.length > 2 ? parts[2] : "", now);
            }
            case "join" -> {
                String[] parts = rest.split(" ", 2);
                lessons.join(connection, parts[0], parts.length > 1 ? parts[1] : "", now);
            }
            case "rejoin" -> {
                String[] parts = rest.split(" ", 3);
                lessons.rejoin(connection, parts[0], parts.length > 1 ? parts[1] : "", parts.length > 2 ? parts[2] : "", now);
            }
            case "state" -> lessons.state(connection, rest, now);
            case "chat" -> lessons.chat(connection, rest, now);
            case "hand" -> lessons.hand(connection, on(rest));
            case "word" -> lessons.word(connection, number(rest));
            case "move" -> lessons.move(connection, rest);
            case "ask" -> lessons.ask(connection, on(rest));
            case "answer" -> lessons.answer(connection, rest);
            case "kick" -> lessons.kick(connection, number(rest), now);
            case "lock" -> lessons.lock(connection, on(rest));
            case "video" -> lessons.video(connection, now);
            case "end" -> lessons.end(connection, now);
            default -> {
                return false;
            }
        }
        return true;
    }

    private static boolean on(String text) {
        return text.strip().equals("on");
    }

    /** A number of somebody in a lesson; 0, which nobody has, for what is none. */
    private static int number(String text) {
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** A message of the service as a line for a client. */
    public static String line(LessonMessage message) {
        return switch (message) {
            case LessonMessage.Created created -> "created " + created.code() + " " + created.key() + " " + created.room();
            case LessonMessage.Joined joined -> "joined " + joined.code() + " " + joined.room();
            case LessonMessage.Pass pass -> "pass " + pass.pass();
            case LessonMessage.State state -> "state " + state.payload();
            case LessonMessage.Chat chat -> "chat " + chat.name() + "\t" + chat.text();
            case LessonMessage.Ended ended -> "ended";
            case LessonMessage.People people -> {
                StringJoiner names = new StringJoiner("\t");
                people.people().forEach(person -> names.add((person.trainer() ? "*" : "") + person.name()));
                yield people.people().isEmpty() ? "people" : "people " + names;
            }
            case LessonMessage.Seats seats -> {
                StringBuilder line = new StringBuilder("seats ").append(seats.me());
                for (LessonMessage.Seat seat : seats.seats()) {
                    String flags = (seat.trainer() ? "t" : "") + (seat.hand() ? "h" : "") + (seat.word() ? "w" : "") + (seat.answered() ? "a" : "");
                    line.append(' ').append(seat.id()).append(':').append(flags.isEmpty() ? "-" : flags);
                }
                yield line.toString();
            }
            case LessonMessage.Move move -> "move " + move.from() + " " + move.payload();
            case LessonMessage.Asking asking -> "asking " + (asking.on() ? "on" : "off");
            case LessonMessage.Answer answer -> "answer " + answer.from() + " " + answer.payload();
            case LessonMessage.Locked locked -> "locked " + (locked.on() ? "on" : "off");
            case LessonMessage.Video video -> "video " + video.url() + " " + video.token();
            case LessonMessage.Refused refused -> "error " + refused.reason();
        };
    }
}
