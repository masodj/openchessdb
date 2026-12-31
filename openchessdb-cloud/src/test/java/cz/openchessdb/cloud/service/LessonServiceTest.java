package cz.openchessdb.cloud.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.openchessdb.cloud.config.LessonProperties;
import cz.openchessdb.cloud.domain.Lesson;
import cz.openchessdb.cloud.repository.InMemoryLessonRepository;
import cz.openchessdb.cloud.repository.LessonRepository;
import cz.openchessdb.cloud.service.LessonMessage.Answer;
import cz.openchessdb.cloud.service.LessonMessage.Asking;
import cz.openchessdb.cloud.service.LessonMessage.Chat;
import cz.openchessdb.cloud.service.LessonMessage.Created;
import cz.openchessdb.cloud.service.LessonMessage.Ended;
import cz.openchessdb.cloud.service.LessonMessage.Joined;
import cz.openchessdb.cloud.service.LessonMessage.Locked;
import cz.openchessdb.cloud.service.LessonMessage.Move;
import cz.openchessdb.cloud.service.LessonMessage.People;
import cz.openchessdb.cloud.service.LessonMessage.Person;
import cz.openchessdb.cloud.service.LessonMessage.Refused;
import cz.openchessdb.cloud.service.LessonMessage.Seat;
import cz.openchessdb.cloud.service.LessonMessage.Seats;
import cz.openchessdb.cloud.service.LessonMessage.State;
import cz.openchessdb.cloud.service.LessonMessage.Video;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/**
 * What can be done in the lessons, each thing by itself: the service with a repository in memory,
 * no connection and no video server. What it has for the people and for the video server is kept
 * here as it says it.
 */
class LessonServiceTest {
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final LessonRepository repository = new InMemoryLessonRepository();
    private final Map<String, List<LessonMessage>> mail = new HashMap<>();
    private final List<String> dismissed = new ArrayList<>();
    private final List<LessonEvent> video = new ArrayList<>();
    private LessonProperties limits = limits(50, 500);
    /** The video of these lessons: none, unless a test says otherwise. */
    private boolean videoOn, studentsPublish = true;
    private LessonService lessons = service();

    private static LessonProperties limits(int maxPeople, int maxLessons) {
        return new LessonProperties(maxPeople, maxLessons, 3000, Duration.ofMinutes(5), Duration.ofHours(12), 60, Duration.ofSeconds(3),
                DataSize.ofKilobytes(256), 256, Duration.ofSeconds(25), Duration.ofSeconds(75), 2, 100);
    }

    private LessonService service() {
        VideoAccess access = new VideoAccess() {
            @Override
            public boolean on() {
                return videoOn;
            }

            @Override
            public String url() {
                return "livekit";
            }

            @Override
            public boolean studentsPublish() {
                return studentsPublish;
            }

            @Override
            public String token(String room, String identity, String name, boolean publish, long now) {
                return room + "/" + identity + "/" + name + "/" + publish + "/" + now;
            }
        };
        return new LessonService(repository, limits, meters, access, event -> {
            switch ((LessonEvent) event) {
                case LessonEvent.Mail sent -> to(sent.connection()).add(sent.message());
                case LessonEvent.Dismissed gone -> dismissed.add(gone.connection());
                case LessonEvent.ParticipantRemoved removed -> video.add(removed);
                case LessonEvent.RoomClosed closed -> video.add(closed);
            }
        });
    }

    /** What was sent to the connection since it was last taken, in its order. */
    private List<LessonMessage> to(String connection) {
        return mail.computeIfAbsent(connection, key -> new ArrayList<>());
    }

    private List<LessonMessage> take(String connection) {
        List<LessonMessage> taken = List.copyOf(to(connection));
        to(connection).clear();
        return taken;
    }

    /** Forgets what was sent so far. */
    private void quiet() {
        mail.clear();
    }

    private double refused(String why) {
        return meters.counter("openchessdb.lessons.refused", "reason", why).count();
    }

    /** A lesson of Anna (connection a), with Petr (p) and Eva (e) in it; its code. */
    private String lessonOfThree() {
        lessons.create("a", "Anna", 1000);
        String code = ((Created) to("a").get(0)).code();
        lessons.join("p", code, "Petr", 1000);
        lessons.join("e", code, "Eva", 1000);
        quiet();
        return code;
    }

    private static Seat seat(int id, String flags) {
        return new Seat(id, flags.contains("t"), flags.contains("h"), flags.contains("w"), flags.contains("a"));
    }

    private static final List<Person> THREE = List.of(new Person("Anna", true), new Person("Petr", false), new Person("Eva", false));

    // ---- beginning

    @Test
    void aLessonBeginsWithItsTrainerInIt() {
        lessons.create("a", "  Anna  ", 1000);
        Created created = (Created) to("a").get(0);
        assertTrue(created.code().matches("[A-HJ-NP-Z2-9]{6}"), created.code());
        assertTrue(created.key().matches("[A-HJ-NP-Z2-9]{24}"), "what the trainer comes back with is not to be guessed");
        assertTrue(created.room().matches("OpenChessDB-[A-HJ-NP-Z2-9]{16}"), created.room());
        assertEquals(List.of(created, new People(List.of(new Person("Anna", true))), new Seats(1, List.of(seat(1, "t")))), take("a"));
        assertEquals(1, lessons.count());
        assertEquals(1, lessons.people());
        assertEquals(1.0, meters.counter("openchessdb.lessons.begun").count());
        assertEquals(1, (int) meters.get("openchessdb.lessons").gauge().value());
        // each lesson has a code, a key and a room of its own
        lessons.create("b", "Bob", 1000);
        Created other = (Created) to("b").get(0);
        assertNotEquals(created.code(), other.code());
        assertNotEquals(created.key(), other.key());
        assertNotEquals(created.room(), other.room());
    }

    @Test
    void whoIsInALessonBeginsOrJoinsNoOther() {
        String code = lessonOfThree();
        lessons.create("a", "Anna", 2000);
        lessons.create("p", "Petr", 2000);
        lessons.join("p", code, "Petr", 2000);
        lessons.resume("p", code, "whatever", "Petr", 2000);
        assertEquals(List.of(new Refused("twice")), take("a"));
        assertEquals(List.of(new Refused("twice"), new Refused("twice"), new Refused("twice")), take("p"));
        assertEquals(1, lessons.count());
        assertEquals(3, lessons.people());
        assertEquals(4.0, refused("twice"));
    }

    @Test
    void thereAreSoManyLessonsAndNoMore() {
        limits = limits(50, 2);
        lessons = service();
        lessons.create("a", "Anna", 1000);
        lessons.create("b", "Bob", 1000);
        lessons.create("c", "Cyril", 1000);
        assertEquals(List.of(new Refused("busy")), take("c"));
        assertEquals(2, lessons.count());
        lessons.end("a", 2000);
        lessons.create("c", "Cyril", 3000);
        assertTrue(to("c").get(0) instanceof Created, "there is room again when one is over");
    }

    // ---- joining

    @Test
    void whoJoinsGetsTheBoardAsItIsAndEverybodyLearnsOfThem() {
        lessons.create("a", "Anna", 1000);
        Created created = (Created) to("a").get(0);
        lessons.state("a", "{board}", 1100);
        lessons.ask("a", true);
        quiet();
        lessons.join("p", " " + created.code().toLowerCase() + " ", "Petr", 1200);
        List<Person> two = List.of(new Person("Anna", true), new Person("Petr", false));
        List<Seat> seats = List.of(seat(1, "t"), seat(2, ""));
        List<LessonMessage> got = new java.util.ArrayList<>(take("p"));
        assertTrue(got.remove(1) instanceof LessonMessage.Pass, "what to come back with");
        assertEquals(List.of(new Joined(created.code(), created.room()), new State("{board}"), new Asking(true), new People(two), new Seats(2, seats)),
                got, "the code is taken however it is written");
        assertEquals(List.of(new People(two), new Seats(1, seats)), take("a"));
    }

    @Test
    void aLessonThatIsNotThereOrIsFullOrLockedIsNotJoined() {
        limits = limits(2, 500);
        lessons = service();
        lessons.create("a", "Anna", 1000);
        String code = ((Created) to("a").get(0)).code();
        lessons.join("x", "NOSUCH", "X", 1000);
        assertEquals(List.of(new Refused("nolesson")), take("x"));
        lessons.join("p", code, "Petr", 1000);
        lessons.join("e", code, "Eva", 1000);
        assertEquals(List.of(new Refused("full")), take("e"));
        lessons.left("p", 1500);
        lessons.lock("a", true);
        lessons.join("e", code, "Eva", 2000);
        assertEquals(List.of(new Refused("locked")), take("e"));
        lessons.lock("a", false);
        lessons.join("e", code, "Eva", 2000);
        assertTrue(to("e").get(0) instanceof Joined, "opened again, it is joined");
        assertEquals(List.of(1.0, 1.0, 1.0), List.of(refused("nolesson"), refused("full"), refused("locked")));
    }

    @Test
    void aNameIsOneLineNotTooLongAndWithoutTheStarOfTheTrainer() {
        assertEquals("?", LessonService.name(" \t "));
        assertEquals("?", LessonService.name("***"));
        assertEquals("Petr", LessonService.name(" ** Petr "));
        assertEquals("Anna Nov\u00e1", LessonService.name("Anna\nNov\u00e1"));
        assertEquals(LessonService.NAME_LENGTH, LessonService.name("n".repeat(500)).length());
        lessons.create("a", "", 1000);
        assertEquals(new People(List.of(new Person("?", true))), to("a").get(1));
    }

    // ---- the board and the talk

    @Test
    void theTrainersBoardGoesToTheOthersAndIsKept() {
        lessonOfThree();
        lessons.state("a", "{one}", 2000);
        assertEquals(List.of(), take("a"), "not back to the trainer");
        assertEquals(List.of(new State("{one}")), take("p"));
        assertEquals(List.of(new State("{one}")), take("e"));
        lessons.state("p", "{mine}", 2100);
        lessons.state("stranger", "{mine}", 2100);
        assertEquals(List.of(new Refused("nottrainer")), take("p"));
        assertEquals(List.of(new Refused("nottrainer")), take("stranger"));
        assertEquals(List.of(), take("e"), "a board of another than the trainer goes nowhere");
        Lesson kept = repository.findByConnection("a").orElseThrow();
        assertEquals("{one}", kept.state());
        assertEquals(2000, kept.touched());
    }

    @Test
    void whatIsSaidGoesToEverybodyInOneOrder() {
        lessonOfThree();
        lessons.chat("p", "  Dobr\u00fd\tden\n ", 2000);
        Chat said = new Chat("Petr", "Dobr\u00fd den");
        assertEquals(List.of(said), take("a"));
        assertEquals(List.of(said), take("p"), "to the one who said it too");
        assertEquals(List.of(said), take("e"));
        lessons.chat("p", "   ", 2100);
        lessons.chat("stranger", "hello", 2100);
        assertTrue(mail.values().stream().allMatch(List::isEmpty), "nothing said, or said by one who is in no lesson: " + mail);
        lessons.chat("e", "x".repeat(5000), 2200);
        assertEquals(LessonService.CHAT_LENGTH, ((Chat) take("a").get(0)).text().length());
        assertEquals(2, repository.findByConnection("a").orElseThrow().said());
    }

    // ---- the hand, the word, a move

    @Test
    void aHandGoesUpTheWordIsGivenAndTakenBack() {
        lessonOfThree();
        lessons.hand("p", true);
        assertEquals(List.of(new Seats(1, List.of(seat(1, "t"), seat(2, "h"), seat(3, "")))), take("a"));
        assertEquals(List.of(new Seats(3, List.of(seat(1, "t"), seat(2, "h"), seat(3, "")))), take("e"), "to each with their own number");
        lessons.hand("p", true);
        lessons.hand("a", true);
        lessons.hand("stranger", true);
        assertEquals(List.of(), take("a"), "a hand that is up already, the trainer's, a stranger's: nothing");
        quiet();
        lessons.word("a", 2);
        assertEquals(List.of(new Seats(2, List.of(seat(1, "t"), seat(2, "w"), seat(3, "")))), take("p"), "the hand was heard");
        lessons.word("a", 2);
        assertEquals(List.of(), take("p"), "who has it already");
        lessons.word("a", 3);
        assertEquals(List.of(new Seats(2, List.of(seat(1, "t"), seat(2, ""), seat(3, "w")))), take("p"), "only one has the word");
        lessons.word("a", 0);
        assertEquals(List.of(new Seats(2, List.of(seat(1, "t"), seat(2, ""), seat(3, "")))), take("p"));
        lessons.word("a", 1);
        assertEquals(List.of(), take("p"), "the trainer does not give the word to themselves");
        lessons.word("p", 2);
        assertEquals(List.of(new Refused("nottrainer")), take("p"));
    }

    @Test
    void aMoveOfTheOneWhoHasTheWordGoesToTheTrainerOnly() {
        lessonOfThree();
        lessons.move("p", "0,1 e2e4");
        assertEquals(List.of(new Refused("noword")), take("p"));
        lessons.word("a", 2);
        quiet();
        lessons.move("p", "0,1 e2e4");
        assertEquals(List.of(new Move(2, "0,1 e2e4")), take("a"));
        assertEquals(List.of(), take("p"));
        assertEquals(List.of(), take("e"));
        lessons.move("p", "x".repeat(LessonService.MOVE_LENGTH + 1));
        assertEquals(List.of(), take("a"), "what is too long to be a move is dropped");
        lessons.move("e", "0 d2d4");
        lessons.move("stranger", "0 d2d4");
        assertEquals(List.of(new Refused("noword")), take("e"));
        assertEquals(List.of(new Refused("noword")), take("stranger"));
        // the word goes with the one who leaves
        lessons.left("p", 3000);
        assertEquals(new Seats(1, List.of(seat(1, "t"), seat(3, ""))), take("a").get(1));
    }

    // ---- a question for everybody

    @Test
    void onlyTheTrainerLearnsWhatWasAnswered() {
        lessonOfThree();
        lessons.answer("p", "0 g1f3");
        assertEquals(List.of(new Refused("noquestion")), take("p"));
        lessons.ask("a", true);
        List<Seat> none = List.of(seat(1, "t"), seat(2, ""), seat(3, ""));
        assertEquals(List.of(new Asking(true), new Seats(1, none)), take("a"));
        assertEquals(List.of(new Asking(true), new Seats(2, none)), take("p"));
        assertEquals(List.of(new Asking(true), new Seats(3, none)), take("e"));
        lessons.answer("p", "0 g1f3");
        List<Seat> one = List.of(seat(1, "t"), seat(2, "a"), seat(3, ""));
        assertEquals(List.of(new Answer(2, "0 g1f3"), new Seats(1, one)), take("a"));
        assertEquals(List.of(new Seats(3, one)), take("e"), "the others learn that it was answered, not what");
        assertEquals(List.of(new Seats(2, one)), take("p"));
        lessons.answer("p", "0 e2e4");
        assertEquals(List.of(new Answer(2, "0 e2e4")), take("a"), "an answer can be changed");
        assertEquals(List.of(), take("e"));
        lessons.answer("a", "0 e2e4");
        assertEquals(List.of(new Refused("noquestion")), take("a"), "the trainer does not answer");
        lessons.answer("e", "x".repeat(LessonService.MOVE_LENGTH + 1));
        assertEquals(List.of(), take("a"));
        lessons.ask("p", false);
        assertEquals(List.of(new Refused("nottrainer")), take("p"));
        lessons.ask("a", false);
        assertEquals(List.of(new Asking(false), new Seats(3, none)), take("e"), "over, and what was answered is forgotten");
        lessons.answer("e", "0 e2e4");
        assertEquals(List.of(new Refused("noquestion")), take("e"));
    }

    // ---- who may be in the lesson

    @Test
    void theTrainerSendsSomebodyAwayFromTheLessonAndItsVideo() {
        String code = lessonOfThree();
        String room = repository.findByCode(code).orElseThrow().room();
        lessons.kick("p", 3, 2000);
        assertEquals(List.of(new Refused("nottrainer")), take("p"));
        lessons.kick("a", 1, 2000);
        lessons.kick("a", 9, 2000);
        assertEquals(3, lessons.people(), "the trainer is not sent away, and nobody for a number nobody has");
        lessons.word("a", 2);
        quiet();
        lessons.kick("a", 2, 2000);
        assertEquals(List.of(new Refused("kicked")), take("p"));
        assertEquals(List.of("p"), dismissed);
        assertEquals(List.of(new LessonEvent.ParticipantRemoved(room, "p2")), video);
        List<Person> two = List.of(new Person("Anna", true), new Person("Eva", false));
        assertEquals(List.of(new People(two), new Seats(3, List.of(seat(1, "t"), seat(3, "")))), take("e"), "the word went with them");
        assertTrue(repository.findByConnection("p").isEmpty());
        assertEquals(1.0, refused("kicked"));
        // the connection ends after it: nothing more happens
        lessons.left("p", 2100);
        assertEquals(List.of(), take("e"));
    }

    @Test
    void aLockedLessonLetsItsOwnBackInButNotOneWhoWasSentAway() {
        lessons.create("a", "Anna", 1000);
        Created created = (Created) to("a").get(0);
        lessons.join("p", created.code(), "Petr", 1100);
        String pass = ((LessonMessage.Pass) to("p").get(1)).pass();
        lessons.lock("a", true);
        lessons.left("p", 1200); // the connection broke
        quiet();
        lessons.join("x", created.code(), "Xaver", 1300);
        assertEquals(List.of(new Refused("locked")), take("x"), "a newcomer stays out");
        lessons.rejoin("y", created.code(), "WRONGPASS", "Yvona", 1350);
        assertEquals(List.of(new Refused("locked")), take("y"), "as does one with a pass that is none");
        lessons.rejoin("p2", created.code(), pass, "Petr", 1400);
        assertEquals(new Joined(created.code(), created.room()), to("p2").get(0), "the one who was in comes back");
        assertEquals(new LessonMessage.Pass(pass), to("p2").get(1), "with the pass they had");
        // sent away, the pass is worth nothing
        int petr = repository.findByConnection("p2").orElseThrow().member("p2").orElseThrow().id();
        lessons.kick("a", petr, 1500);
        quiet();
        lessons.rejoin("p3", created.code(), pass, "Petr", 1600);
        assertEquals(List.of(new Refused("locked")), take("p3"));
        // and in a lesson that is open the pass is not needed, nor is a wrong one in the way
        lessons.lock("a", false);
        quiet();
        lessons.rejoin("p4", created.code(), "WRONGPASS", "Petr", 1700);
        assertEquals(new Joined(created.code(), created.room()), to("p4").get(0));
    }

    @Test
    void aLockIsToldToTheTrainerOnly() {
        lessonOfThree();
        lessons.lock("a", true);
        lessons.lock("a", true);
        assertEquals(List.of(new Locked(true), new Locked(true)), take("a"));
        assertEquals(List.of(), take("p"));
        lessons.lock("p", false);
        assertEquals(List.of(new Refused("nottrainer")), take("p"));
        assertTrue(repository.findByConnection("a").orElseThrow().locked());
        lessons.lock("a", false);
        assertEquals(List.of(new Locked(false)), take("a"));
    }

    // ---- leaving, coming back, the end

    @Test
    void whoLeavesIsGoneFromThePeople() {
        lessonOfThree();
        lessons.left("p", 2000);
        List<Person> two = List.of(new Person("Anna", true), new Person("Eva", false));
        assertEquals(List.of(new People(two), new Seats(1, List.of(seat(1, "t"), seat(3, "")))), take("a"));
        assertEquals(List.of(), take("p"));
        assertEquals(2, lessons.people());
        lessons.left("p", 2100);
        lessons.left("stranger", 2100);
        assertEquals(List.of(), take("a"), "who is in no lesson leaves none");
    }

    @Test
    void aLessonWaitsForItsTrainerWhoComesBackWithTheKey() {
        lessons.create("a", "Anna", 1000);
        Created created = (Created) to("a").get(0);
        lessons.join("p", created.code(), "Petr", 1000);
        lessons.ask("a", true);
        lessons.lock("a", true);
        lessons.left("a", 2000);
        quiet();
        assertEquals(1, lessons.count());
        lessons.state("p", "{mine}", 2100);
        assertEquals(List.of(new Refused("nottrainer")), take("p"), "nobody leads it meanwhile");
        lessons.resume("x", created.code(), "WRONG", "Mallory", 2500);
        lessons.resume("x", "NOSUCH", created.key(), "Mallory", 2500);
        lessons.resume("x", created.code(), "", "Mallory", 2500);
        assertEquals(List.of(new Refused("nolesson"), new Refused("nolesson"), new Refused("nolesson")), take("x"), "not without its key");
        lessons.resume("a2", created.code().toLowerCase(), created.key(), "Anna", 3000);
        List<Person> two = List.of(new Person("Anna", true), new Person("Petr", false));
        List<Seat> seats = List.of(seat(3, "t"), seat(2, ""));
        assertEquals(List.of(created, new Asking(true), new Locked(true), new People(two), new Seats(3, seats)), take("a2"),
                "the trainer is the first again, and learns how the lesson stands");
        assertEquals(List.of(new People(two), new Seats(2, seats)), take("p"));
        lessons.tidy(3000 + limits.withoutTrainer().toMillis() + 1);
        assertEquals(1, lessons.count(), "it has its trainer again");
    }

    @Test
    void aTrainerWhoLeadsOnFromAnotherPlaceEndsTheConnectionBefore() {
        lessons.create("a", "Anna", 1000);
        Created created = (Created) to("a").get(0);
        lessons.join("p", created.code(), "Petr", 1000);
        quiet();
        lessons.resume("a2", created.code(), created.key(), "Anna", 2000);
        assertEquals(List.of(new Ended()), take("a"));
        assertEquals(List.of("a"), dismissed);
        assertEquals(created, to("a2").get(0));
        assertEquals(2, lessons.people());
        lessons.state("a", "{old}", 2100);
        assertEquals(List.of(new Refused("nottrainer")), take("a"));
        lessons.state("a2", "{new}", 2100);
        assertEquals(new State("{new}"), take("p").get(2));
    }

    @Test
    void theTrainerEndsTheLessonForEverybodyAndItsVideoRoomIsClosed() {
        String code = lessonOfThree();
        String room = repository.findByCode(code).orElseThrow().room();
        lessons.end("p", 2000);
        lessons.end("stranger", 2000);
        assertEquals(1, lessons.count(), "only its trainer ends it");
        lessons.end("a", 3000);
        for (String connection : List.of("a", "p", "e")) {
            assertEquals(List.of(new Ended()), take(connection));
        }
        assertEquals(List.of("a", "p", "e"), dismissed);
        assertEquals(List.of(new LessonEvent.RoomClosed(room)), video);
        assertEquals(0, lessons.count());
        assertEquals(0, lessons.people());
        assertEquals(1.0, meters.counter("openchessdb.lessons.ended", "reason", "trainer").count());
        lessons.join("x", code, "X", 4000);
        assertEquals(List.of(new Refused("nolesson")), take("x"));
    }

    @Test
    void aLessonIsOverWhenItsTrainerStaysAwayOrNothingHappensInIt() {
        lessonOfThree();
        lessons.left("a", 2000);
        quiet();
        lessons.tidy(2000 + limits.withoutTrainer().toMillis());
        assertEquals(1, lessons.count(), "it waits for the trainer");
        assertEquals(List.of(), dismissed);
        lessons.tidy(2001 + limits.withoutTrainer().toMillis());
        assertEquals(0, lessons.count());
        assertEquals(List.of(new Ended()), take("p"));
        assertEquals(List.of("p", "e"), dismissed);
        assertEquals(1.0, meters.counter("openchessdb.lessons.ended", "reason", "away").count());
        // one in which nothing happens for long is over too, with its trainer in it
        lessons.create("b", "Bob", 10_000);
        lessons.state("b", "{board}", 20_000);
        lessons.tidy(20_000 + limits.idle().toMillis());
        assertEquals(1, lessons.count());
        lessons.tidy(20_001 + limits.idle().toMillis());
        assertEquals(0, lessons.count());
        assertEquals(new Ended(), to("b").get(to("b").size() - 1));
        assertEquals(1.0, meters.counter("openchessdb.lessons.ended", "reason", "idle").count());
        assertEquals(2, video.size(), "the video room of each was closed");
    }

    // ---- the video

    @Test
    void whereThereIsVideoEverybodyGetsAWayOfTheirOwnIntoTheRoom() {
        videoOn = true;
        studentsPublish = false;
        lessons.create("a", "Anna", 7000);
        Created created = (Created) to("a").get(0);
        assertEquals(new Video("livekit", created.room() + "/p1/Anna/true/7000"), to("a").get(1));
        lessons.join("p", created.code(), "Petr", 8000);
        assertEquals(new Video("livekit", created.room() + "/p2/Petr/false/8000"), to("p").get(2), "one who follows only watches here");
        quiet();
        // a way in is good for a short time: a new one is given to one of the lesson who asks, and to nobody else
        lessons.video("p", 9000);
        lessons.video("stranger", 9000);
        assertEquals(List.of(new Video("livekit", created.room() + "/p2/Petr/false/9000")), take("p"));
        assertEquals(List.of(), take("stranger"));
        assertEquals(List.of(), take("a"));
        // the trainer back gets one for the number they have now
        lessons.resume("a2", created.code(), created.key(), "Anna", 10_000);
        assertEquals(new Video("livekit", created.room() + "/p3/Anna/true/10000"), to("a2").get(1));
        studentsPublish = true;
        lessons.video("p", 11_000);
        assertEquals(new Video("livekit", created.room() + "/p2/Petr/true/11000"), take("p").get(2));
    }

    @Test
    void withoutVideoNobodyGetsAWayIn() {
        lessonOfThree();
        lessons.video("a", 2000);
        lessons.video("p", 2000);
        assertTrue(mail.values().stream().allMatch(List::isEmpty), mail.toString());
        assertFalse(videoOn);
    }

    // ---- what the layer of the connections tells through the service

    @Test
    void aConnectionIsToldWhatItWasRefusedAndItIsCounted() {
        lessonOfThree();
        lessons.refuse("p", "flood");
        lessons.refuse("stranger", "unknown");
        assertEquals(List.of(new Refused("flood")), take("p"));
        assertEquals(List.of(new Refused("unknown")), take("stranger"));
        assertEquals(List.of(1.0, 1.0), List.of(refused("flood"), refused("unknown")));
        assertEquals(3, lessons.people(), "letting the connection go is the matter of the one who holds it");
    }

    @Test
    void fromOneAddressOnlySoManyLessonsGoOnAtATime() {
        lessons.create("a", "203.0.113.7", "Anna", 1000);
        lessons.create("b", "203.0.113.7", "Bob", 1000);
        lessons.create("c", "203.0.113.7", "Cyril", 1000);
        assertEquals(List.of(new Refused("busy")), take("c"));
        assertEquals(2, lessons.count());
        // from elsewhere a lesson begins, and one from nobody knows where
        lessons.create("d", "198.51.100.1", "Dana", 1000);
        lessons.create("e", "", "Eva", 1000);
        lessons.create("f", "Filip", 1000);
        assertEquals(5, lessons.count());
        // when one of them is over, there is room for another
        lessons.end("a", 2000);
        lessons.create("c", "203.0.113.7", "Cyril", 3000);
        assertTrue(take("c").get(0) instanceof Created);
    }

    @Test
    void aTimeReadsWellInTheLog() {
        assertEquals("42 s", LessonService.time(Duration.ofSeconds(42)));
        assertEquals("5 min", LessonService.time(Duration.ofMinutes(5)));
        assertEquals("1 h 20 min", LessonService.time(Duration.ofMinutes(80)));
        assertEquals("12 h", LessonService.time(Duration.ofHours(12)));
    }
}
