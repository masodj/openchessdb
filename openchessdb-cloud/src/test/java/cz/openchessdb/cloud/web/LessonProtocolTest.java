package cz.openchessdb.cloud.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import cz.openchessdb.cloud.service.LessonMessage;
import cz.openchessdb.cloud.service.LessonService;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The lines of the wire: what a client's line asks of the service, and how a message of the service is written. */
class LessonProtocolTest {
    private final LessonService lessons = mock(LessonService.class);

    private void receive(String line) {
        assertTrue(LessonProtocol.receive(lessons, "c", line, 5), line);
    }

    @Test
    void aLineOfAClientIsAThingToDoInTheService() {
        receive("create Anna Q");
        verify(lessons).create("c", "", "Anna Q", 5);
        receive("resume ABCDEF KEY Anna Q");
        verify(lessons).resume("c", "ABCDEF", "KEY", "Anna Q", 5);
        receive("join abcdef Petr P");
        verify(lessons).join("c", "abcdef", "Petr P", 5);
        receive("rejoin abcdef PASS Petr P");
        verify(lessons).rejoin("c", "abcdef", "PASS", "Petr P", 5);
        receive("state {\"pgn\":\"1. e4 e5\"} and more");
        verify(lessons).state("c", "{\"pgn\":\"1. e4 e5\"} and more", 5);
        receive("chat Dobrý den, jak se máte?");
        verify(lessons).chat("c", "Dobrý den, jak se máte?", 5);
        receive("hand on");
        verify(lessons).hand("c", true);
        receive("word 3");
        verify(lessons).word("c", 3);
        receive("move 0,1 e2e4");
        verify(lessons).move("c", "0,1 e2e4");
        receive("ask on");
        verify(lessons).ask("c", true);
        receive("answer 0 g1f3");
        verify(lessons).answer("c", "0 g1f3");
        receive("kick 2");
        verify(lessons).kick("c", 2, 5);
        receive("lock on");
        verify(lessons).lock("c", true);
        receive("video");
        verify(lessons).video("c", 5);
        receive("end");
        verify(lessons).end("c", 5);
        verifyNoMoreInteractions(lessons);
    }

    @Test
    void whatIsMissingOrIsNoNumberIsReadAsNothing() {
        receive("resume ABCDEF");
        verify(lessons).resume("c", "ABCDEF", "", "", 5);
        receive("join ABCDEF");
        verify(lessons).join("c", "ABCDEF", "", 5);
        receive("create");
        verify(lessons).create("c", "", "", 5);
        receive("hand off");
        receive("hand");
        receive("hand maybe");
        verify(lessons, org.mockito.Mockito.times(3)).hand("c", false);
        receive("lock  on ");
        verify(lessons).lock("c", true);
        // a number that is none is 0, which nobody has: the word is taken back, nobody is sent away
        receive("word");
        receive("word seven");
        verify(lessons, org.mockito.Mockito.times(2)).word("c", 0);
        receive("kick 99999999999999999999");
        verify(lessons).kick("c", 0, 5);
        verifyNoMoreInteractions(lessons);
    }

    @Test
    void whatIsNotUnderstoodIsNotDone() {
        for (String line : List.of("dance", "", " create Anna", "CREATE Anna", "created ABCDEF k r", "error flood")) {
            assertFalse(LessonProtocol.receive(lessons, "c", line, 5), line);
        }
        verifyNoMoreInteractions(lessons);
    }

    @Test
    void aMessageOfTheServiceIsALineForAClient() {
        assertEquals("created ABCDEF key room", LessonProtocol.line(new LessonMessage.Created("ABCDEF", "key", "room")));
        assertEquals("joined ABCDEF room", LessonProtocol.line(new LessonMessage.Joined("ABCDEF", "room")));
        assertEquals("pass PASS", LessonProtocol.line(new LessonMessage.Pass("PASS")));
        assertEquals("state {\"a\": 1}", LessonProtocol.line(new LessonMessage.State("{\"a\": 1}")));
        assertEquals("chat Anna N\tDobrý den", LessonProtocol.line(new LessonMessage.Chat("Anna N", "Dobrý den")));
        assertEquals("ended", LessonProtocol.line(new LessonMessage.Ended()));
        assertEquals("people *Anna N\tPetr\tEva", LessonProtocol.line(new LessonMessage.People(List.of(
                new LessonMessage.Person("Anna N", true), new LessonMessage.Person("Petr", false), new LessonMessage.Person("Eva", false)))));
        assertEquals("people", LessonProtocol.line(new LessonMessage.People(List.of())));
        assertEquals("seats 2 1:t 2:h 3:w 4:a 5:hwa 6:-", LessonProtocol.line(new LessonMessage.Seats(2, List.of(
                new LessonMessage.Seat(1, true, false, false, false), new LessonMessage.Seat(2, false, true, false, false),
                new LessonMessage.Seat(3, false, false, true, false), new LessonMessage.Seat(4, false, false, false, true),
                new LessonMessage.Seat(5, false, true, true, true), new LessonMessage.Seat(6, false, false, false, false)))));
        assertEquals("move 3 0,1 e2e4", LessonProtocol.line(new LessonMessage.Move(3, "0,1 e2e4")));
        assertEquals("asking on", LessonProtocol.line(new LessonMessage.Asking(true)));
        assertEquals("asking off", LessonProtocol.line(new LessonMessage.Asking(false)));
        assertEquals("answer 4 0 g1f3", LessonProtocol.line(new LessonMessage.Answer(4, "0 g1f3")));
        assertEquals("locked on", LessonProtocol.line(new LessonMessage.Locked(true)));
        assertEquals("locked off", LessonProtocol.line(new LessonMessage.Locked(false)));
        assertEquals("video livekit aa.bb.cc", LessonProtocol.line(new LessonMessage.Video("livekit", "aa.bb.cc")));
        assertEquals("error kicked", LessonProtocol.line(new LessonMessage.Refused("kicked")));
    }
}
