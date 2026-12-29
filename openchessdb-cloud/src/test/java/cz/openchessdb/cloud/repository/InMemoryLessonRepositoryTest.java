package cz.openchessdb.cloud.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.openchessdb.cloud.domain.Lesson;
import cz.openchessdb.cloud.domain.Member;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What every keeper of the lessons is to do, on the one in memory. */
class InMemoryLessonRepositoryTest {
    private final LessonRepository lessons = new InMemoryLessonRepository();

    @Test
    void aLessonIsFoundByItsCodeAndByTheConnectionsOfItsPeople() {
        Lesson one = new Lesson("AAAAAA", "k1", "r1", 0), two = new Lesson("BBBBBB", "k2", "r2", 0);
        one.admitTrainer("a", "Anna", 0);
        one.admit("p", "Petr", 0);
        two.admitTrainer("e", "Eva", 0);
        lessons.save(one);
        lessons.save(two);
        assertSame(one, lessons.findByCode("AAAAAA").orElseThrow());
        assertSame(one, lessons.findByConnection("p").orElseThrow());
        assertSame(two, lessons.findByConnection("e").orElseThrow());
        assertTrue(lessons.findByCode("CCCCCC").isEmpty() && lessons.findByConnection("x").isEmpty());
        assertTrue(lessons.findByCode("aaaaaa").isEmpty(), "a code is looked up as it is: how one is written is the matter of the service");
        assertEquals(2, lessons.count());
        assertEquals(3, lessons.people());
        assertEquals(2, lessons.findAll().size());
    }

    @Test
    void whoLeftALessonIsFoundInItNoMoreOnceItIsSaved() {
        Lesson lesson = new Lesson("AAAAAA", "k", "r", 0);
        lesson.admitTrainer("a", "Anna", 0);
        Member petr = lesson.admit("p", "Petr", 0);
        lessons.save(lesson);
        lesson.remove(petr, 1);
        lesson.admit("j", "Jan", 2);
        lessons.save(lesson);
        assertTrue(lessons.findByConnection("p").isEmpty());
        assertSame(lesson, lessons.findByConnection("j").orElseThrow());
        assertEquals(1, lessons.count(), "saved again, it is the same lesson");
        assertEquals(2, lessons.people());
    }

    @Test
    void aDeletedLessonIsGoneWithItsPeople() {
        Lesson gone = new Lesson("AAAAAA", "k", "r", 0), stays = new Lesson("BBBBBB", "k", "r", 0);
        gone.admitTrainer("a", "Anna", 0);
        stays.admitTrainer("e", "Eva", 0);
        lessons.save(gone);
        lessons.save(stays);
        List<Lesson> before = lessons.findAll();
        lessons.delete(gone);
        assertTrue(lessons.findByCode("AAAAAA").isEmpty() && lessons.findByConnection("a").isEmpty());
        assertSame(stays, lessons.findByConnection("e").orElseThrow());
        assertEquals(1, lessons.count());
        assertEquals(1, lessons.people());
        assertEquals(2, before.size(), "what was found before is a list of its own: one can delete while going through it");
        lessons.delete(gone); // again: nothing happens
        assertEquals(1, lessons.count());
    }
}
