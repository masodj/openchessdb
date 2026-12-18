package cz.technecium.openchessdb.db;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NameQueryTest {
    @Test
    void wordsMatchInAnyOrderWhateverSeparatesThem() {
        String name = "Novák, Jan";
        for (String text : new String[] {"Novák, Jan", "Novák,Jan", "novak,jan", "Novak Jan", "jan novak", "  NOVÁK ,  j ",
                "ová", "Nováková".substring(0, 5), "", "  ", ","}) {
            assertTrue(new NameQuery(text).matches(name), text);
        }
        for (String text : new String[] {"Novák, Petr", "Nowak", "Novák,Jana", "x"}) {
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
        assertTrue(new NameQuery("artin").matches("Sobek, Martin"), "a single word is found anywhere");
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
        assertTrue(new NameQuery(",ova").matches("Novák, Jan"));
        assertTrue(new NameQuery(" , ").matches("Novák, Jan"));
    }

    @Test
    void accentsAreIgnoredOnBothSides() {
        assertTrue(new NameQuery("Dvořák").matches("Dvorak, Pavel"));
        assertTrue(new NameQuery("dvorak").matches("DVOŘÁK, Pavel"));
        assertTrue(new NameQuery("Šťastný").matches("Stastny, Milan"));
        assertFalse(new NameQuery("Dvořák").matches("Dvorský, Pavel"));
    }
}
