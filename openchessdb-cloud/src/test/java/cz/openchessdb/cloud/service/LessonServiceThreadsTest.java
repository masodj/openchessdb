package cz.openchessdb.cloud.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.openchessdb.cloud.config.LessonProperties;
import cz.openchessdb.cloud.repository.InMemoryLessonRepository;
import cz.openchessdb.cloud.repository.LessonRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/** The lessons called from many threads at once, the way the connections call them. */
class LessonServiceThreadsTest {
    private final LessonRepository repository = new InMemoryLessonRepository();
    private final Map<String, List<LessonMessage>> mail = new ConcurrentHashMap<>();
    /** Called with every message before it is kept: a test may hold one up. */
    private volatile Consumer<LessonEvent.Mail> onMail = sent -> { };
    private final LessonService lessons = new LessonService(repository,
            new LessonProperties(50, 500, 3000, Duration.ofMinutes(5), Duration.ofHours(12), 60, Duration.ofSeconds(3),
                    DataSize.ofKilobytes(256), 256, Duration.ofSeconds(25), Duration.ofSeconds(75), 2, 100),
            new SimpleMeterRegistry(), new VideoAccess() {
                @Override
                public boolean on() {
                    return false;
                }

                @Override
                public String url() {
                    return "";
                }

                @Override
                public boolean studentsPublish() {
                    return false;
                }

                @Override
                public String token(String room, String identity, String name, boolean publish, long now) {
                    return "";
                }
            }, event -> {
                if (event instanceof LessonEvent.Mail sent) {
                    onMail.accept(sent);
                    mail.computeIfAbsent(sent.connection(), key -> new CopyOnWriteArrayList<>()).add(sent.message());
                }
            });

    private String begin(String trainer) {
        lessons.create(trainer, "Anna", 0);
        return assertInstanceOf(LessonMessage.Created.class, mail.get(trainer).get(0)).code();
    }

    @Test
    void aLessonDoesNotWaitForAnother() throws Exception {
        String slow = begin("slow-trainer");
        begin("quick-trainer");
        lessons.join("quick-student", mail.get("quick-trainer").get(0) instanceof LessonMessage.Created made ? made.code() : "", "Petr", 0);
        // what one lesson has for its people is held up: a connection that does not take it, say
        CountDownLatch held = new CountDownLatch(1), let = new CountDownLatch(1);
        onMail = sent -> {
            if (sent.connection().startsWith("slow")) {
                held.countDown();
                try {
                    let.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<?> stuck = threads.submit(() -> lessons.join("slow-student", slow, "Jan", 0));
            assertTrue(held.await(10, TimeUnit.SECONDS));
            // the other lesson goes on meanwhile, and a new one begins
            threads.submit(() -> {
                lessons.state("quick-trainer", "{\"fen\":\"on\"}", 1);
                lessons.create("third-trainer", "Eva", 1);
            }).get(10, TimeUnit.SECONDS);
            assertTrue(mail.get("quick-student").contains(new LessonMessage.State("{\"fen\":\"on\"}")));
            assertEquals(3, lessons.count());
            assertTrue(!stuck.isDone(), "the lesson that is held up still is");
            let.countDown();
            stuck.get(10, TimeUnit.SECONDS);
        }
        assertEquals(5, lessons.people());
    }

    @Test
    void manyLessonsAtOnceEachInItsOrder() throws Exception {
        int threads = 8, rounds = 150;
        AtomicBoolean going = new AtomicBoolean(true);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads + 1)) {
            Future<?> tidying = pool.submit(() -> {
                while (going.get()) {
                    lessons.tidy(1); // ends none: it looks at each while the others change them
                }
            });
            List<Future<?>> all = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                String who = "t" + t + "-";
                all.add(pool.submit(() -> {
                    for (int round = 0; round < rounds; round++) {
                        String trainer = who + round + "-trainer", first = who + round + "-first", second = who + round + "-second";
                        String code = begin(trainer);
                        lessons.join(first, code, "Petr", 0);
                        lessons.join(second, code, "Jan", 0);
                        lessons.state(trainer, "{}", 0);
                        lessons.chat(first, "hello", 0);
                        lessons.hand(second, true);
                        lessons.left(second, 0);
                        lessons.end(trainer, 0);
                        // each got what happened in the lesson, in its order
                        List<LessonMessage> got = mail.remove(first);
                        assertInstanceOf(LessonMessage.Joined.class, got.get(0));
                        assertInstanceOf(LessonMessage.Ended.class, got.get(got.size() - 1));
                        assertEquals(1, got.stream().filter(LessonMessage.State.class::isInstance).count());
                        assertEquals(3, got.stream().filter(LessonMessage.People.class::isInstance).count(), "the first, the second, the second gone");
                        assertInstanceOf(LessonMessage.Ended.class, mail.remove(trainer).getLast());
                        mail.remove(second);
                    }
                }));
            }
            for (Future<?> one : all) {
                one.get(60, TimeUnit.SECONDS);
            }
            going.set(false);
            tidying.get(10, TimeUnit.SECONDS);
        }
        assertEquals(0, lessons.count());
        assertEquals(0, lessons.people());
    }
}
