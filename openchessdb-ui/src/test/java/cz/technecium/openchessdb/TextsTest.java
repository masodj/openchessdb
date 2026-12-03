package cz.technecium.openchessdb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class TextsTest {
    private static Properties load(String language) throws IOException {
        String file = "messages" + (language.isEmpty() ? "" : "_" + language) + ".properties";
        Properties p = new Properties();
        try (InputStream in = Texts.class.getResourceAsStream(file)) {
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return p;
    }

    @AfterEach
    void backToEnglish() {
        Texts.setLanguage(Locale.ENGLISH);
    }

    @Test
    void everyLanguageHasExactlyTheEnglishKeysAndParameters() throws IOException {
        Properties english = load("");
        assertTrue(english.size() > 150);
        for (Locale language : Texts.LANGUAGES) {
            if (language.equals(Locale.ENGLISH)) {
                continue;
            }
            Properties other = load(language.getLanguage());
            assertEquals(new TreeSet<>(english.stringPropertyNames()), new TreeSet<>(other.stringPropertyNames()),
                    "keys of " + language);
            for (String key : english.stringPropertyNames()) {
                assertEquals(parameters(english.getProperty(key)), parameters(other.getProperty(key)),
                        "parameters of " + key + " in " + language);
                assertFalse(other.getProperty(key).isBlank(), key + " in " + language);
            }
        }
    }

    /** The {n...} placeholders of a pattern, e.g. [0, 1,number,integer]. */
    private static Set<String> parameters(String pattern) {
        Set<String> found = new TreeSet<>();
        Matcher m = Pattern.compile("\\{(\\d+[^}]*)}").matcher(pattern);
        while (m.find()) {
            found.add(m.group(1));
        }
        return found;
    }

    @Test
    void everyPatternIsValid() throws IOException {
        for (String language : new String[] {"", "cs"}) {
            Properties p = load(language);
            for (String key : p.stringPropertyNames()) {
                if (!parameters(p.getProperty(key)).isEmpty()) {
                    new MessageFormat(p.getProperty(key)); // throws on a malformed pattern
                    assertFalse(p.getProperty(key).matches(".*(?<!')'(?!').*"),
                            "a single apostrophe in a pattern swallows text: " + key + " (" + language + ")");
                }
            }
        }
    }

    /** Guards against a typo in a key: such a text would show up as "!key!" only when someone reaches that screen. */
    @Test
    void everyKeyUsedInTheCodeExists() throws IOException {
        Properties english = load("");
        Pattern use = Pattern.compile("\\bt\\(\"([A-Za-z0-9.]+)\"");
        List<String> unknown = new ArrayList<>();
        Set<String> used = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Matcher m = use.matcher(Files.readString(file));
                while (m.find()) {
                    String key = m.group(1);
                    if (key.endsWith(".")) {
                        continue; // a key put together at run time, e.g. "symbol." + n + ".label"
                    }
                    used.add(key);
                    if (!english.containsKey(key)) {
                        unknown.add(key + " in " + file.getFileName());
                    }
                }
            }
        }
        assertEquals(List.of(), unknown);
        assertTrue(used.size() > 120, "keys found in the code: " + used.size());
        Set<String> unused = new TreeSet<>(english.stringPropertyNames());
        unused.removeAll(used);
        unused.removeIf(k -> k.startsWith("symbol.") || k.startsWith("swing."));
        assertEquals(Set.of(), unused, "texts nobody uses");
    }

    @Test
    void switchingLanguagesAndFormatting() {
        Texts.setLanguage(Locale.ENGLISH);
        assertEquals("Save", Texts.t("action.save"));
        assertEquals("my.tby  –  1,234,567 games", Texts.t("status.games", "my.tby", 1234567));
        assertEquals("game 12345", Texts.t("title.game", 12345));
        assertEquals("Open a database (Ctrl+O)", Texts.t("action.db.open.tip", "Ctrl+"));
        assertEquals("!no.such.key!", Texts.t("no.such.key"));

        Texts.setLanguage(Locale.forLanguageTag("cs"));
        assertEquals("Uložit", Texts.t("action.save"));
        assertEquals("my.tby  –  partií: 1 234 567", Texts.t("status.games", "my.tby", 1234567));
        assertEquals("3. kolo", Texts.t("header.round", "3"));
        assertEquals("Čeština", Texts.nameOf(Locale.forLanguageTag("cs")));
        assertEquals("English", Texts.nameOf(Locale.ENGLISH));
    }
}
