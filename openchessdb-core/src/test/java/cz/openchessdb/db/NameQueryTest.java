package cz.openchessdb.db;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NameQueryTest {
    @Test
    void wordsMatchInAnyOrderWhateverSeparatesThem() {
        String name = "Novák, Jan";
        for (String text : new String[] {"Novák, Jan", "Novák,Jan", "novak,jan", "Novak Jan", "jan novak", "  NOVÁK ,  j ",
                "*ová", "Nováková".substring(0, 5), "", "  ", ","}) {
            assertTrue(new NameQuery(text).matches(name), text);
        }
        for (String text : new String[] {"Novák, Petr", "Nowak", "Novák,Jana", "x", "ová"}) {
            assertFalse(new NameQuery(text).matches(name), text);
        }
        assertTrue(new NameQuery(null).matches(name));
    }

    @Test
    void ofSeveralWordsEachBeginsAWordOfTheName() {
        // an initial after the surname: not any r of the other name
        for (String text : new String[] {"sobek,r", "sobek r", "r sobek", "Sobek, Ros", "s r"}) {
            assertTrue(new NameQuery(text).matches("Sobek, Rostislav"), text);
            assertFalse(new NameQuery(text).matches("Sobek, Martin"), text);
        }
        assertFalse(new NameQuery("artin").matches("Sobek, Martin"), "a single word begins a word of the name too");
        assertTrue(new NameQuery("*artin").matches("Sobek, Martin"));
        assertFalse(new NameQuery("sobek artin").matches("Sobek, Martin"));
        assertFalse(new NameQuery("sobek s").matches("Sobek, Martin"), "two words are not the same word of the name twice");
        assertTrue(new NameQuery("s so").matches("Sobek, Sofie"), "whichever of them is tried first");
        // a word of a name begins after anything that is not a letter
        assertTrue(new NameQuery("Vachier-Lagrave, Maxime").matches("Vachier-Lagrave, Maxime"));
        assertTrue(new NameQuery("lagrave m").matches("Vachier-Lagrave, Maxime"));
        assertTrue(new NameQuery("novak j.").matches("Novak,J."));
        // and at a capital letter inside it; a number is found anywhere
        assertTrue(new NameQuery("shane luke").matches("McShane, Luke"));
        assertTrue(new NameQuery("firmian n").matches("DeFirmian, Nick"));
        assertFalse(new NameQuery("hane luke").matches("McShane, Luke"));
        assertTrue(new NameQuery("open 19").matches("Prague Open 2019"));
        assertTrue(new NameQuery("u16 praha").matches("Praha U16"));
        // a comma before a single word does not make it two
        assertTrue(new NameQuery(",nova").matches("Novák, Jan"));
        assertTrue(new NameQuery(" , ").matches("Novák, Jan"));
    }

    @Test
    void aSingleWordBeginsAWordOfTheName() {
        for (String text : new String[] {"Navara", "navar", "NAVARA", "d", "david"}) {
            assertTrue(new NameQuery(text).matches("Navara, David"), text);
        }
        assertTrue(new NameQuery("navara").matches("Navara"), "a name without a first name");
        assertTrue(new NameQuery("navara").matches("Navaratham, K"));
        assertFalse(new NameQuery("navara").matches("Kanavaris, G"));
        assertTrue(new NameQuery("wch").matches("PCA-Wch (London)"));
        assertTrue(new NameQuery("19").matches("Prague Open 2019"), "a number is found anywhere");
    }

    @Test
    void aSingleWordOfAnEventOrAPlaceMayBeInsideAWord() {
        assertTrue(new NameQuery("bundesliga", true).matches("Schachbundesliga 2019"));
        assertFalse(new NameQuery("bundesliga", false).matches("Schachbundesliga 2019"));
        assertFalse(new NameQuery("bundesliga 2019", true).matches("Schachbundesliga 2019"), "of several words each begins one");
        assertFalse(new NameQuery("\"bundesliga\"", true).matches("Schachbundesliga 2019"));
        assertFalse(new NameQuery("b?ndesliga", true).matches("Schachbundesliga 2019"));
    }

    @Test
    void starsAndQuestionMarksStandForLetters() {
        assertTrue(new NameQuery("*navar").matches("Kanavaris, G"));
        assertTrue(new NameQuery("*navar*").matches("Kanavaris, G"));
        assertTrue(new NameQuery("Kor*no?").matches("Kortschnoj, Viktor"));
        assertTrue(new NameQuery("Kor*no?").matches("Korchnoi, Viktor"));
        assertFalse(new NameQuery("Kor*no?").matches("Korneev, Oleg"));
        assertFalse(new NameQuery("Kor*no?").matches("Korchno"), "a question mark is a letter that is there");
        assertFalse(new NameQuery("k*r").matches("Kos, Viktor"), "a star stays inside one word of the name");
        assertTrue(new NameQuery("k?r v").matches("Kortschnoj, Viktor"));
        assertTrue(new NameQuery("?ovak").matches("Nowak, Jan") == false && new NameQuery("?ovak").matches("Novak, Jan"));
        assertTrue(new NameQuery("*").matches("Novak, Jan"), "a star alone is no condition");
        assertTrue(new NameQuery("*ova j").matches("Novák, Jan"));
    }

    @Test
    void aWordInQuotationMarksIsAWholeWordOfTheName() {
        for (String text : new String[] {"\"Navara\"", "'navara'", "\u2018Navara\u2018", "\u201eNavara\u201c", "\"navara\" d", "\"navara, david\""}) {
            assertTrue(new NameQuery(text).matches("Navara, David"), text);
            assertFalse(new NameQuery(text).matches("Navaratham, David"), text);
        }
        assertFalse(new NameQuery("\"navar\"").matches("Navara, David"));
        assertTrue(new NameQuery("\"nav*\"").matches("Navara, David"));
        assertTrue(new NameQuery("o'brien").matches("O'Brien, Pat"), "an apostrophe inside a name is no quotation mark");
        assertTrue(new NameQuery("\"navara").matches("Navara, David"), "a mark that is not closed");
    }

    @Test
    void accentsAreIgnoredOnBothSides() {
        assertTrue(new NameQuery("Dvořák").matches("Dvorak, Pavel"));
        assertTrue(new NameQuery("dvorak").matches("DVOŘÁK, Pavel"));
        assertTrue(new NameQuery("Šťastný").matches("Stastny, Milan"));
        assertFalse(new NameQuery("Dvořák").matches("Dvorský, Pavel"));
    }
}
