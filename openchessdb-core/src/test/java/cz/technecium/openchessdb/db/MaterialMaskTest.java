package cz.technecium.openchessdb.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.db.chess.Board;
import org.junit.jupiter.api.Test;

/** What a mask of material and pattern asks of a position: each part of how it is written, met and not met. */
class MaterialMaskTest {
    private static final String START = Board.START_FEN;
    /** A rook against a knight. */
    private static final String EXCHANGE = "4k1n1/8/8/8/8/8/8/R3K3 w - - 0 1";
    /** A rook and a bishop against a bishop and a knight: the exchange with a minor piece more on either side. */
    private static final String EXCHANGE_AND_MORE = "2b1k1n1/8/8/8/8/8/8/R1B1K3 w - - 0 1";
    /** White's rooks on b7 and d7. */
    private static final String SEVENTH = "6k1/1R1R1ppp/8/8/8/8/5PPP/6K1 w - - 0 1";
    /** Kd3, Pe2 against kf2, pe3. */
    private static final String TRAP = "8/8/8/8/8/3Kp3/4Pk2/8 w - - 0 1";
    private static final String CZECH = "DVSJPBCMKA";

    private static boolean on(String mask, String fen) {
        return MaterialMask.of(mask).on(Board.fromFen(fen), false);
    }

    /** Seen from the other side of the board, the colours changed. */
    private static boolean mirrored(String mask, String fen) {
        return MaterialMask.of(mask).on(Board.fromFen(fen), true);
    }

    private static String unreadable(String mask) {
        return assertThrows(IllegalArgumentException.class, () -> MaterialMask.of(mask), mask).getMessage();
    }

    @Test
    void numbersOfPiecesAreReadAsBefore() {
        assertTrue(on("Q1R2B2N2P8q1r2b2n2p8", START));
        assertTrue(on("Q11 P88, q11; p88", START), "spaces, commas and semicolons may stand between the conditions");
        assertTrue(on("Q01R12L11D11N02P58", START));
        assertFalse(on("Q11 P07", START));
        assertFalse(on("N0", START));
        assertTrue(on("R1 r0", EXCHANGE));
        assertFalse(on("R1 r0", EXCHANGE_AND_MORE.replace("2b1k1n1", "r1b1k1n1")));
        // capital letters are White's
        assertFalse(on("r1 R0", EXCHANGE));
        assertTrue(mirrored("r1 R0", EXCHANGE));
        assertEquals(GamePattern.ENDGAME_LASTING, MaterialMask.of("R1 r0").lasting());
    }

    @Test
    void aMinorPieceTheKingAndAnyPieceHaveLetters() {
        assertTrue(on("M1 m2", EXCHANGE_AND_MORE));
        assertFalse(on("M2", EXCHANGE_AND_MORE));
        assertTrue(on("M0 m1", EXCHANGE));
        assertTrue(on("M4 m4", START), "bishops and knights together");
        assertTrue(on("K1 k1", EXCHANGE));
        assertTrue(on("A3 a3", EXCHANGE_AND_MORE), "the king is a piece");
        assertFalse(on("A2", EXCHANGE_AND_MORE));
        assertTrue(on("A2 a2", EXCHANGE));
    }

    @Test
    void aDifferenceIsHowManyMoreASideHas() {
        assertTrue(on("R+1 m+1", EXCHANGE));
        assertTrue(on("R+1 m+1", EXCHANGE_AND_MORE), "whatever else is on the board");
        assertFalse(on("R1 M0 r0 m1", EXCHANGE_AND_MORE), "which numbers alone do not find");
        assertFalse(on("R+1 m+1", START));
        assertFalse(on("M+1", EXCHANGE_AND_MORE), "Black has more, not White");
        assertFalse(on("m+2", EXCHANGE_AND_MORE));
        assertTrue(on("m+12 R+12", EXCHANGE_AND_MORE), "from one more to two more");
        assertFalse(on("r+1", EXCHANGE_AND_MORE));
        assertTrue(on("P+0 Q+0 q+0", EXCHANGE_AND_MORE), "as many as the other side");
        assertTrue(on("R+0 N+0 P+0", START));
        assertFalse(on("R+0", EXCHANGE));
        // a difference and a number of the same piece are two conditions
        assertTrue(on("R+1 R1 m+1 Q0 q0", EXCHANGE_AND_MORE));
        assertFalse(on("R+1 R2", EXCHANGE_AND_MORE));
        // from the other side of the board it is Black who is up
        assertFalse(on("r+1 M+1", EXCHANGE_AND_MORE));
        assertTrue(mirrored("r+1 M+1", EXCHANGE_AND_MORE));
        assertFalse(mirrored("R+1 m+1", EXCHANGE_AND_MORE));
        // the queen against two rooks, and against three minor pieces
        assertTrue(on("Q+1 r+2", "1r2r1k1/5ppp/8/8/8/8/5PPP/3Q2K1 w - - 0 1"));
        assertTrue(on("Q+1 m+3", "1nb1b1k1/5ppp/8/8/8/8/5PPP/3QR1K1 w - - 0 1"));
        assertFalse(on("Q+1 m+3", "1nb3k1/5ppp/8/8/8/8/5PPP/3QR1K1 w - - 0 1"));
    }

    @Test
    void oppositeBishopsAreOneEachOnSquaresOfDifferentColours() {
        String opposite = "4kb2/8/8/8/8/8/8/4KB2 w - - 0 1", same = "4k1b1/8/8/8/8/8/8/4KB2 w - - 0 1";
        assertTrue(on("O", opposite));
        assertTrue(on("B1 O b1", opposite));
        assertTrue(mirrored("O", opposite));
        assertFalse(on("O", same));
        assertFalse(on("O", "4kb2/8/8/8/8/8/8/3BKB2 w - - 0 1"), "two bishops against one");
        assertFalse(on("O", START));
        assertFalse(on("O", EXCHANGE));
        assertTrue(on("O R1 r1", "r3kb2/8/8/8/8/8/8/R3KB2 w - - 0 1"));
        // the bishops of one colour of squares, counted as before - two of them on the same colour
        assertTrue(on("L2 D0", "4k3/8/8/8/8/8/8/1B2KB2 w - - 0 1"));
        assertFalse(on("L2", "4k3/8/8/8/8/8/8/2B1KB2 w - - 0 1"));
        // seen from the other side of the board, a light square is a dark one
        assertTrue(on("L1 D0", "4k3/8/8/8/8/8/8/4KB2 w - - 0 1"));
        assertTrue(mirrored("d1 l0", "4k3/8/8/8/8/8/8/4KB2 w - - 0 1"));
        assertFalse(mirrored("l1", "4k3/8/8/8/8/8/8/4KB2 w - - 0 1"));
    }

    @Test
    void piecesAreCountedInAZone() {
        assertTrue(on("R2:a-h7", SEVENTH), "a rank");
        assertFalse(on("R2:a-h1", SEVENTH));
        assertFalse(on("R2:a-h6", SEVENTH));
        assertTrue(on("R1:b7", SEVENTH), "a square");
        assertFalse(on("R1:c7", SEVENTH));
        assertTrue(on("R1:a-c7", SEVENTH), "a part of a rank");
        assertTrue(on("R2:b-d7-8", SEVENTH), "a rectangle");
        assertTrue(on("R2:d-b8-7", SEVENTH), "written from either corner");
        assertFalse(on("R2:c-d7-8", SEVENTH));
        assertTrue(on("R0:a-h1-6", SEVENTH));
        assertTrue(on("P1:f2-7", SEVENTH), "a part of a file");
        assertTrue(on("P0:f3-7 p1:f3-7", SEVENTH));
        assertTrue(on("R2:b7,d7", SEVENTH), "several of them");
        assertTrue(on("R2:b7, d7 r0", SEVENTH), "a space may follow the comma");
        assertFalse(on("R1:b7,d7", SEVENTH));
        assertTrue(on("R1:b7 , R1:d7", SEVENTH), "a comma between conditions needs a space before it after a zone");
        assertTrue(on("R2:a-c7,d7 r0:a-h1-8", SEVENTH));
        assertTrue(on("R1:a1-8,b1-8,c1-8", SEVENTH));
        assertTrue(on("R1:b7 R1:d7 R0:c7", SEVENTH), "the same piece again with another zone");
        assertTrue(on("R12:b7 R2", SEVENTH), "and with the whole board");
        assertTrue(on("p3:f-h7 P3:f-h2", SEVENTH));
        // a line from a square to a square: a diagonal, or along a rank or a file
        assertTrue(on("P1:f2-h4", SEVENTH), "f2, g3, h4");
        assertTrue(on("P1:h2-f4", SEVENTH), "h2, g3, f4");
        assertTrue(on("P1:h4-f2", SEVENTH), "from either end");
        assertTrue(on("P0:g3-h4", SEVENTH));
        assertTrue(on("p3:f7-h7", SEVENTH));
        assertTrue(on("R2:b7-d7", SEVENTH));
        assertTrue(on("p1:g5-g8", SEVENTH));
        // a difference in a zone
        assertTrue(on("R+2:a-h7", SEVENTH));
        assertTrue(on("P+0:f-h1-8", SEVENTH));
        assertFalse(on("A+2:a-h7", SEVENTH));
        assertTrue(on("a+1:a-h7", SEVENTH), "three pawns against two rooks");
        // any piece, the king
        assertTrue(on("A2:a-e1-8 a0:a-e1-8", SEVENTH));
        assertTrue(on("K1:g1 k1:g-h8", SEVENTH));
        assertFalse(on("K1:a-f1-8", SEVENTH));
        // from the other side of the board the seventh rank is the second
        assertFalse(on("r2:a-h2", SEVENTH));
        assertTrue(mirrored("r2:a-h2", SEVENTH));
        assertFalse(mirrored("r2:a-h7", SEVENTH));
        assertTrue(mirrored("r1:b2 r1:d2 k1:g8 K1:g1", SEVENTH), "the files stay");
        assertEquals(GamePattern.ENDGAME_LASTING, MaterialMask.of("R2:a-h7").lasting());
    }

    @Test
    void zonesFindPawnStructures() {
        String isolated = "P1:d2-7 P0:c2-7,e2-7";
        assertTrue(on(isolated, "6k1/pp3ppp/8/8/3P4/8/PP3PPP/6K1 w - - 0 1"));
        assertFalse(on(isolated, "6k1/pp3ppp/8/8/3P4/4P3/PP3PPP/6K1 w - - 0 1"), "a pawn beside it");
        assertFalse(on(isolated, "6k1/pp3ppp/8/8/8/8/PP3PPP/6K1 w - - 0 1"), "no pawn there");
        assertFalse(on(isolated + " p0:d2-7", "6k1/pp3ppp/3p4/8/3P4/8/PP3PPP/6K1 w - - 0 1"), "a black pawn before it");
        assertTrue(on(isolated + " p0:d2-7", "6k1/pp3ppp/8/8/3P4/8/PP3PPP/6K1 w - - 0 1"));
        // Black's isolated pawn, as written and as White's from the other side
        assertTrue(on("p1:d2-7 p0:c2-7,e2-7", "6k1/pp3ppp/8/3p4/8/8/PP3PPP/6K1 w - - 0 1"));
        assertTrue(mirrored(isolated, "6k1/pp3ppp/8/3p4/8/8/PP3PPP/6K1 w - - 0 1"));
        // doubled and tripled pawns on a file, wherever they stand on it
        String tripled = "6k1/5p2/5p2/5p2/8/8/8/6K1 w - - 0 1";
        assertTrue(on("p3:f2-7", tripled));
        assertTrue(on("p23:f2-7", tripled));
        assertFalse(on("p2:f2-7", tripled));
        assertFalse(on("p3:e2-7", tripled));
        assertFalse(on("P3:f2-7", tripled));
        assertTrue(mirrored("P3:f2-7", tripled));
        // a passed pawn on the d-file: no black pawn before it on its file or beside it
        String passed = "P1:d5 p0:c-e6-7";
        assertTrue(on(passed, "6k1/pp3ppp/8/3P4/8/8/PP3PPP/6K1 w - - 0 1"));
        assertFalse(on(passed, "6k1/pp2pppp/8/3P4/8/8/PP3PPP/6K1 w - - 0 1"));
    }

    @Test
    void piecesOnSquaresAreAPattern() {
        assertTrue(on("Kd3 Pe2 kf2 pe3", TRAP));
        assertTrue(on("{Kd3 Pe2 kf2 pe3}", TRAP));
        assertTrue(on("{Kd3,Pe2,kf2,pe3}", TRAP));
        assertTrue(on("Kd3Pe2kf2pe3", TRAP), "written together");
        assertFalse(on("Kd3 Pe2 kf2 pe4", TRAP));
        assertFalse(on("kd3 Pe2 Kf2 pe3", TRAP), "the colours count");
        assertFalse(on("Kd3 Ne2", TRAP), "and the kind of piece");
        // what else is on the board does not matter - unless the mask says so
        assertTrue(on("Kd3 Pe2", TRAP));
        assertTrue(on("Kd3 Pe2 A2 a2", TRAP));
        assertFalse(on("Kd3 Pe2 a1", TRAP));
        // a square with nothing on it, any piece, a minor piece
        assertTrue(on("Kd3 _e4 _d2", TRAP));
        assertFalse(on("Kd3 _e3", TRAP));
        assertTrue(on("Ad3 Ae2 af2 ae3", TRAP));
        assertFalse(on("ad3", TRAP));
        assertTrue(on("Mf1", "4k3/8/8/8/8/8/8/4KN2 w - - 0 1"));
        assertTrue(on("Mf1", "4k3/8/8/8/8/8/8/4KB2 w - - 0 1"));
        assertFalse(on("mf1", "4k3/8/8/8/8/8/8/4KN2 w - - 0 1"));
        assertFalse(on("Mf1", "4k3/8/8/8/8/8/8/4KR2 w - - 0 1"));
        assertTrue(on("Qd1 Ra1 Bc1 Ng1 qd8 rh8 bf8 nb8", START));
        // from the other side of the board
        assertFalse(on("kd6 pe7 Kf7 Pe6", TRAP));
        assertTrue(mirrored("kd6 pe7 Kf7 Pe6", TRAP));
        assertFalse(mirrored("Kd3 Pe2 kf2 pe3", TRAP));
        assertTrue(mirrored("kd6 _e5 Af7", TRAP));
        // a pattern counts the moment it is on the board
        assertEquals(0, MaterialMask.of("Kd3 Pe2").lasting());
        assertEquals(0, MaterialMask.of("R1 {Kd3}H").lasting());
    }

    @Test
    void aPatternInBracesMayBeShifted() {
        String mask = "Kd3 Pe2 kf2 pe3";
        String right = "8/8/8/8/8/4Kp2/5Pk1/8 w - - 0 1", rightAndUp = "8/8/8/4Kp2/5Pk1/8/8/8 w - - 0 1", up = "8/8/3Kp3/4Pk2/8/8/8/8 w - - 0 1";
        assertFalse(on("{" + mask + "}", right));
        assertTrue(on("{" + mask + "}H", right));
        assertFalse(on("{" + mask + "}V", right));
        assertTrue(on("{" + mask + "}HV", right));
        assertTrue(on("{" + mask + "}VH", right));
        assertFalse(on("{" + mask + "}H", up));
        assertTrue(on("{" + mask + "}V", up));
        assertFalse(on("{" + mask + "}H", rightAndUp));
        assertFalse(on("{" + mask + "}V", rightAndUp));
        assertTrue(on("{" + mask + "}HV", rightAndUp));
        assertTrue(on("{" + mask + "}HV", TRAP), "and where it is written");
        assertTrue(on("{" + mask + "}HV", "8/8/8/8/8/Kp6/1Pk5/8 w - - 0 1"), "to the left edge");
        assertTrue(on("{" + mask + "}HV", "8/5Kp1/6Pk/8/8/8/8/8 w - - 0 1"), "to the right edge and up");
        assertFalse(on("{" + mask + "}HV", "8/8/8/8/8/3Kp3/4P1k1/8 w - - 0 1"), "the pieces keep their places to each other");
        // nothing goes round the edge of the board: h1 and a2 are not beside each other
        assertTrue(on("{Rg1 Rh1}H", "4k3/8/8/8/8/8/8/RR2K3 w - - 0 1"));
        assertFalse(on("{Rg1 Rh1}H", "4k3/8/8/8/8/8/R7/4K2R w - - 0 1"));
        assertFalse(on("{Ra1 Ra2}V", "4k3/8/8/8/8/8/8/R3K2R w - - 0 1"));
        assertTrue(on("{Ra1 Ra2}HV", "4k3/8/8/8/8/8/7R/4K2R w - - 0 1"));
        // a pawn does not stand on the first or the eighth rank: such a place is none
        assertTrue(on("{Pe2 pe3}V", "4k3/8/4p3/4P3/8/8/8/4K3 w - - 0 1"));
        assertTrue(on("{Pe2 pe3}V", "4k3/4p3/4P3/8/8/8/8/4K3 w - - 0 1"));
        assertTrue(on("{Ae2 ae3}V", "4k3/8/8/8/8/8/4q3/4K3 w - - 0 1"), "other pieces do");
        // an empty square is shifted with the rest
        assertTrue(on("{Kd3 _e3}H", "4k3/8/8/8/8/1K6/8/8 w - - 0 1"));
        assertFalse(on("{Kd3 _e3}H", "4k3/8/8/8/8/1Kp5/8/8 w - - 0 1"));
        // several patterns: each has to be found, each wherever it is
        assertTrue(on("{Kd3 Pe2}HV {kf2}HV", rightAndUp));
        assertFalse(on("{Kd3 Pe2}HV {kf1}H", rightAndUp));
        assertTrue(on("{Kd3 Pe2}HV kg4 R0", rightAndUp), "with pieces that are not shifted, and with numbers");
        assertFalse(on("{Kd3 Pe2}HV kf2", rightAndUp));
        // from the other side of the board
        assertFalse(on("{kd6 pe7 Kf7 Pe6}HV", rightAndUp));
        assertTrue(mirrored("{kd6 pe7 Kf7 Pe6}HV", rightAndUp));
        // in Czech V is a rook: after a brace it is a shift only where the shifts end there
        assertTrue(on("{Kd3}R1:a-h1", "4k3/8/8/8/8/3K4/8/R7 w - - 0 1"));
    }

    @Test
    void numbersInZonesAreShiftedWithAPattern() {
        // tripled pawns on any file
        String tripled = "6k1/5p2/5p2/5p2/8/8/8/6K1 w - - 0 1";
        assertTrue(on("{p3:a2-7}H", tripled));
        assertFalse(on("{p3:a2-7}", tripled), "not shifted, it is the a-file");
        assertFalse(on("p3:a2-7", tripled));
        assertFalse(on("{p3:a2-7}V", tripled));
        assertFalse(on("{P3:a2-7}H", tripled));
        assertTrue(mirrored("{P3:a2-7}H", tripled));
        assertFalse(on("{p3:a2-7}H", START));
        assertTrue(on("{p2:a2-7}H", "6k1/p7/p7/8/8/8/8/6K1 w - - 0 1"), "where it is written");
        assertTrue(on("{p2:a2-7}H", "6k1/7p/7p/8/8/8/8/6K1 w - - 0 1"), "and on the last file");
        // an isolated pawn on any file: the zones that have to be empty go with the one that has the pawn,
        // and beside the a-file and the h-file there is one file only
        String isolated = "{P1:d2-7 P0:c2-7,e2-7}H";
        assertTrue(on(isolated, "6k1/pp3ppp/8/8/3P4/8/PP3PPP/6K1 w - - 0 1"));
        assertTrue(on(isolated, "6k1/5ppp/8/8/P7/8/5PPP/6K1 w - - 0 1"), "on the a-file");
        assertTrue(on(isolated, "6k1/8/8/8/7P/8/8/6K1 w - - 0 1"), "on the h-file");
        assertTrue(on(isolated, "6k1/8/8/8/1P6/8/5PPP/6K1 w - - 0 1"), "on the b-file");
        assertFalse(on(isolated, "6k1/8/8/8/PP6/8/5PPP/6K1 w - - 0 1"));
        assertFalse(on(isolated, START));
        assertFalse(on(isolated, "6k1/5ppp/8/8/p7/8/5PPP/6K1 w - - 0 1"), "Black's");
        assertTrue(mirrored(isolated, "6k1/5ppp/8/8/p7/8/5PPP/6K1 w - - 0 1"));
        // a passed pawn anywhere: written on its lowest square, with all there is before it; shifted up, the
        // zone before it is cut at the edge
        String passed = "{P1:d2 p0:c-e3-7}HV";
        assertTrue(on(passed, "6k1/pp3ppp/8/3P4/8/8/PP3PPP/6K1 w - - 0 1"));
        assertFalse(on(passed, "6k1/pp2pppp/8/3P4/8/8/PP3PPP/6K1 w - - 0 1"), "a pawn beside its way");
        assertFalse(on(passed, "6k1/pp1p1ppp/8/3P4/8/8/PP3PPP/6K1 w - - 0 1"), "a pawn before it");
        assertTrue(on(passed, "6k1/pp6/8/8/7P/8/8/6K1 w - - 0 1"), "on the h-file");
        assertTrue(on(passed, "6k1/pp1P4/8/8/8/8/8/6K1 w - - 0 1"), "on the seventh rank");
        assertFalse(on(passed, "6k1/8/3p4/8/3P4/8/8/6K1 w - - 0 1"));
        assertTrue(on(passed, "6k1/8/8/8/3P4/3p4/8/6K1 w - - 0 1"), "a pawn behind it does not stop it");
        assertFalse(on(passed, START));
        // zones that only have to be empty stay on the board together: a file without a white pawn
        assertFalse(on("{P0:a2-7}H", START));
        assertTrue(on("{P0:a2-7}H", "rnbqkbnr/pppppppp/8/8/8/8/PPPP1PPP/RNBQKBNR w KQkq - 0 1"));
        assertTrue(on("{P0:a2-7 p0:a2-7}H", "rnbqkbnr/pppp1ppp/8/8/8/8/PPPP1PPP/RNBQKBNR w KQkq - 0 1"), "an open file");
        assertFalse(on("{P0:a2-7 p0:a2-7}H", "rnbqkbnr/pppppppp/8/8/8/8/PPPP1PPP/RNBQKBNR w KQkq - 0 1"));
        // with pieces on squares: the king on the first rank with three pawns on the files about it
        assertTrue(on("{Kg1 P3:f-h2}H", "6k1/8/8/8/8/8/5PPP/6K1 w - - 0 1"));
        assertTrue(on("{Kg1 P3:f-h2}H", "6k1/8/8/8/8/8/PPP5/1K6 w - - 0 1"));
        assertFalse(on("{Kg1 P3:f-h2}H", "6k1/8/8/8/8/8/5PPP/1K6 w - - 0 1"));
        assertFalse(on("{Kg1 P3:f-h2}H", "6k1/8/8/8/8/5P2/6PP/6K1 w - - 0 1"));
        // a number without a zone is of the whole board, wherever the pattern is
        assertTrue(on("{Kg1 R1}H", "6k1/8/8/8/8/8/8/RK6 w - - 0 1"));
        assertFalse(on("{Kg1 R0}H", "6k1/8/8/8/8/8/8/RK6 w - - 0 1"));
        // a difference in a zone that is shifted: more pawns than the other side on some three files
        assertTrue(on("{P+2:a-c2-7}H", "6k1/pp3p2/8/8/8/8/PP3PPP/6K1 w - - 0 1"));
        assertFalse(on("{P+2:a-c2-7}H", "6k1/pp3pp1/8/8/8/8/PP4PP/6K1 w - - 0 1"));
        // numbers alone still have to stay for three moves; with a piece on a square the moment counts
        assertEquals(GamePattern.ENDGAME_LASTING, MaterialMask.of("{P3:a2-7}H").lasting());
        assertEquals(0, MaterialMask.of("{Kg1 P3:f-h2}H").lasting());
    }

    @Test
    void whatCannotBeReadIsNamed() {
        assertEquals("x5", unreadable("Q11 x5"));
        assertEquals("5", unreadable("Q11 5"));
        assertEquals("R+", unreadable("R+"));
        assertEquals("R", unreadable("Q1 R"));
        assertEquals("R21", unreadable("R21"), "more at least than at most");
        assertEquals("R2", unreadable("R1 R2"), "the same piece twice");
        assertEquals("R+2", unreadable("R+1 Q1 R+2"));
        assertEquals("R2:a-h7", unreadable("R1:a-h7 R2:a-h7"));
        assertEquals("R2:a-z9", unreadable("R2:a-z9"));
        assertEquals("R2:", unreadable("R2:"));
        assertEquals("R2:a", unreadable("R2:a"));
        assertEquals("R2:a9", unreadable("R2:a9"));
        // after a zone a comma goes on with the zone: a condition after it is not read as one
        assertEquals("P1:d2-7,q0", unreadable("P1:d2-7,q0"));
        assertEquals("P1:d2-7, Q0", unreadable("R1 P1:d2-7, Q0"));
        assertEquals("P1:d2-7,", unreadable("P1:d2-7,"));
        assertEquals("R1:a1-b3 Q1", unreadable("R1:a1-b3 Q1"), "no line");
        assertEquals("{Kd3", unreadable("{Kd3"));
        assertEquals("{Kd3 R1", unreadable("{Kd3 R1"));
        assertEquals("O}", unreadable("{Kd3 O}"), "pieces on squares and numbers stand in braces, nothing else");
        assertEquals("P2:a2", unreadable("{P1:a2 P2:a2}H"), "the same piece twice in one pattern");
        assertEquals("{P1:a2-7", unreadable("R1 {P1:a2-7"));
        assertEquals("{}H", unreadable("Q1 {}H"));
        assertEquals("}", unreadable("Kd3}"));
        assertEquals("Le4", unreadable("Le4"), "a bishop on a square is a bishop");
        assertEquals("Pe8", unreadable("Pe8"), "a pawn on the eighth rank");
        assertEquals("{pe1 Ke3}H", unreadable("Q1 {pe1 Ke3}H R1"));
        assertEquals("o", unreadable("o"));
        assertEquals("Ki3", unreadable("Ki3"));
    }

    @Test
    void theLettersOfPiecesAreThoseOfTheLanguage() {
        String english = MaterialMask.LETTERS;
        assertEquals("Q1 r0l1", MaterialMask.relettered("D1 v0b1", CZECH, english, true));
        assertEquals("D1 v0b1", MaterialMask.relettered("Q1 r0l1", english, CZECH, false));
        assertEquals("Q01R12L11D11N00P05", MaterialMask.relettered("D01V12B11C11J00P05", CZECH, english, true));
        assertEquals("R+1 m+1", MaterialMask.relettered("V+1 m+1", CZECH, english, true));
        assertEquals("B1 O b1", MaterialMask.relettered("S1 O s1", CZECH, english, true));
        // the letters of files are no pieces, though b, c and d are Czech pieces too
        assertEquals("qd3", MaterialMask.relettered("dd3", CZECH, english, true));
        assertEquals("dd3", MaterialMask.relettered("qd3", english, CZECH, false));
        assertEquals("ld1 dc2 qb3", MaterialMask.relettered("bd1 cc2 db3", CZECH, english, true));
        assertEquals("P1:d2-7 P0:c2-7,e2-7", MaterialMask.relettered("P1:d2-7 P0:c2-7,e2-7", CZECH, english, true));
        assertEquals("q1:d1-8,b-c3", MaterialMask.relettered("d1:d1-8,b-c3", CZECH, english, true));
        assertEquals("a1:a1", MaterialMask.relettered("a1:a1", CZECH, english, true));
        assertEquals("R2:a-h7", MaterialMask.relettered("V2:a-h7", CZECH, english, true));
        // H and V after a brace are shifts, and V before it or with a number is the Czech rook
        assertEquals("{Kd3 Pe2 kf2 pe3}HV", MaterialMask.relettered("{Kd3 Pe2 kf2 pe3}HV", CZECH, english, true));
        assertEquals("{Rd3 rb7}HV R2:a-h7", MaterialMask.relettered("{Vd3 vb7}HV V2:a-h7", CZECH, english, true));
        assertEquals("{Kd3}R2:a-h7", MaterialMask.relettered("{Kd3}V2:a-h7", CZECH, english, true));
        assertEquals("{Kd3}V R2", MaterialMask.relettered("{Kd3}V V2", CZECH, english, true));
        assertEquals("_e4 Nf3", MaterialMask.relettered("_e4 Jf3", CZECH, english, true));
        assertEquals("{R2:a-h7 qd3 d0:c2-7}HV", MaterialMask.relettered("{V2:a-h7 dd3 c0:c2-7}HV", CZECH, english, true));
        // a letter that is no piece of the language is refused, or left alone with the rest
        assertEquals("Q1 v0", assertThrows(IllegalArgumentException.class, () -> MaterialMask.relettered("D1 Q1 v0", CZECH, english, true)).getMessage());
        assertEquals("Q1 Q1 v0", MaterialMask.relettered("D1 Q1 v0", CZECH, english, false));
        assertEquals("x5", assertThrows(IllegalArgumentException.class, () -> MaterialMask.relettered("D11 x5", CZECH, english, true)).getMessage());
        // what is wrong otherwise is left to whoever reads the mask
        assertEquals("Q1 5 v0", MaterialMask.relettered("D1 5 v0", CZECH, english, true));
        assertEquals("R21 R21", MaterialMask.relettered("V21 V21", CZECH, english, true));
        assertEquals("Q1 r0l1", GamePattern.reletteredMaterial("D1 v0b1", CZECH, GamePattern.MATERIAL_LETTERS, true));
    }

    /** The masks in the tables of a guide: the first cell of a row, where it is written as code. */
    private static java.util.List<String> masksOf(String guide) throws java.io.IOException {
        java.util.List<String> masks = new java.util.ArrayList<>();
        for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of("..", guide))) {
            java.util.regex.Matcher row = java.util.regex.Pattern.compile("^\\| `([^`]+)` \\|").matcher(line);
            if (row.find()) {
                masks.add(row.group(1));
            }
        }
        return masks;
    }

    @Test
    void everyMaskOfTheGuidesCanBeRead() throws Exception {
        java.util.List<String> english = masksOf("SEARCH.md"), czech = masksOf("SEARCH.cs.md");
        assertTrue(english.size() > 50, "the tables were found: " + english.size());
        for (String mask : english) {
            MaterialMask.of(mask);
        }
        // the Czech guide says the same with the Czech letters
        assertEquals(english, czech.stream().map(mask -> MaterialMask.relettered(mask, CZECH, MaterialMask.LETTERS, true)).toList());
    }

    @Test
    void theExamplesOfTheGuideFindWhatTheySay() {
        String hanging = "P1:c2-7 P1:d2-7 P0:b2-7,e2-7";
        assertTrue(on(hanging, "6k1/pp3ppp/8/8/2PP4/8/P4PPP/6K1 w - - 0 1"));
        assertFalse(on(hanging, "6k1/pp3ppp/8/8/2PP4/4P3/P4PPP/6K1 w - - 0 1"));
        String outpost = "N1:c-f4-5 p0:c-f6-7";
        assertTrue(on(outpost, "6k1/pp4pp/8/3N4/8/8/PP3PPP/6K1 w - - 0 1"));
        assertFalse(on(outpost, "6k1/pp2p1pp/8/3N4/8/8/PP3PPP/6K1 w - - 0 1"));
        assertTrue(on("K1:a-c1-2 k1:f-h7-8", "5rk1/5ppp/8/8/8/8/PPP5/1K1R4 w - - 0 1"));
        assertFalse(on("K1:a-c1-2 k1:f-h7-8", "5rk1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1"));
        assertTrue(on("P+2:a-c2-7", "6k1/p4ppp/8/8/8/8/PPP2PPP/6K1 w - - 0 1"));
        assertFalse(on("P+2:a-c2-7", "6k1/pp3ppp/8/8/8/8/PPP2PPP/6K1 w - - 0 1"));
        assertTrue(on("P19:d2-7", "6k1/8/8/8/3P4/3P4/8/6K1 w - - 0 1"), "at least one");
        assertFalse(on("P19:d2-7", "6k1/8/8/8/4P3/8/8/6K1 w - - 0 1"));
        assertTrue(on("A0:a-h3-6", START));
        assertFalse(on("A0:a-h3-6", "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1"));
        assertTrue(on("B1:a1-h8", "6k1/8/8/8/3B4/8/8/6K1 w - - 0 1"));
        assertFalse(on("B1:a1-h8", "6k1/8/8/8/4B3/8/8/6K1 w - - 0 1"));
        assertTrue(on("Kg1 Rf1 Pf2 Pg2 Ph2", "6k1/8/8/8/8/8/5PPP/5RK1 w - - 0 1"));
        assertTrue(on("{Pe5 pd5 pf5}H", "6k1/8/8/1pPp4/8/8/8/6K1 w - - 0 1"));
        assertFalse(on("{Pe5 pd5 pf5}H", "6k1/8/1pPp4/8/8/8/8/6K1 w - - 0 1"), "on the fifth rank only");
        assertTrue(on("{Pd4 Pd5}HV", "6k1/8/6P1/6P1/8/8/8/6K1 w - - 0 1"));
        assertTrue(on("{Kg1 Pf2 Pg2 Ph2 _f1 _h1}H", "6k1/8/8/8/8/8/PPP5/1K3R2 w - - 0 1"));
        assertFalse(on("{Kg1 Pf2 Pg2 Ph2 _f1 _h1}H", "6k1/8/8/8/8/8/PPP5/1KR5 w - - 0 1"));
        assertTrue(on("{Kd3 Pe2}HV kg8", "6k1/8/8/8/1K6/2P5/8/8 w - - 0 1"));
        assertFalse(on("{Kd3 Pe2}HV kg8", "5k2/8/8/8/1K6/2P5/8/8 w - - 0 1"), "what is outside the braces is not shifted");
        assertTrue(on("L1 D0 l1 d0", "4k1b1/8/8/8/8/8/8/4KB2 w - - 0 1"));
    }
}
