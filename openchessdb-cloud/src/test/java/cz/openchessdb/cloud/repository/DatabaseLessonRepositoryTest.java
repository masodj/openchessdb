package cz.openchessdb.cloud.repository;

import static cz.openchessdb.cloud.repository.entity.cloud.Tables.LESSON;
import static cz.openchessdb.cloud.repository.entity.cloud.Tables.LESSON_PASS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.openchessdb.cloud.domain.Lesson;
import cz.openchessdb.cloud.domain.Member;
import org.flywaydb.core.Flyway;
import org.jooq.CloseableDSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The lessons in a real PostgreSQL, with the schema the migrations make. */
@Testcontainers
class DatabaseLessonRepositoryTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    private CloseableDSLContext db;
    private DatabaseLessonRepository lessons;

    @BeforeEach
    void start() {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("cloud").defaultSchema("cloud").createSchemas(true).load().migrate();
        db = DSL.using(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        db.deleteFrom(LESSON).execute(); // each test with no lessons of the one before
        lessons = new DatabaseLessonRepository(db);
    }

    @AfterEach
    void stop() {
        lessons.close();
        db.close();
    }

    /** The service as it is after it was started anew: nothing in memory, what is in the database. */
    private DatabaseLessonRepository startedAnew() {
        lessons.settle();
        DatabaseLessonRepository anew = new DatabaseLessonRepository(db);
        anew.restore();
        return anew;
    }

    @Test
    void aLessonGoingOnIsThereAgainAfterTheServiceWasStartedAnew() {
        Lesson lesson = new Lesson("ABCDEF", "the-key", "OpenChessDB-room", 1_000);
        lesson.admitTrainer("a", "Anna", 1_000);
        Member petr = lesson.admit("p", "Petr", "pass-of-petr", 2_000), jan = lesson.admit("j", "Jan", "pass-of-jan", 3_000);
        lesson.lock(true);
        lesson.show("{\"fen\":\"start\"}", 4_000);
        lessons.save(lesson);
        lesson.revoke(jan); // sent away
        lesson.remove(jan, 5_000);
        lessons.save(lesson);
        assertSame(lesson, lessons.findByConnection("p").orElseThrow());

        DatabaseLessonRepository anew = startedAnew();
        assertEquals(1, anew.count());
        assertEquals(0, anew.people(), "nobody is in it yet");
        Lesson again = anew.findByCode("ABCDEF").orElseThrow();
        assertNotEquals(lesson, again);
        assertEquals("OpenChessDB-room", again.room());
        assertNull(again.key(), "the key itself was never written");
        assertTrue(again.opens("the-key"));
        assertFalse(again.opens("another") || again.opens(""));
        assertTrue(again.locked());
        assertTrue(again.holds(petr.pass()), "who was in it comes back, also into a locked lesson");
        assertFalse(again.holds("pass-of-jan"), "not one who was sent away");
        assertNull(again.trainer());
        assertTrue(again.trainerGone() > 0, "it waits for its trainer from the start anew");
        assertNull(again.state(), "the board comes with the trainer");
        assertEquals(1_000, again.begun());
        // whoever comes gets a number nobody had: three were given
        assertEquals(4, again.admitTrainer("a2", "Anna", 9_000).id());
        // neither a name nor a secret is in the database
        String all = db.selectFrom(LESSON).fetch().formatCSV() + db.selectFrom(LESSON_PASS).fetch().formatCSV();
        assertFalse(all.contains("the-key") || all.contains("pass-of") || all.contains("Anna") || all.contains("Petr") || all.contains("fen"), all);
    }

    @Test
    void aLessonThatIsOverStaysWithoutItsSecretsAndItsCodeIsFree() {
        Lesson lesson = new Lesson("ABCDEF", "k", "r", 1_000);
        lesson.admitTrainer("a", "Anna", 1_000);
        lesson.admit("p", "Petr", "pass", 1_000);
        lesson.show("{}", 2_000);
        lesson.spoke(3_000);
        lessons.save(lesson);
        lesson.finish();
        lessons.delete(lesson);
        assertTrue(lessons.findByCode("ABCDEF").isEmpty());
        lessons.settle();
        assertEquals(0, startedAnew().count(), "not going on any more");
        var row = db.selectFrom(LESSON).fetchOne();
        assertTrue(row.getEndedAt() != null && row.getKeyHash().isEmpty());
        assertEquals(java.util.List.of(2, 1, 1), java.util.List.of(row.getMost(), row.getBoards(), row.getSaid()), "what there is to know of it afterwards");
        assertEquals(0, db.fetchCount(LESSON_PASS));
        // another lesson may get the code
        Lesson next = new Lesson("ABCDEF", "k2", "r2", 5_000);
        next.admitTrainer("b", "Eva", 5_000);
        lessons.save(next);
        lessons.settle();
        assertEquals(2, db.fetchCount(LESSON));
        assertTrue(startedAnew().findByCode("ABCDEF").orElseThrow().opens("k2"));
    }

    @Test
    void onlyWhatLastsIsWrittenAtOnce() {
        Lesson lesson = new Lesson("ABCDEF", "k", "r", 1_000);
        lesson.admitTrainer("a", "Anna", 1_000);
        lessons.save(lesson);
        lessons.settle();
        java.time.OffsetDateTime first = db.select(LESSON.TOUCHED_AT).from(LESSON).fetchOne(LESSON.TOUCHED_AT);
        // boards one after another: not a write for each
        lesson.show("{}", 2_000);
        lessons.save(lesson);
        lesson.show("{}", 30_000);
        lessons.save(lesson);
        lessons.settle();
        assertEquals(first, db.select(LESSON.TOUCHED_AT).from(LESSON).fetchOne(LESSON.TOUCHED_AT));
        // but now and then, to say the lesson is alive
        lesson.show("{}", 1_000 + DatabaseLessonRepository.ALIVE_EVERY.toMillis());
        lessons.save(lesson);
        lessons.settle();
        assertNotEquals(first, db.select(LESSON.TOUCHED_AT).from(LESSON).fetchOne(LESSON.TOUCHED_AT));
        assertEquals(3, db.select(LESSON.BOARDS).from(LESSON).fetchOne(LESSON.BOARDS));
        // and what a start anew must know, at once
        lesson.lock(true);
        lessons.save(lesson);
        lessons.settle();
        assertTrue(db.select(LESSON.LOCKED).from(LESSON).fetchOne(LESSON.LOCKED));
    }

    @Test
    void aDatabaseThatDoesNotAnswerDoesNotStopALesson() {
        Lesson lesson = new Lesson("ABCDEF", "k", "r", 1_000);
        lesson.admitTrainer("a", "Anna", 1_000);
        CloseableDSLContext gone = DSL.using(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        DatabaseLessonRepository cut = new DatabaseLessonRepository(gone);
        gone.close();
        cut.save(lesson);
        cut.settle();
        assertSame(lesson, cut.findByCode("ABCDEF").orElseThrow());
        assertSame(lesson, cut.findByConnection("a").orElseThrow());
        lesson.finish();
        cut.delete(lesson);
        cut.close();
        assertEquals(0, cut.count());
    }

    @Test
    void whatFailedIsWrittenWithTheNextChange() {
        Lesson lesson = new Lesson("ABCDEF", "k", "r", 1_000);
        lesson.admitTrainer("a", "Anna", 1_000);
        lesson.admit("p", "Petr", "pass", 1_000);
        db.execute("alter table cloud.lesson_pass rename to lesson_pass_away"); // the passes cannot be written
        try {
            lessons.save(lesson);
            lessons.settle();
            assertEquals(0, db.fetchCount(LESSON), "all of a lesson or nothing");
        } finally {
            db.execute("alter table cloud.lesson_pass_away rename to lesson_pass");
        }
        // nothing more happens in the lesson: it is written when another is, or by itself after a while
        Lesson next = new Lesson("BBBBBB", "k", "r", 2_000);
        next.admitTrainer("b", "Eva", 2_000);
        lessons.save(next);
        assertTrue(startedAnew().findByCode("ABCDEF").orElseThrow().holds("pass"));
    }

    @Test
    void anEndThatFailedIsWrittenLater() {
        Lesson lesson = new Lesson("ABCDEF", "k", "r", 1_000);
        lesson.admitTrainer("a", "Anna", 1_000);
        lesson.admit("p", "Petr", "pass", 1_000);
        lessons.save(lesson);
        lessons.settle();
        db.execute("alter table cloud.lesson_pass rename to lesson_pass_away"); // its passes cannot be taken away
        try {
            lesson.finish();
            lessons.delete(lesson);
            lessons.settle();
            assertNull(db.select(LESSON.ENDED_AT).from(LESSON).fetchOne(LESSON.ENDED_AT));
        } finally {
            db.execute("alter table cloud.lesson_pass_away rename to lesson_pass");
        }
        // with whatever is written next - or by itself, after a while
        Lesson next = new Lesson("BBBBBB", "k", "r", 2_000);
        next.admitTrainer("b", "Eva", 2_000);
        lessons.save(next);
        DatabaseLessonRepository anew = startedAnew();
        assertTrue(anew.findByCode("ABCDEF").isEmpty(), "the lesson that ended is not going on");
        assertEquals(1, anew.count());
        assertEquals(0, db.fetchCount(LESSON_PASS));
        anew.close();
    }

    @Test
    void aLessonHoldsNoMorePassesThanItMay() {
        Lesson lesson = new Lesson("ABCDEF", "k", "r", 1_000);
        lesson.admitTrainer("a", "Anna", 1_000);
        Member stays = lesson.admit("s", "Petr", "pass-that-stays", 1_000);
        for (int i = 0; i < Lesson.MOST_PASSES + 50; i++) { // joining and leaving without end
            lesson.remove(lesson.admit("c" + i, "N", "pass" + i, 1_000), 1_000);
        }
        assertEquals(Lesson.MOST_PASSES, lesson.kept().passHashes().size());
        assertTrue(lesson.holds(stays.pass()), "who is in it keeps the pass");
        assertTrue(lesson.holds("pass0"), "and who was let in before, though away now");
        assertFalse(lesson.holds("pass" + (Lesson.MOST_PASSES + 49)), "who came when there were that many holds none");
        assertSame(lesson.kept().passHashes(), lesson.kept().passHashes(), "not made anew with every board");
    }

    @Test
    void ofManyChangesThatWaitTheNewestIsWritten() {
        Lesson lesson = new Lesson("ABCDEF", "k", "r", 1_000);
        lesson.admitTrainer("a", "Anna", 1_000);
        for (int i = 0; i < 200; i++) {
            lesson.admit("c" + i, "N", "pass" + i, 1_000);
            lesson.lock(i % 2 == 0);
            lessons.save(lesson);
        }
        Lesson again = startedAnew().findByCode("ABCDEF").orElseThrow();
        assertFalse(again.locked());
        assertTrue(again.holds("pass0") && again.holds("pass199"));
        assertEquals(200, db.fetchCount(LESSON_PASS));
    }
}
