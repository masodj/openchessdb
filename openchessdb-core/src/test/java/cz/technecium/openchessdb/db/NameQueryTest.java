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
    void accentsAreIgnoredOnBothSides() {
        assertTrue(new NameQuery("Dvořák").matches("Dvorak, Pavel"));
        assertTrue(new NameQuery("dvorak").matches("DVOŘÁK, Pavel"));
        assertTrue(new NameQuery("Šťastný").matches("Stastny, Milan"));
        assertFalse(new NameQuery("Dvořák").matches("Dvorský, Pavel"));
    }
}
