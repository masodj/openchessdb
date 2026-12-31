package cz.openchessdb.cloud.service;

import cz.openchessdb.cloud.config.LessonProperties;
import cz.openchessdb.cloud.domain.Lesson;
import cz.openchessdb.cloud.domain.Member;
import cz.openchessdb.cloud.repository.LessonRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * What can be done in the lessons, a method for each thing: to begin one, to join one, to show a
 * board, to say something, to give the word... Who does it is known by the connection they came by.
 *
 * <p>The service keeps the lessons in the {@link LessonRepository} and sends nothing itself: what
 * follows for the people - and for the video server - it says as {@link LessonEvent}s, in the order
 * in which it is to reach them.
 *
 * <p>In one lesson one thing is done at a time: its people get what happens in it in one order.
 * Lessons do not wait for one another - only the beginning of a lesson waits for the beginning
 * of another, so that no two get one code and there are never more than may be. Nothing here
 * waits for a database: where the lessons are written to one, that is done behind
 * ({@code DatabaseLessonRepository}).
 *
 * <p>The log tells what happens to a lesson by its code; never who is in it or what is said.
 */
@Service
public class LessonService {
    private static final Logger LOG = LoggerFactory.getLogger(LessonService.class);

    public static final int NAME_LENGTH = 40, CHAT_LENGTH = 2000;
    /** A move is the way to a position of the game and a move from it: no longer than that. */
    public static final int MOVE_LENGTH = 4000;
    private static final String CODE_SIGNS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // none that is read as another

    private final LessonRepository lessons;
    private final LessonProperties limits;
    private final MeterRegistry meters;
    private final VideoAccess video;
    private final ApplicationEventPublisher events;
    private final SecureRandom random = new SecureRandom();
    /** Held while a lesson begins. */
    private final Object beginning = new Object();
    /** How often a lesson is looked for again when the one found is no more: it is never to be without end. */
    private static final int TRIES = 5;

    public LessonService(LessonRepository lessons, LessonProperties limits, MeterRegistry meters, VideoAccess video,
            ApplicationEventPublisher events) {
        this.lessons = lessons;
        this.limits = limits;
        this.meters = meters;
        this.video = video;
        this.events = events;
        Gauge.builder("openchessdb.lessons", lessons, LessonRepository::count).description("Lessons that are going on").register(meters);
        Gauge.builder("openchessdb.lessons.people", lessons, LessonRepository::people).description("People in the lessons").register(meters);
    }

    // ---- beginning, joining, leaving

    /** Begins a lesson, with the one of the connection as its trainer. */
    public void create(String connection, String name, long now) {
        create(connection, "", name, now);
    }

    /**
     * As above, from the address of the internet the connection comes from: no more than so many
     * lessons go on from one. An empty address is not known, and not counted.
     */
    public void create(String connection, String address, String name, long now) {
        synchronized (beginning) {
            if (lessons.findByConnection(connection).isPresent()) {
                refuse(connection, "twice", null);
                return;
            }
            if (lessons.count() >= limits.maxLessons()) {
                refuse(connection, "busy", null);
                return;
            }
            if (!address.isEmpty()) {
                long fromThere = lessons.findAll().stream().filter(other -> address.equals(other.from())).count();
                if (fromThere >= limits.maxLessonsPerAddress()) {
                    LOG.warn("A lesson could not begin: {} are going on from one address, and that is the most", fromThere);
                    events.publishEvent(new LessonEvent.Mail(connection, new LessonMessage.Refused("busy")));
                    meters.counter("openchessdb.lessons.refused", "reason", "address").increment();
                    return;
                }
            }
            String code;
            do {
                code = random(6);
            } while (lessons.findByCode(code).isPresent());
            Lesson lesson = new Lesson(code, random(24), "OpenChessDB-" + random(16), now);
            lesson.from(address);
            synchronized (lesson) { // before it is saved: who joins it then waits until its trainer was told of it
                Member trainer = lesson.admitTrainer(connection, name(name), now);
                lessons.save(lesson);
                meters.counter("openchessdb.lessons.begun").increment();
                LOG.info("Lesson {} began; lessons going on: {}", lesson.code(), lessons.count());
                send(trainer, new LessonMessage.Created(lesson.code(), lesson.key(), lesson.room()));
                video(lesson, trainer, now);
                people(lesson);
            }
        }
    }

    /** The trainer is back after the connection broke - or leads on from another place. */
    public void resume(String connection, String code, String key, String name, long now) {
        inLesson(code.toUpperCase(Locale.ROOT), lesson -> {
            boolean inOne = lessons.findByConnection(connection).isPresent();
            if (inOne || lesson == null || !lesson.opens(key)) {
                refuse(connection, inOne ? "twice" : "nolesson", null);
                return;
            }
            Member before = lesson.trainer();
            if (before != null) {
                lesson.remove(before, now);
                send(before, new LessonMessage.Ended());
                dismiss(before);
                LOG.info("Lesson {}: its trainer leads on from another connection", lesson.code());
            } else {
                LOG.info("Lesson {}: its trainer is back after {}", lesson.code(), time(Duration.ofMillis(now - lesson.trainerGone())));
            }
            Member trainer = lesson.admitTrainer(connection, name(name), now);
            lessons.save(lesson);
            send(trainer, new LessonMessage.Created(lesson.code(), key, lesson.room())); // the key as shown: a lesson that was written down has no other
            video(lesson, trainer, now);
            if (lesson.asking() || lesson.wasRestored()) {
                // after a start anew a question that was asked is asked no more: who comes back is told so
                send(trainer, new LessonMessage.Asking(lesson.asking()));
            }
            if (lesson.locked()) {
                send(trainer, new LessonMessage.Locked(true));
            }
            people(lesson);
        });
    }

    /** Joins the lesson of the code, to follow it. */
    public void join(String connection, String code, String name, long now) {
        rejoin(connection, code, "", name, now);
    }

    /**
     * Joins the lesson of the code again, after the connection broke, with the pass that was
     * handed out when it was joined: a lesson that was locked meanwhile lets its own back in.
     */
    public void rejoin(String connection, String code, String pass, String name, long now) {
        inLesson(code.strip().toUpperCase(Locale.ROOT), lesson -> {
            if (lessons.findByConnection(connection).isPresent()) {
                refuse(connection, "twice", null);
            } else if (lesson == null) {
                refuse(connection, "nolesson", null);
            } else if (lesson.size() >= limits.maxPeople()) {
                refuse(connection, "full", lesson);
            } else if (lesson.locked() && !lesson.holds(pass)) {
                refuse(connection, "locked", lesson);
            } else {
                Member member = lesson.admit(connection, name(name), lesson.holds(pass) ? pass : random(24), now);
                lessons.save(lesson);
                LOG.info("Lesson {}: somebody joined; {} people in it", lesson.code(), lesson.size());
                send(member, new LessonMessage.Joined(lesson.code(), lesson.room()));
                send(member, new LessonMessage.Pass(member.pass()));
                video(lesson, member, now);
                if (lesson.state() != null) {
                    send(member, new LessonMessage.State(lesson.state()));
                }
                if (lesson.asking() || lesson.wasRestored()) {
                    send(member, new LessonMessage.Asking(lesson.asking()));
                }
                people(lesson);
            }
        });
    }

    /** A connection ended: the one of it is in no lesson any more; a lesson waits for its trainer for a while. */
    public void left(String connection, long now) {
        inLessonOf(connection, lesson -> {
            if (lesson == null) {
                return;
            }
            Member member = lesson.member(connection).orElseThrow();
            boolean trainer = lesson.leads(member);
            lesson.remove(member, now);
            lessons.save(lesson);
            if (trainer) {
                // the lesson waits: the connection may only have broken
                LOG.info("Lesson {}: the connection of its trainer is gone; it waits {} for it, {} people in it",
                        lesson.code(), time(limits.withoutTrainer()), lesson.size());
            } else {
                LOG.info("Lesson {}: somebody left; {} people in it", lesson.code(), lesson.size());
            }
            people(lesson);
        });
    }

    /** The trainer ends the lesson. */
    public void end(String connection, long now) {
        inLessonOf(connection, lesson -> {
            if (lesson != null && lesson.leads(lesson.member(connection).orElse(null))) {
                end(lesson, "trainer", now);
            }
        });
    }

    /** Ends the lessons whose trainer stayed away, and those in which nothing happens any more. */
    public void tidy(long now) {
        for (Lesson lesson : lessons.findAll()) {
            synchronized (lesson) {
                if (lesson.over()) {
                    continue; // ended while the others were looked at
                }
                if (lesson.trainer() == null && now - lesson.trainerGone() > limits.withoutTrainer().toMillis()) {
                    end(lesson, "away", now);
                } else if (now - lesson.touched() > limits.idle().toMillis()) {
                    end(lesson, "idle", now);
                }
            }
        }
    }

    // ---- the board and the talk

    /** The trainer shows a board: it goes to the others, and is kept for those who come later. */
    public void state(String connection, String payload, long now) {
        inLessonOf(connection, lesson -> {
            if (!led(lesson, connection)) {
                return;
            }
            lesson.show(payload, now);
            lessons.save(lesson);
            for (Member other : lesson.members()) {
                if (!lesson.leads(other)) {
                    send(other, new LessonMessage.State(payload));
                }
            }
        });
    }

    public void chat(String connection, String text, long now) {
        inLessonOf(connection, lesson -> {
            String said = clean(text, CHAT_LENGTH);
            if (lesson == null || said.isEmpty()) {
                return;
            }
            Member member = lesson.member(connection).orElseThrow();
            lesson.spoke(now);
            lessons.save(lesson);
            // to the one who said it too: everybody reads the talk in the same order
            for (Member other : lesson.members()) {
                send(other, new LessonMessage.Chat(member.name(), said));
            }
        });
    }

    // ---- the hand, the word, a move

    /** A hand goes up, to ask for the word, or down. */
    public void hand(String connection, boolean up) {
        inLessonOf(connection, lesson -> {
            Member member = lesson == null ? null : lesson.member(connection).orElseThrow();
            if (lesson != null && !lesson.leads(member) && member.hand() != up) {
                member.hand(up);
                lessons.save(lesson);
                LOG.debug("Lesson {}: a hand went {}", lesson.code(), up ? "up" : "down");
                seats(lesson);
            }
        });
    }

    /** The trainer gives the word to the one of the number, or takes it back with a number nobody else has. */
    public void word(String connection, int id) {
        inLessonOf(connection, lesson -> {
            if (!led(lesson, connection)) {
                return;
            }
            Member to = lesson.member(id).filter(other -> !lesson.leads(other)).orElse(null);
            if (to != lesson.word()) {
                lesson.word(to);
                lessons.save(lesson);
                LOG.info("Lesson {}: its trainer {}", lesson.code(), to == null ? "took the word back" : "gave the word to somebody");
                seats(lesson);
            }
        });
    }

    /** A move of the one who has the word: the trainer's program plays it on the board of the lesson, or not. */
    public void move(String connection, String payload) {
        inLessonOf(connection, lesson -> {
            Member member = lesson == null ? null : lesson.member(connection).orElseThrow();
            if (lesson == null || lesson.word() != member) {
                refuse(connection, "noword", null);
            } else if (lesson.trainer() != null && payload.length() <= MOVE_LENGTH) {
                send(lesson.trainer(), new LessonMessage.Move(member.id(), payload));
            }
        });
    }

    // ---- a question for everybody

    /** The trainer asks everybody for a move - or ends the question. */
    public void ask(String connection, boolean on) {
        inLessonOf(connection, lesson -> {
            if (!led(lesson, connection)) {
                return;
            }
            boolean was = lesson.asking();
            int answered = lesson.ask(on);
            lessons.save(lesson);
            if (on) {
                LOG.info("Lesson {}: its trainer asks {} people for a move", lesson.code(), lesson.size() - 1);
            } else if (was) {
                LOG.info("Lesson {}: the question is over; {} of {} people answered", lesson.code(), answered, lesson.size() - 1);
            }
            for (Member other : lesson.members()) {
                send(other, new LessonMessage.Asking(on));
            }
            seats(lesson);
        });
    }

    /** An answer to the trainer's question; nobody but the trainer learns what it is. */
    public void answer(String connection, String payload) {
        inLessonOf(connection, lesson -> {
            Member member = lesson == null ? null : lesson.member(connection).orElseThrow();
            if (lesson == null || !lesson.asking() || lesson.leads(member)) {
                refuse(connection, "noquestion", null);
            } else if (lesson.trainer() != null && payload.length() <= MOVE_LENGTH) {
                send(lesson.trainer(), new LessonMessage.Answer(member.id(), payload));
                if (!member.answered()) {
                    member.answered(true);
                    lessons.save(lesson);
                    seats(lesson);
                }
            }
        });
    }

    // ---- who may be in the lesson

    /** The trainer sends the one of the number away. */
    public void kick(String connection, int id, long now) {
        inLessonOf(connection, lesson -> {
            if (!led(lesson, connection)) {
                return;
            }
            Member other = lesson.member(id).filter(one -> !lesson.leads(one)).orElse(null);
            if (other != null) {
                lesson.remove(other, now);
                lesson.revoke(other); // not to come back with what they were handed
                lessons.save(lesson);
                send(other, new LessonMessage.Refused("kicked"));
                dismiss(other);
                events.publishEvent(new LessonEvent.ParticipantRemoved(lesson.room(), other.videoIdentity()));
                meters.counter("openchessdb.lessons.refused", "reason", "kicked").increment();
                LOG.info("Lesson {}: its trainer sent somebody away; {} people in it", lesson.code(), lesson.size());
                people(lesson);
            }
        });
    }

    /** The trainer locks the lesson - nobody joins it any more - or opens it again. */
    public void lock(String connection, boolean on) {
        inLessonOf(connection, lesson -> {
            if (!led(lesson, connection)) {
                return;
            }
            if (lesson.locked() != on) {
                lesson.lock(on);
                lessons.save(lesson);
                LOG.info("Lesson {}: its trainer {} it", lesson.code(), on ? "locked" : "opened");
            }
            send(lesson.trainer(), new LessonMessage.Locked(on));
        });
    }

    // ---- the video

    /** Somebody asks for a new way into the video of their lesson: one is good for a short time only. */
    public void video(String connection, long now) {
        inLessonOf(connection, lesson -> {
            if (lesson != null) {
                video(lesson, lesson.member(connection).orElseThrow(), now);
            }
        });
    }

    // ---- what a connection is told without having asked for a thing of a lesson

    /** A connection was refused something that is no matter of a lesson: it sent what is not understood, or too much. */
    public void refuse(String connection, String why) {
        refuse(connection, why, lessons.findByConnection(connection).orElse(null));
    }

    // ---- numbers

    /** How many lessons are going on. */
    public int count() {
        return lessons.count();
    }

    /** How many people are in the lessons. */
    public int people() {
        return lessons.people();
    }

    // ---- inside

    /**
     * Does it with the lesson the one of the connection is in, alone in that lesson - or with
     * null, where the connection is in none. What a connection sends comes one after another, so
     * one that is in no lesson gets into none meanwhile.
     */
    private void inLessonOf(String connection, Consumer<Lesson> what) {
        for (int tries = 0; tries < TRIES; tries++) {
            Lesson lesson = lessons.findByConnection(connection).orElse(null);
            if (lesson == null) {
                what.accept(null);
                return;
            }
            synchronized (lesson) {
                if (!lesson.over() && lesson.member(connection).isPresent()) {
                    what.accept(lesson);
                    return;
                }
                if (!lesson.over()) {
                    // the lessons have the one in a lesson that does not: something failed between the two. Said again as it is.
                    lessons.save(lesson);
                }
            }
            // it ended, or the one was sent away, while this waited: look again
        }
        LOG.error("A connection is still found in a lesson it is not in; taken for one that is in none");
        what.accept(null);
    }

    /** Does it with the lesson of the code, alone in that lesson - or with null, where there is none. */
    private void inLesson(String code, Consumer<Lesson> what) {
        for (int tries = 0; tries < TRIES; tries++) {
            Lesson lesson = lessons.findByCode(code).orElse(null);
            if (lesson == null) {
                what.accept(null);
                return;
            }
            synchronized (lesson) {
                if (!lesson.over()) {
                    what.accept(lesson);
                    return;
                }
            }
        }
        LOG.error("Lesson {} is over and still found; taken for none", code);
        what.accept(null);
    }

    /** Whether the one of the connection leads the lesson; who leads none is told so. */
    private boolean led(Lesson lesson, String connection) {
        if (lesson == null || !lesson.leads(lesson.member(connection).orElse(null))) {
            refuse(connection, "nottrainer", null);
            return false;
        }
        return true;
    }

    private void send(Member to, LessonMessage message) {
        events.publishEvent(new LessonEvent.Mail(to.connection(), message));
    }

    private void dismiss(Member member) {
        events.publishEvent(new LessonEvent.Dismissed(member.connection()));
    }

    private void refuse(String connection, String why, Lesson lesson) {
        events.publishEvent(new LessonEvent.Mail(connection, new LessonMessage.Refused(why)));
        meters.counter("openchessdb.lessons.refused", "reason", why).increment();
        switch (why) {
            case "busy" -> LOG.warn("A lesson could not begin: {} are going on, and that is the most", lessons.count());
            case "flood" -> LOG.warn("A connection{} sent more than {} messages in {}; closed",
                    lesson == null ? "" : " of lesson " + lesson.code(), limits.burst(), time(limits.burstWindow()));
            case "full" -> LOG.info("Lesson {}: somebody could not join, it is full with {} people", lesson.code(), lesson.size());
            case "locked" -> LOG.info("Lesson {}: somebody could not join, it is locked", lesson.code());
            case "nolesson" -> LOG.info("Somebody asked for a lesson that there is none of");
            default -> LOG.debug("Refused: {}", why);
        }
    }

    /** Where there is video, everybody gets a way of their own into the room of the lesson. */
    private void video(Lesson lesson, Member member, long now) {
        if (video.on()) {
            boolean publish = lesson.leads(member) || video.studentsPublish();
            send(member, new LessonMessage.Video(video.url(), video.token(lesson.room(), member.videoIdentity(), member.name(), publish, now)));
        }
    }

    /** Called alone in the lesson, as everything that changes one. */
    private void end(Lesson lesson, String reason, long now) {
        lesson.finish(); // who found it before and waited for it sees that it is no more
        lessons.delete(lesson);
        events.publishEvent(new LessonEvent.RoomClosed(lesson.room()));
        meters.counter("openchessdb.lessons.ended", "reason", reason).increment();
        LOG.info("Lesson {} is over ({}) after {}: at most {} people, {} boards shown, {} messages said; lessons going on: {}",
                lesson.code(), switch (reason) {
                    case "trainer" -> "its trainer ended it";
                    case "away" -> "its trainer stayed away";
                    default -> "nothing happened in it";
                }, time(Duration.ofMillis(now - lesson.begun())), lesson.most(), lesson.boards(), lesson.said(), lessons.count());
        for (Member member : lesson.members()) {
            send(member, new LessonMessage.Ended());
            dismiss(member);
        }
    }

    /** Tells everybody who is in the lesson, and then who is who. */
    private void people(Lesson lesson) {
        List<LessonMessage.Person> people = new ArrayList<>();
        for (Member member : lesson.members()) {
            people.add(new LessonMessage.Person(member.name(), lesson.leads(member)));
        }
        LessonMessage.People message = new LessonMessage.People(List.copyOf(people));
        for (Member member : lesson.members()) {
            send(member, message);
        }
        seats(lesson);
    }

    /** Tells everybody who is who by number, and who has a hand up or the word; to each with their own number. */
    private void seats(Lesson lesson) {
        List<LessonMessage.Seat> seats = new ArrayList<>();
        for (Member member : lesson.members()) {
            seats.add(new LessonMessage.Seat(member.id(), lesson.leads(member), member.hand(), lesson.word() == member, member.answered()));
        }
        List<LessonMessage.Seat> all = List.copyOf(seats);
        for (Member member : lesson.members()) {
            send(member, new LessonMessage.Seats(member.id(), all));
        }
    }

    private String random(int length) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < length; i++) {
            text.append(CODE_SIGNS.charAt(random.nextInt(CODE_SIGNS.length())));
        }
        return text.toString();
    }

    /** A name as it is shown to the others: one line, not too long, and without the star that marks the trainer. */
    public static String name(String text) {
        String name = clean(text, NAME_LENGTH);
        while (name.startsWith("*")) {
            name = name.substring(1).strip();
        }
        return name.isEmpty() ? "?" : name;
    }

    private static String clean(String text, int most) {
        StringBuilder clean = new StringBuilder();
        int[] signs = text.strip().codePoints().limit(most).toArray();
        for (int sign : signs) {
            clean.appendCodePoint(Character.isISOControl(sign) ? ' ' : sign);
        }
        return clean.toString().strip();
    }

    /** A time the way a log reads well: 5 min, 1 h 20 min, 42 s. */
    public static String time(Duration time) {
        long seconds = time.toSeconds();
        if (seconds < 60) {
            return seconds + " s";
        }
        long hours = seconds / 3600, minutes = seconds % 3600 / 60;
        return hours == 0 ? minutes + " min" : minutes == 0 ? hours + " h" : hours + " h " + minutes + " min";
    }
}
