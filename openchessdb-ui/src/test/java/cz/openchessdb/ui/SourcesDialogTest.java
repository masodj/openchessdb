package cz.openchessdb.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cz.openchessdb.source.GameSource;
import cz.openchessdb.source.SourceList;
import org.junit.jupiter.api.Test;

class SourcesDialogTest {
    @Test
    void theDialogSaysWhereTheGamesAreKept() {
        cz.openchessdb.Texts.setLanguage(java.util.Locale.ENGLISH);
        GameSource source = new GameSource(GameSource.Service.LICHESS, "someone", null, null);
        assertEquals("Its database: " + SourceList.database(source).toAbsolutePath(), SourcesDialog.place(source));
        assertEquals("The databases of the sources are kept in " + SourceList.directory().toAbsolutePath(), SourcesDialog.place(null));
    }
}
