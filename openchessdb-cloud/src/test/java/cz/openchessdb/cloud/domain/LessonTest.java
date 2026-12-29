package cz.openchessdb.cloud.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The rules of a lesson by themselves: no connection, no service. */
class LessonTest {
    private final Lesson lesson = new Lesson("ABCDEF", "key", "room", 1000);

    @Test
    void theTrainerIsTheFirstOfThePeopleAndEverybodyHasANumberOfTheirOwn() {
        Member anna = lesson.admitTrainer("a", "Anna", 1000);
        Member petr = lesson.admit("p", "Petr", 1100), eva = lesson.admit("e", "Eva", 1200);
        assertEquals(List.of(anna, petr, eva), lesson.members());
        assertEquals(List.of(1, 2, 3), lesson.members().stream().map(Member::id).toList());
        assertTrue(lesson.leads(anna));
        assertFalse(lesson.leads(petr));
        assertFalse(lesson.leads(null));
        assertSame(petr, lesson.member("p").orElseThrow());
        assertSame(eva, lesson.member(3).orElseThrow());
        assertTrue(lesson.member("x").isEmpty() && lesson.member(9).isEmpty());
        assertEquals("p2", petr.videoIdentity());
        assertEquals(1200, lesson.touched());
        // a number is never given to another: one who comes after somebody left gets the next
        lesson.remove(petr, 1300);
        assertEquals(4, lesson.admit("j", "Jan", 1400).id());
        assertEquals(3, lesson.size());
        assertEquals(3, lesson.most(), "the most it had at a time");
        assertThrows(UnsupportedOperationException.class, () -> lesson.members().clear(), "the people are changed through the lesson only");
    }

    @Test
    void aLessonWhoseTrainerGoesWaitsForOne() {
        Member anna = lesson.admitTrainer("a", "Anna", 1000);
        lesson.admit("p", "Petr", 1000);
        lesson.remove(anna, 5000);
        assertNull(lesson.trainer());
        assertEquals(5000, lesson.trainerGone());
        // the trainer back - on another connection, with another number - is the first again
        Member back = lesson.admitTrainer("a2", "Anna", 6000);
        assertSame(back, lesson.trainer());
        assertSame(back, lesson.members().get(0));
        assertEquals(3, back.id());
        assertEquals(0, lesson.trainerGone());
    }

    @Test
    void theWordGoesToOneAndLeavesWithThem() {
        lesson.admitTrainer("a", "Anna", 1000);
        Member petr = lesson.admit("p", "Petr", 1000);
        petr.hand(true);
        lesson.word(petr);
        assertSame(petr, lesson.word());
        assertFalse(petr.hand(), "the hand was heard");
        lesson.word(null);
        assertNull(lesson.word());
        lesson.word(petr);
        lesson.remove(petr, 2000);
        assertNull(lesson.word(), "nobody has the word of one who left");
    }

    @Test
    void aQuestionForgetsWhatWasAnsweredBefore() {
        lesson.admitTrainer("a", "Anna", 1000);
        Member petr = lesson.admit("p", "Petr", 1000), eva = lesson.admit("e", "Eva", 1000);
        assertEquals(0, lesson.ask(true));
        assertTrue(lesson.asking());
        petr.answered(true);
        eva.answered(true);
        assertEquals(2, lesson.ask(false), "how many had answered");
        assertFalse(lesson.asking() || petr.answered() || eva.answered());
    }

    @Test
    void theBoardShownLastIsKeptAndWhatHappensIsCounted() {
        assertNull(lesson.state());
        assertEquals(1000, lesson.begun());
        lesson.show("{one}", 2000);
        lesson.show("{two}", 3000);
        lesson.spoke(4000);
        assertEquals("{two}", lesson.state());
        assertEquals(2, lesson.boards());
        assertEquals(1, lesson.said());
        assertEquals(4000, lesson.touched());
        assertFalse(lesson.locked());
        lesson.lock(true);
        assertTrue(lesson.locked());
        assertEquals(List.of("ABCDEF", "key", "room"), List.of(lesson.code(), lesson.key(), lesson.room()));
    }
}
