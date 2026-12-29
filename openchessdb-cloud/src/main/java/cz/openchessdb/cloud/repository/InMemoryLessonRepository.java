package cz.openchessdb.cloud.repository;

import cz.openchessdb.cloud.domain.Lesson;
import cz.openchessdb.cloud.domain.Member;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/**
 * The lessons in memory: nothing is written to disk, and a lesson is gone with the service. The
 * service of the lessons calls it one at a time.
 */
@Repository
public class InMemoryLessonRepository implements LessonRepository {
    private final Map<String, Lesson> byCode = new HashMap<>();
    /** The code of the lesson that the one of a connection is in. */
    private final Map<String, String> byConnection = new HashMap<>();

    @Override
    public synchronized Optional<Lesson> findByCode(String code) {
        return Optional.ofNullable(byCode.get(code));
    }

    @Override
    public synchronized Optional<Lesson> findByConnection(String connection) {
        return Optional.ofNullable(byConnection.get(connection)).map(byCode::get);
    }

    @Override
    public synchronized List<Lesson> findAll() {
        return List.copyOf(byCode.values());
    }

    @Override
    public synchronized void save(Lesson lesson) {
        byCode.put(lesson.code(), lesson);
        byConnection.values().removeIf(lesson.code()::equals);
        for (Member member : lesson.members()) {
            byConnection.put(member.connection(), lesson.code());
        }
    }

    @Override
    public synchronized void delete(Lesson lesson) {
        byCode.remove(lesson.code());
        byConnection.values().removeIf(lesson.code()::equals);
    }

    @Override
    public synchronized int count() {
        return byCode.size();
    }

    @Override
    public synchronized int people() {
        return byConnection.size();
    }
}
