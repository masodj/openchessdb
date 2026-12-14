package cz.technecium.openchessdb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.Rectangle;
import java.util.List;
import org.junit.jupiter.api.Test;

class WindowPlaceTest {
    private static final Rectangle SCREEN = new Rectangle(0, 0, 1920, 1080);
    /** A second screen to the left of the first one. */
    private static final Rectangle LEFT = new Rectangle(-1600, 0, 1600, 900);

    @Test
    void thePlaceIsWrittenAndReadAgain() {
        WindowPlace place = new WindowPlace(new Rectangle(-1500, 40, 1280, 900), true);
        assertEquals("-1500,40,1280,900,1", place.text());
        assertEquals(place, WindowPlace.parse(place.text()));
        assertEquals(new WindowPlace(10, 20, 800, 600, false), WindowPlace.parse(" 10, 20,800,600,0 "));
        for (String wrong : new String[] {null, "", "1,2,3", "a,b,c,d,e", "10,20,0,600,0", "10,20,800,-5,1", "1,2,3,4,5,6"}) {
            assertNull(WindowPlace.parse(wrong), String.valueOf(wrong));
        }
    }

    @Test
    void theWindowComesBackWhereItWasIfItCanBeSeenThere() {
        Rectangle window = new Rectangle(200, 100, 1280, 900);
        assertEquals(window, WindowPlace.fit(window, List.of(SCREEN)));
        // on a second screen, with coordinates below zero
        Rectangle onLeft = new Rectangle(-1500, 0, 1280, 880);
        assertEquals(onLeft, WindowPlace.fit(onLeft, List.of(SCREEN, LEFT)));

        // the screen it was on is gone: it is placed anew
        assertNull(WindowPlace.fit(onLeft, List.of(SCREEN)));
        assertNull(WindowPlace.fit(new Rectangle(200, 5000, 1280, 900), List.of(SCREEN)));
        // only a corner of its title would be seen
        assertNull(WindowPlace.fit(new Rectangle(1900, 100, 1280, 900), List.of(SCREEN)));
        // not a size to work in
        assertNull(WindowPlace.fit(new Rectangle(200, 100, 150, 80), List.of(SCREEN)));
    }

    @Test
    void theWindowIsBroughtOntoItsScreenAndIsNotLargerThanIt() {
        // it hangs over the right and the lower edge: moved in
        assertEquals(new Rectangle(640, 180, 1280, 900), WindowPlace.fit(new Rectangle(1000, 400, 1280, 900), List.of(SCREEN)));
        // remembered on a larger screen
        assertEquals(new Rectangle(0, 0, 1920, 1080), WindowPlace.fit(new Rectangle(100, 50, 2500, 1400), List.of(SCREEN)));
        // across two screens: it goes to the one that has more of its title
        assertEquals(new Rectangle(-1280, 0, 1280, 800), WindowPlace.fit(new Rectangle(-1000, 0, 1280, 800), List.of(SCREEN, LEFT)));
    }
}
