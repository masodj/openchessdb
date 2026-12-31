package cz.openchessdb.cloud.repository;

import cz.openchessdb.cloud.domain.Lesson;
import cz.openchessdb.cloud.domain.Member;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

/**
 * The lessons in memory: nothing is written to disk, and a lesson is gone with the service. It
 * may be called from many threads and holds none of them up; a lesson is saved and deleted by
 * the one that is alone in it. This is how the lessons are kept unless the
 * service runs with a database (the profile {@code database}, {@link DatabaseLessonRepository}).
 */
@Repository
@Profile("!database")
public class InMemoryLessonRepository implements LessonRepository {
    private final Map<String, Lesson> byCode = new ConcurrentHashMap<>();
    /** The lesson that the one of a connection is in. */
    private final Map<String, Lesson> byConnection = new ConcurrentHashMap<>();
    /** The connections of each lesson as it was saved last: what is to be forgotten when it is saved again. */
    private final Map<Lesson, Set<String>> connections = new ConcurrentHashMap<>();

    @Override
    public Optional<Lesson> findByCode(String code) {
        return Optional.ofNullable(byCode.get(code));
    }

    @Override
    public Optional<Lesson> findByConnection(String connection) {
        return Optional.ofNullable(byConnection.get(connection));
    }

    @Override
    public List<Lesson> findAll() {
        return List.copyOf(byCode.values());
    }

    @Override
    public void save(Lesson lesson) {
        Lesson other = byCode.put(lesson.code(), lesson);
        if (other != null && other != lesson) {
            forget(other, Set.of()); // another lesson had the code
        }
        Set<String> now = new HashSet<>();
        for (Member member : lesson.members()) {
            now.add(member.connection());
            byConnection.put(member.connection(), lesson);
        }
        forget(lesson, now);
        connections.put(lesson, now);
    }

    @Override
    public void delete(Lesson lesson) {
        byCode.remove(lesson.code(), lesson);
        forget(lesson, Set.of());
    }

    /** The connections the lesson was saved with are of it no more, but for those that stay. */
    private void forget(Lesson lesson, Set<String> stay) {
        Set<String> before = connections.remove(lesson);
        if (before != null) {
            for (String connection : before) {
                if (!stay.contains(connection)) {
                    byConnection.remove(connection, lesson);
                }
            }
        }
    }

    @Override
    public int count() {
        return byCode.size();
    }

    @Override
    public int people() {
        return byConnection.size();
    }
}
