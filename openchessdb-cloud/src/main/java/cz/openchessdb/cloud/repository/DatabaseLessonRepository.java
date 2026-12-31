package cz.openchessdb.cloud.repository;

import static cz.openchessdb.cloud.repository.entity.cloud.Tables.LESSON;
import static cz.openchessdb.cloud.repository.entity.cloud.Tables.LESSON_PASS;

import cz.openchessdb.cloud.domain.Lesson;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jooq.DSLContext;
import org.jooq.conf.Settings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

/**
 * The lessons written down in a database, so that those going on are there again after the
 * service was started anew: its people come back by themselves, the trainer with the key, the
 * others with their passes.
 *
 * <p>A lesson that goes on lives in memory - who is in it, by which connection, what the board
 * shows -, and that is where it is found. The database has what a start anew needs: its code,
 * what its trainer and the others come back with (as a SHA-256 only), whether it is locked. It is
 * written when one of these changes, and now and then to say that the lesson is alive; not with
 * every board. A lesson that is over stays in the database, without its secrets.
 *
 * <p>No lesson waits for the database: what is to be written is handed to one thread that writes
 * it behind, in its order, each lesson with its passes in a transaction of its own. A database
 * that is slow, or does not answer, does not stop a lesson: what could not be written is said in
 * the log - only a start anew would not know the lesson as it is now. When the service is stopped
 * as it should be, what waits is written first; when it is killed, the last changes may be lost.
 */
@Repository
@Profile("database")
public class DatabaseLessonRepository implements LessonRepository {
    private static final Logger LOG = LoggerFactory.getLogger(DatabaseLessonRepository.class);
    /** How often a lesson in which nothing lasting changes is written, to say when it was alive last. */
    static final Duration ALIVE_EVERY = Duration.ofMinutes(1);
    /** How long the database has for one statement. */
    static final Duration ANSWER_WITHIN = Duration.ofSeconds(10);

    private final DSLContext db;
    private final InMemoryLessonRepository going = new InMemoryLessonRepository();
    /** The lessons as they were handed to the writer last. */
    private final Map<Lesson, Lesson.Kept> handed = new ConcurrentHashMap<>();
    /** What waits to be written: of each lesson the newest only. */
    private final Map<Lesson, Change> waiting = new ConcurrentHashMap<>();
    /** The rows the lessons are in and the passes written there; but for the start, the writer's alone. */
    private final Map<Lesson, Long> rows = new ConcurrentHashMap<>();
    private final Map<Lesson, Set<String>> stored = new ConcurrentHashMap<>();
    /** The one thread that writes: no lesson waits for the database, and what is written is written in its order. */
    private final ScheduledExecutorService writer =
            Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("lessons-writer").daemon().factory());
    /** What the database did not take, of each lesson the newest; the writer's alone. */
    private final Map<Lesson, Change> failed = new LinkedHashMap<>();

    /** A lesson as it is to be written, and when it ended if it did. */
    private record Change(Lesson.Kept kept, Long ended) {
    }

    public DatabaseLessonRepository(DSLContext db) {
        // a database that takes a statement and does not answer is one that failed: said in the log, and tried again
        this.db = db.configuration().derive(new Settings().withQueryTimeout((int) ANSWER_WITHIN.toSeconds())).dsl();
        writer.scheduleWithFixedDelay(this::again, ALIVE_EVERY.toSeconds(), ALIVE_EVERY.toSeconds(), TimeUnit.SECONDS);
    }

    /** The lessons that were going on when the service stopped are going on again, each waiting for its trainer. */
    @PostConstruct
    void restore() {
        long now = System.currentTimeMillis();
        Map<Long, Set<String>> passes = new HashMap<>();
        db.select(LESSON_PASS.LESSON_ID, LESSON_PASS.PASS_HASH).from(LESSON_PASS).join(LESSON).on(LESSON.ID.eq(LESSON_PASS.LESSON_ID))
                .where(LESSON.ENDED_AT.isNull())
                .forEach(row -> passes.computeIfAbsent(row.value1(), id -> new HashSet<>()).add(row.value2()));
        db.selectFrom(LESSON).where(LESSON.ENDED_AT.isNull()).orderBy(LESSON.ID).forEach(row -> {
            Lesson.Kept kept = new Lesson.Kept(row.getCode(), row.getKeyHash(), row.getRoom(), row.getLocked(), row.getSeats(),
                    row.getBegunAt().toInstant().toEpochMilli(), row.getTouchedAt().toInstant().toEpochMilli(),
                    row.getMost(), row.getBoards(), row.getSaid(), passes.getOrDefault(row.getId(), Set.of()));
            Lesson lesson = Lesson.restored(kept, now);
            going.save(lesson);
            handed.put(lesson, lesson.kept());
            rows.put(lesson, row.getId());
            stored.put(lesson, kept.passHashes());
        });
        if (going.count() > 0) {
            LOG.info("Lessons that were going on when the service stopped: {}; each waits for its trainer", going.count());
        }
    }

    /** What waits is written before the service is gone - if the database lets it. */
    @PreDestroy
    void close() {
        try {
            writer.execute(this::again); // once more, after all that waits
        } catch (RejectedExecutionException e) {
            // closed already
        }
        writer.shutdown();
        try {
            if (!writer.awaitTermination(10, TimeUnit.SECONDS)) {
                LOG.error("The database did not take what was to be written in 10 s: {} lessons are not written as they were last", waiting.size());
            } else if (!failed.isEmpty()) {
                LOG.error("{} lessons could not be written as they were last: a start anew takes them for what the database has", failed.size());
                writer.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public Optional<Lesson> findByCode(String code) {
        return going.findByCode(code);
    }

    @Override
    public Optional<Lesson> findByConnection(String connection) {
        return going.findByConnection(connection);
    }

    @Override
    public List<Lesson> findAll() {
        return going.findAll();
    }

    @Override
    public void save(Lesson lesson) {
        going.save(lesson);
        if (lesson.over()) {
            return;
        }
        Lesson.Kept now = lesson.kept(), before = handed.get(lesson);
        if (before != null && lasting(before).equals(lasting(now)) && now.touched() - before.touched() < ALIVE_EVERY.toMillis()) {
            return; // nothing a start anew would miss
        }
        handed.put(lesson, now);
        hand(lesson, new Change(now, null));
    }

    /** What a start anew must find as it is; when it was touched and how busy it was may be a little behind. */
    private static List<Object> lasting(Lesson.Kept kept) {
        return List.of(kept.locked(), kept.seats(), kept.passHashes());
    }

    /** The lesson is over: it stays in the database as what there is to know of it afterwards, without what let people in. */
    @Override
    public void delete(Lesson lesson) {
        going.delete(lesson);
        handed.remove(lesson);
        hand(lesson, new Change(lesson.kept(), System.currentTimeMillis()));
    }

    /** Hands a lesson to the writer and goes on; called by the one that is alone in the lesson, so the newest is the last. */
    private void hand(Lesson lesson, Change change) {
        if (waiting.put(lesson, change) == null) {
            try {
                writer.execute(() -> write(lesson));
            } catch (RejectedExecutionException e) {
                waiting.remove(lesson);
                LOG.warn("Lesson {} is not written to the database any more: the service is stopping", lesson.code());
            }
        }
    }

    /** On the writer's thread: the lesson as it waits - after the ends that could not be written before. */
    private void write(Lesson lesson) {
        again();
        Change change = waiting.remove(lesson);
        if (change == null) {
            return;
        }
        if (written(lesson, change)) {
            failed.remove(lesson);
        } else {
            // tried again and again: a start anew would take a lesson that ended for one that goes on, and let in who was sent away
            failed.put(lesson, change);
        }
    }

    /** On the writer's thread: what could not be written is tried again, until the first that still cannot. */
    private void again() {
        for (Map.Entry<Lesson, Change> one : List.copyOf(failed.entrySet())) {
            if (waiting.containsKey(one.getKey())) {
                continue; // something newer of it is on its way
            }
            if (!written(one.getKey(), one.getValue())) {
                return; // the database is still away
            }
            failed.remove(one.getKey());
            LOG.info("Lesson {} is written to the database now", one.getValue().kept().code());
        }
    }

    /** Writes the lesson with its passes in one transaction; false, and said in the log, if the database did not take it. */
    private boolean written(Lesson lesson, Change change) {
        Lesson.Kept kept = change.kept();
        try {
            Long[] row = {rows.get(lesson)};
            Set<String> had = stored.getOrDefault(lesson, Set.of());
            db.transaction(transaction -> {
                DSLContext in = transaction.dsl();
                if (row[0] == null) {
                    row[0] = in.insertInto(LESSON)
                            .set(LESSON.CODE, kept.code()).set(LESSON.KEY_HASH, kept.keyHash()).set(LESSON.ROOM, kept.room())
                            .set(LESSON.LOCKED, kept.locked()).set(LESSON.SEATS, kept.seats())
                            .set(LESSON.BEGUN_AT, time(kept.begun())).set(LESSON.TOUCHED_AT, time(kept.touched()))
                            .set(LESSON.MOST, kept.most()).set(LESSON.BOARDS, kept.boards()).set(LESSON.SAID, kept.said())
                            .returning(LESSON.ID).fetchOne(LESSON.ID);
                } else {
                    in.update(LESSON)
                            .set(LESSON.LOCKED, kept.locked()).set(LESSON.SEATS, kept.seats()).set(LESSON.TOUCHED_AT, time(kept.touched()))
                            .set(LESSON.MOST, kept.most()).set(LESSON.BOARDS, kept.boards()).set(LESSON.SAID, kept.said())
                            .where(LESSON.ID.eq(row[0])).execute();
                }
                if (change.ended() != null) {
                    in.update(LESSON).set(LESSON.ENDED_AT, time(change.ended())).set(LESSON.KEY_HASH, "").where(LESSON.ID.eq(row[0])).execute();
                    in.deleteFrom(LESSON_PASS).where(LESSON_PASS.LESSON_ID.eq(row[0])).execute();
                    return;
                }
                for (String pass : kept.passHashes()) {
                    if (!had.contains(pass)) {
                        in.insertInto(LESSON_PASS).set(LESSON_PASS.LESSON_ID, row[0]).set(LESSON_PASS.PASS_HASH, pass).onConflictDoNothing().execute();
                    }
                }
                Set<String> gone = new HashSet<>(had);
                gone.removeAll(kept.passHashes());
                if (!gone.isEmpty()) {
                    in.deleteFrom(LESSON_PASS).where(LESSON_PASS.LESSON_ID.eq(row[0])).and(LESSON_PASS.PASS_HASH.in(gone)).execute();
                }
            });
            // only now, when all of it is in the database: what failed is tried again
            if (change.ended() != null) {
                rows.remove(lesson);
                stored.remove(lesson);
            } else {
                rows.put(lesson, row[0]);
                stored.put(lesson, kept.passHashes());
            }
            return true;
        } catch (RuntimeException e) {
            if (change.ended() != null) {
                LOG.error("The end of lesson {} could not be written to the database; it is tried again", kept.code(), e);
            } else {
                LOG.error("Lesson {} could not be written to the database; it goes on, but a start anew would not know it as it is", kept.code(), e);
            }
            return false;
        }
    }

    /** Waits until what was handed to the writer so far is written, or was tried. */
    void settle() {
        try {
            writer.submit(() -> { }).get(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public int count() {
        return going.count();
    }

    @Override
    public int people() {
        return going.people();
    }

    private static OffsetDateTime time(long millis) {
        return OffsetDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneOffset.UTC);
    }
}
