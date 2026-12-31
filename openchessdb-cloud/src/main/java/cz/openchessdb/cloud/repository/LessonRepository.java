package cz.openchessdb.cloud.repository;

import cz.openchessdb.cloud.domain.Lesson;
import java.util.List;
import java.util.Optional;

/**
 * Where the lessons that are going on are kept. The service of the lessons knows this and nothing
 * of how they are kept: in memory only, or written down in a database as well.
 */
public interface LessonRepository {
    Optional<Lesson> findByCode(String code);

    /** The lesson that the one of the connection is in. */
    Optional<Lesson> findByConnection(String connection);

    List<Lesson> findAll();

    /** Keeps the lesson as it is now: a new one, or one whose people or state changed. */
    void save(Lesson lesson);

    void delete(Lesson lesson);

    /** How many lessons are going on. */
    int count();

    /** How many people are in the lessons. */
    int people();
}
