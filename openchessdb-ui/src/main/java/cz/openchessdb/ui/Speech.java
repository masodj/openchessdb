package cz.openchessdb.ui;

import static cz.openchessdb.Texts.t;

import cz.openchessdb.Texts;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Says the moves of a game that plays by itself, with the voice the system has: "say" on a Mac,
 * the speech of Windows through PowerShell, speech-dispatcher or espeak on Linux. Nothing of it
 * comes with the application. The moves are said in the language of the application if the
 * system has a voice for it, in English otherwise. Whatever goes wrong, the game plays on in silence.
 */
final class Speech {
    private static final Logger LOG = LoggerFactory.getLogger(Speech.class);
    private static final Pattern MOVE = Pattern.compile("^([KQRBN])?([a-h])?([1-8])?(x)?([a-h])([1-8])(?:=([QRBN]))?");
    /** After a failure nothing is said for so long: a system without a voice is not asked at every move. */
    private static final long SILENCE_MILLIS = 60_000;
    /** No sentence takes longer than this; a voice that hangs is cut off. */
    private static final long LONGEST_SECONDS = 20;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "speech");
        thread.setDaemon(true);
        return thread;
    });

    /** What says a move given as SAN, with the result of the game if it ends there; done when it was said. Tests put their own here. */
    static BiFunction<String, String, CompletableFuture<Void>> speaker = Speech::speak;

    private static volatile long silentUntil;
    private static volatile Process speaking;
    /** The PowerShell of Windows, kept for the next sentence: starting one takes a second. */
    private static Process shell;
    private static Writer toShell;
    private static BufferedReader fromShell;
    /** Whether the system has a voice for the language of the application; null until it is known. */
    private static Boolean ownVoice;
    private static String macVoice;
    /** The voice the user chose did not speak: not tried again until another is chosen or the language changes. */
    private static boolean chosenVoiceFailed;
    /** The language the voice was looked for, and the shell of Windows started for. */
    private static String voiceLanguage;
    private static volatile boolean noVoiceToTell;
    private static int generation;

    private Speech() {}

    static boolean on() {
        try {
            return GamePane.autoplayPrefs().getBoolean("autoplay.speak", false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    static void setOn(boolean on) {
        try {
            GamePane.autoplayPrefs().putBoolean("autoplay.speak", on);
        } catch (RuntimeException e) {
            // for nothing then
        }
        silentUntil = 0; // asked for anew: tried anew
    }

    // --- the voice the user chose ---

    /** Names of voices are passed to programs: only what a name is made of. */
    private static final Pattern VOICE_NAME = Pattern.compile("[\\p{L}\\p{N} ._()\\-]{1,80}");

    /** The voice the user chose for a language, or null while the first one of the language is taken. */
    static String chosenVoice(String language) {
        try {
            String name = GamePane.autoplayPrefs().get("autoplay.voice." + language, "");
            return VOICE_NAME.matcher(name).matches() ? name : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Takes a voice for a language; null goes back to the first one of the language. */
    static void setVoice(String language, String name) {
        try {
            if (name == null || !VOICE_NAME.matcher(name).matches()) {
                GamePane.autoplayPrefs().remove("autoplay.voice." + language);
            } else {
                GamePane.autoplayPrefs().put("autoplay.voice." + language, name);
            }
        } catch (RuntimeException e) {
            // for nothing then
        }
        silentUntil = 0;
        WORKER.execute(() -> voiceLanguage = null); // looked for anew at the next sentence
    }

    /**
     * The voices the system has for a language, by name; empty where they cannot be listed, as on
     * Linux. Asks the system, which takes a moment: not for the thread of the window.
     */
    static List<String> voices(String language) {
        java.util.List<String> names = new java.util.ArrayList<>();
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            Process list;
            Pattern line;
            if (os.contains("mac")) {
                list = new ProcessBuilder("say", "-v", "?").redirectErrorStream(true).start();
                line = Pattern.compile("^(.+?)\\s+(" + Pattern.quote(language) + ")_[A-Z]{2}\\s+#");
            } else if (os.contains("win")) {
                list = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command",
                        "[Console]::OutputEncoding = [System.Text.Encoding]::UTF8; Add-Type -AssemblyName System.Speech; "
                        + "foreach ($v in (New-Object System.Speech.Synthesis.SpeechSynthesizer).GetInstalledVoices()) { if ($v.Enabled) { "
                        + "[Console]::Out.WriteLine($v.VoiceInfo.Name + '|' + $v.VoiceInfo.Culture.TwoLetterISOLanguageName) } }")
                        .redirectErrorStream(true).start();
                line = Pattern.compile("^(.+)\\|(" + Pattern.quote(language) + ")$");
            } else {
                return names;
            }
            list.getOutputStream().close();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(list.getInputStream(), StandardCharsets.UTF_8))) {
                for (String l = in.readLine(); l != null; l = in.readLine()) {
                    Matcher m = line.matcher(l.trim());
                    if (m.find() && VOICE_NAME.matcher(m.group(1).trim()).matches() && !names.contains(m.group(1).trim())) {
                        names.add(m.group(1).trim());
                    }
                }
            }
            list.waitFor(10, TimeUnit.SECONDS);
        } catch (IOException | InterruptedException | RuntimeException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            LOG.info("The voices of the system could not be listed: {}", e.toString());
        }
        return names;
    }

    /** True once, when the moves are said in English because the system has no voice for the language of the application. */
    static boolean tellNoVoice() {
        boolean tell = noVoiceToTell;
        noVoiceToTell = false;
        return tell;
    }

    /** Says a move, see {@link #speaker}. */
    static CompletableFuture<Void> say(String san, String result) {
        try {
            return speaker.apply(san, result);
        } catch (RuntimeException e) {
            return CompletableFuture.completedFuture(null);
        }
    }

    /** Cuts off what is being said. */
    static void stop() {
        synchronized (Speech.class) {
            generation++;
        }
        Process p = speaking;
        if (p != null) {
            p.destroy();
        }
    }

    /**
     * A move in words, from its SAN: "knight f 3", "e takes d 5", "queen takes d 8, check",
     * "castles kingside". Empty for what is no move.
     *
     * @param english in English whatever the language of the application
     */
    static String words(String san, boolean english) {
        if (san == null) {
            return "";
        }
        String ending = san.contains("#") ? ", " + (english ? "checkmate" : t("speech.mate"))
                : san.contains("+") ? ", " + (english ? "check" : t("speech.check")) : "";
        if (san.startsWith("O-O-O") || san.startsWith("0-0-0")) {
            return (english ? "castles queenside" : t("speech.long")) + ending;
        }
        if (san.startsWith("O-O") || san.startsWith("0-0")) {
            return (english ? "castles kingside" : t("speech.short")) + ending;
        }
        Matcher m = MOVE.matcher(san);
        if (!m.find()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        if (m.group(1) != null) {
            text.append(piece(m.group(1).charAt(0), english)).append(' ');
        }
        if (m.group(2) != null) {
            text.append(m.group(2)).append(' ');
        }
        if (m.group(3) != null) {
            text.append(m.group(3)).append(' ');
        }
        if (m.group(4) != null) {
            text.append(english ? "takes" : t("speech.takes")).append(' ');
        }
        text.append(m.group(5)).append(' ').append(m.group(6));
        if (m.group(7) != null) {
            text.append(", ").append(piece(m.group(7).charAt(0), english));
        }
        return text + ending;
    }

    /** The result of a game in words, from the tag of PGN; empty if it has none. */
    static String resultWords(String result, boolean english) {
        return switch (result == null ? "" : result) {
            case "1-0" -> english ? "White wins" : t("speech.white");
            case "0-1" -> english ? "Black wins" : t("speech.black");
            case "1/2-1/2" -> english ? "draw" : t("speech.draw");
            default -> "";
        };
    }

    private static String piece(char letter, boolean english) {
        return switch (letter) {
            case 'K' -> english ? "king" : t("speech.king");
            case 'Q' -> english ? "queen" : t("speech.queen");
            case 'R' -> english ? "rook" : t("speech.rook");
            case 'B' -> english ? "bishop" : t("speech.bishop");
            default -> english ? "knight" : t("speech.knight");
        };
    }

    private static CompletableFuture<Void> speak(String san, String result) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        // without a screen - in a build - nothing is said, as nothing is played
        if (System.currentTimeMillis() < silentUntil || java.awt.GraphicsEnvironment.isHeadless()) {
            done.complete(null);
            return done;
        }
        int mine;
        synchronized (Speech.class) {
            mine = generation;
        }
        String language = Texts.language().getLanguage();
        WORKER.execute(() -> {
            try {
                synchronized (Speech.class) {
                    if (mine != generation) {
                        return; // stopped before its turn came
                    }
                }
                if (!language.equals(voiceLanguage)) {
                    // the language of the application changed: the voice found for the other one is not the one to use
                    voiceLanguage = language;
                    chosenVoiceFailed = false;
                    ownVoice = null;
                    macVoice = null;
                    closeShell();
                }
                String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                if (os.contains("win")) {
                    windows(san, result, language);
                } else if (os.contains("mac")) {
                    mac(san, result, language);
                } else {
                    linux(san, result, language);
                }
            } catch (Throwable e) { // no voice, no program for it, no sound: the game plays on in silence
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                silentUntil = System.currentTimeMillis() + SILENCE_MILLIS;
                closeShell();
                LOG.info("Moves are not said for a while: {}", e.toString());
            } finally {
                speaking = null;
                done.complete(null);
            }
        });
        return done;
    }

    /** The sentence for a move: in the language of the application if the system has a voice for it. */
    private static String sentence(String san, String result, boolean english) {
        String move = words(san, english), end = resultWords(result, english);
        return move.isEmpty() ? end : end.isEmpty() ? move : move + ". " + end;
    }

    private static void noOwnVoice(String language) {
        if (!"en".equals(language)) {
            noVoiceToTell = true;
            LOG.info("The system has no voice for '{}': the moves are said in English", language);
        }
    }

    /** @throws IOException if the program is not there, or ran and failed - unless it was cut off, which is no failure */
    private static void run(List<String> command) throws IOException, InterruptedException {
        int before;
        synchronized (Speech.class) {
            before = generation;
        }
        Process p = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        speaking = p;
        p.getOutputStream().close();
        if (!p.waitFor(LONGEST_SECONDS, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            return;
        }
        boolean cutOff;
        synchronized (Speech.class) {
            cutOff = before != generation;
        }
        if (p.exitValue() != 0 && !cutOff) {
            throw new IOException(command.get(0) + " failed with " + p.exitValue());
        }
    }

    private static void mac(String san, String result, String language) throws IOException, InterruptedException {
        boolean chosen = false;
        if (ownVoice == null && chosenVoice(language) != null && !chosenVoiceFailed) {
            macVoice = chosenVoice(language); // the one the user chose
            ownVoice = true;
            chosen = true;
        }
        if (ownVoice == null) {
            // "Zuzana    cs_CZ    # ...": the first voice of the language
            Process list = new ProcessBuilder("say", "-v", "?").redirectErrorStream(true).start();
            list.getOutputStream().close();
            Pattern line = Pattern.compile("^(.+?)\\s+(" + Pattern.quote(language) + ")_[A-Z]{2}\\s+#");
            try (BufferedReader in = new BufferedReader(new InputStreamReader(list.getInputStream(), StandardCharsets.UTF_8))) {
                for (String l = in.readLine(); l != null; l = in.readLine()) {
                    Matcher m = line.matcher(l);
                    if (macVoice == null && m.find()) {
                        macVoice = m.group(1).trim();
                    }
                }
            }
            list.waitFor(5, TimeUnit.SECONDS);
            ownVoice = macVoice != null;
            if (!ownVoice) {
                noOwnVoice(language);
            }
        }
        String text = sentence(san, result, !ownVoice);
        if (!text.isEmpty()) {
            try {
                run(ownVoice ? List.of("say", "-v", macVoice, text) : List.of("say", text));
            } catch (IOException e) {
                if (chosenVoiceFailed || !chosen && !(ownVoice && macVoice.equals(chosenVoice(language)))) {
                    throw e; // also when the voice was looked for anew already: once is enough
                }
                // the voice the user chose is gone from the system: the first one of the language then, looked for anew
                LOG.info("The chosen voice {} does not speak: {}", macVoice, e.toString());
                chosenVoiceFailed = true;
                ownVoice = null;
                macVoice = null;
                mac(san, result, language);
            }
        }
    }

    private static void linux(String san, String result, String language) throws IOException, InterruptedException {
        // a voice for the language is taken for granted: espeak has one for most
        ownVoice = true;
        String text = sentence(san, result, false);
        if (text.isEmpty()) {
            return;
        }
        try {
            run(List.of("spd-say", "-w", "-l", language, text));
        } catch (IOException noDispatcher) {
            try {
                run(List.of("espeak-ng", "-v", language, text));
            } catch (IOException noEspeakNg) {
                run(List.of("espeak", "-v", language, text));
            }
        }
    }

    /** The script of the PowerShell that speaks: says whether it has a voice for the language, then a line "done" for every line it was given and has said. */
    static String windowsScript(String language) {
        return windowsScript(language, null);
    }

    /** @param voice the voice the user chose, taken if the system has it; null for the first one of the language */
    static String windowsScript(String language, String voice) {
        String two = language.matches("[a-z]{2}") ? language : "en";
        String named = voice != null && VOICE_NAME.matcher(voice).matches()
                ? "try { $s.SelectVoice('" + voice + "'); $has = $true } catch { }; " : "";
        return "[Console]::InputEncoding = [System.Text.Encoding]::UTF8; "
                + "Add-Type -AssemblyName System.Speech; "
                + "$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; $has = $false; "
                + named
                + "if (-not $has) { foreach ($v in $s.GetInstalledVoices()) { if ($v.Enabled -and $v.VoiceInfo.Culture.TwoLetterISOLanguageName -eq '" + two + "') "
                + "{ $s.SelectVoice($v.VoiceInfo.Name); $has = $true; break } } }; "
                + "if ($has) { [Console]::Out.WriteLine('voice') } else { [Console]::Out.WriteLine('novoice') }; "
                + "while (($l = [Console]::In.ReadLine()) -ne $null) { $s.Speak($l); [Console]::Out.WriteLine('done') }";
    }

    private static void windows(String san, String result, String language) throws IOException {
        if (shell == null || !shell.isAlive()) {
            shell = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", windowsScript(language, chosenVoice(language)))
                    .redirectErrorStream(true).start();
            toShell = new OutputStreamWriter(shell.getOutputStream(), StandardCharsets.UTF_8);
            fromShell = new BufferedReader(new InputStreamReader(shell.getInputStream(), StandardCharsets.UTF_8));
            String first = fromShell.readLine();
            if (first == null) {
                throw new IOException("the speech of Windows did not start");
            }
            ownVoice = first.trim().equals("voice");
            if (!ownVoice) {
                noOwnVoice(language);
            }
        }
        String text = sentence(san, result, !ownVoice);
        if (text.isEmpty()) {
            return;
        }
        speaking = shell; // cutting it off ends the shell; the next sentence starts another
        toShell.write(text.replace('\n', ' ').replace('\r', ' ') + "\n");
        toShell.flush();
        String answer = fromShell.readLine(); // a line when the sentence is said; none when the shell is gone
        if (answer == null) {
            closeShell();
        }
    }

    private static void closeShell() {
        Process p = shell;
        shell = null;
        if (p != null) {
            p.destroy();
        }
    }
}
