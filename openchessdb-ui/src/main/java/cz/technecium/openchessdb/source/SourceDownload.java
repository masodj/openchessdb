package cz.technecium.openchessdb.source;

import cz.technecium.openchessdb.db.ChessDatabase;
import cz.technecium.openchessdb.db.ImportResult;
import cz.technecium.openchessdb.db.chess.Chess960;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Downloads the games of a source that are not in its database yet and adds them to it. The games
 * come as PGN: from Lichess as one stream from the oldest game to the newest, from Chess.com month
 * by month, from The Week in Chess issue by issue. A file at an address of the user's own is PGN,
 * a ChessBase database or archive, or a zip of those. What was downloaded is remembered next to the database, so that the next download asks
 * only for what is new, and a download that was cancelled goes on where it stopped.
 *
 * <p>Both servers want one request at a time, so this never sends two at once.
 */
public final class SourceDownload {
    /** Told how the download is getting on; called on the thread that runs it. */
    public interface Listener {
        /** So many new games were received so far. */
        void received(int games);

        /** New games were added to the database: its list can show them. */
        void stored();

        /** The server asked for a pause; the download goes on by itself after so many seconds. */
        void waiting(int seconds);
    }

    /**
     * @param added     games added to the database
     * @param variants  games left out because they are of a chess variant the database cannot hold
     * @param rejected  games the database did not accept
     * @param cancelled true if the download was stopped before the end
     */
    public record Result(int added, int variants, int rejected, boolean cancelled) {}

    /** The server knows no player of that name. */
    public static final class UnknownPlayerException extends IOException {
        private static final long serialVersionUID = 1L;

        UnknownPlayerException(String user) {
            super(user);
        }
    }

    /** The server answered with an error that is not "no such thing". */
    private static final class StatusException extends IOException {
        private static final long serialVersionUID = 1L;

        StatusException(String message) {
            super(message);
        }
    }

    /** The addresses of the servers; tests point them at a server of their own. */
    static String lichess = "https://lichess.org";
    static String chessCom = "https://api.chess.com";
    static String twic = "https://theweekinchess.com";
    /** So many of the latest issues of The Week in Chess are downloaded when the source names no issue to start with. */
    static final int RECENT_ISSUES = 10;
    /** A file of games in an issue is not longer than this, unpacked; the issues of today have some 6 MB. */
    private static final int ISSUE_AT_MOST = 256 << 20;
    private static final Pattern ISSUE = Pattern.compile("twic(\\d{3,5})g\\.zip");
    /** How long to wait when a server says it has had too many requests; Lichess asks for a minute. */
    static int pauseSeconds = 60;

    private static final long DAY = 24L * 60 * 60 * 1000;
    private static final int PAUSES_AT_MOST = 5;
    /** So many games are added to the database at once. */
    private static final int BATCH = 250;
    private static final Pattern TAG = Pattern.compile("^\\[(\\w+)\\s+\"(.*)\"\\]\\s*$");
    private static final Pattern MONTH = Pattern.compile("/games/(\\d{4})/(\\d{2})\"");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu.MM.dd");

    private final GameSource source;
    private final ChessDatabase db;
    private final Listener listener;
    private final String userAgent;
    /** One client for all requests of the application: it keeps threads and connections of its own. */
    static final HttpClient CLIENT = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20)).build();
    private final Set<String> known = new HashSet<>();
    private final Properties state = new Properties();

    private final StringBuilder batch = new StringBuilder();
    private final List<String> batchNames = new ArrayList<>();
    private int batchGames;
    private long newestInBatch;

    private volatile boolean cancelled;
    private volatile String title = "";
    private volatile int missing;
    private volatile InputStream open;
    private int received;
    private int added;
    private int variants;
    private int rejected;

    /**
     * @param db      the database of the source, see {@link SourceList#database}
     * @param version the application's version, to tell the server who is asking; may be null
     */
    public SourceDownload(GameSource source, ChessDatabase db, String version, Listener listener) {
        this.source = source;
        this.db = db;
        this.listener = listener;
        this.userAgent = version == null ? "OpenChessDB" : "OpenChessDB/" + version;
    }

    /** Stops the download as soon as possible; the games received so far stay. May be called from any thread. */
    public void cancel() {
        cancelled = true;
        InputStream in = open;
        if (in != null) {
            try {
                in.close(); // ends a read that waits for the server
            } catch (IOException | RuntimeException e) {
                // it ends at the next game then
            }
        }
    }

    public GameSource source() {
        return source;
    }

    /** How many files the source's page linked to were not there. */
    public int missingFiles() {
        return missing;
    }

    /** What the server calls the source, if the download learned that; otherwise an empty text. */
    public String title() {
        return title;
    }

    /**
     * Downloads what is new and returns when that is done or the download was cancelled.
     *
     * @throws UnknownPlayerException if the server knows no such player
     * @throws IOException            if the server cannot be reached or answers with an error
     */
    public Result run() throws IOException {
        Files.createDirectories(SourceList.directory());
        loadMemory();
        try {
            switch (source.service()) {
                case LICHESS -> lichess();
                case CHESS_COM -> chessCom();
                case CHESS_CZ -> chessCz();
                case CHESS_RESULTS -> chessResults();
                case TWIC -> twic();
                case URL -> address();
            }
        } catch (IOException | RuntimeException e) {
            if (!cancelled) {
                keepBatch(); // what arrived before the failure is not lost
                throw e;
            }
        }
        if (!cancelled) {
            store();
        } else {
            keepBatch();
        }
        return new Result(added, variants, rejected, cancelled);
    }

    private void keepBatch() {
        try {
            store();
        } catch (IOException | RuntimeException e) {
            // the database is closed or broken: these games come again with the next download
        }
    }

    // --- the servers ---

    /**
     * One request for everything from the newest game known on, oldest first, so that a part of it
     * is worth keeping. Lichess counts a game by the time it started and leaves out games still
     * being played, so a game that started before the newest one known may have ended since. For
     * that the request reaches a day back, and a second one asks for correspondence games - the
     * only ones that last longer - of more than a year back. Games known already are passed over.
     */
    private void lichess() throws IOException {
        String games = lichess + "/api/games/user/" + source.user() + "?sort=dateAsc&opening=true";
        String since = state.getProperty("since");
        if (since == null) {
            try (InputStream in = get(games)) {
                read(in);
            }
            return;
        }
        long newest = Long.parseLong(since);
        try (InputStream in = get(games + "&since=" + (newest - DAY))) {
            read(in);
        }
        if (cancelled) {
            return;
        }
        store(); // before the second request: what it brings is older and must not hold the first one's games back
        try (InputStream in = get(games + "&perfType=correspondence&since=" + (newest - 400 * DAY))) {
            read(in);
        }
    }

    /** The list of the months with games, then one request for each month from the last one downloaded on. */
    private void chessCom() throws IOException {
        String player = chessCom + "/pub/player/" + source.user().toLowerCase(Locale.ROOT) + "/games/";
        String list;
        try (InputStream in = get(player + "archives")) {
            list = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Set<String> months = new TreeSet<>();
        Matcher m = MONTH.matcher(list);
        while (m.find()) {
            months.add(m.group(1) + "/" + m.group(2));
        }
        // the last month downloaded may have got more games since, so it is asked for again
        String from = state.getProperty("month", "");
        for (String month : months) {
            if (cancelled) {
                return;
            }
            if (month.compareTo(from) < 0) {
                continue;
            }
            try (InputStream in = get(player + month + "/pgn")) {
                read(in);
            } catch (UnknownPlayerException e) {
                throw new IOException(source.service().title() + ": HTTP 404 (" + month + ")"); // the player exists: the list came
            }
            if (cancelled) {
                return;
            }
            store();
            state.setProperty("month", month);
            saveState();
        }
    }

    /**
     * The PGN files attached to the competition's page, each read again only if it changed. Some
     * competitions get a file for every round, others one file that grows, and some both: a game
     * that is in the database already is recognised by its players, date and moves.
     */
    private void chessCz() throws IOException {
        String address = ChessCz.site + "/soutez/" + source.user() + "/";
        String page;
        try (InputStream in = request(address, "text/html", null).body()) {
            page = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        title = ChessCz.title(page);
        for (String file : ChessCz.pgnFiles(page, address)) {
            if (cancelled) {
                return;
            }
            HttpResponse<InputStream> response;
            try {
                response = request(file, "*/*", state.getProperty("etag." + file));
            } catch (UnknownPlayerException e) {
                missing++; // the page links to a file that is not there: the others are still worth having
                continue;
            }
            if (response == null) {
                continue; // the same file as last time
            }
            String pgn;
            try (InputStream in = response.body()) {
                pgn = ChessCz.decode(in.readAllBytes());
            }
            read(new BufferedReader(new StringReader(pgn)));
            if (cancelled) {
                return;
            }
            store();
            String etag = response.headers().firstValue("ETag").orElse(null);
            if (etag != null) {
                state.setProperty("etag." + file, etag);
                saveState();
            }
        }
    }

    /**
     * The games of a tournament on chess-results.com, round by round: its page of games lists the
     * rounds that have games, and its form sends those of the rounds asked for as a PGN file. A
     * round is asked for again only when the number of its games changed.
     */
    private void chessResults() throws IOException {
        String number = source.user();
        try (InputStream in = request(ChessResults.tournamentPage(number), "text/html", null).body()) {
            title = ChessResults.title(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        // the site passes the visitor on to one of its servers: the form is sent to where the page came from
        HttpResponse<InputStream> response = request(ChessResults.gamesPage(number), "text/html", null);
        String address = response.uri().toString();
        String page;
        try (InputStream in = response.body()) {
            page = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        java.util.Map<Integer, Integer> rounds = ChessResults.rounds(page, number);
        java.util.Map<String, String> form = ChessResults.form(page);
        if (title.isEmpty() && rounds.isEmpty()) {
            throw new UnknownPlayerException(number); // neither a name nor games: no such tournament
        }
        if (form == null) {
            // not the page it used to be: better said than taken for a tournament without games
            throw new IOException(source.service().title() + ": the page of games has no form for the PGN file");
        }
        if (rounds.isEmpty()) {
            return; // a tournament whose games nobody published, or not yet
        }
        for (java.util.Map.Entry<Integer, Integer> round : rounds.entrySet()) {
            if (cancelled) {
                return;
            }
            String key = "round." + round.getKey(), games = round.getValue().toString();
            if (games.equals(state.getProperty(key))) {
                continue; // as many games as last time
            }
            form.put(ChessResults.FROM, round.getKey().toString());
            form.put(ChessResults.TO, round.getKey().toString());
            HttpResponse<InputStream> file = request(address, "*/*", null, null, ChessResults.encode(form));
            String pgn;
            try (InputStream in = file.body()) {
                pgn = ChessCz.decode(in.readAllBytes());
            }
            int inFile = 0;
            for (Matcher m = Pattern.compile("(?m)^\\[Event ").matcher(pgn); m.find();) {
                inFile++;
            }
            if (file.headers().firstValue("Content-Disposition").isEmpty() || inFile == 0) {
                missing++; // the page again in place of the file, or a file without games: the form was not taken
                continue;
            }
            read(new BufferedReader(new StringReader(pgn)));
            if (cancelled) {
                return;
            }
            store();
            if (inFile >= round.getValue()) { // a file that is short of games is asked for again next time
                state.setProperty(key, games);
                saveState();
            }
        }
    }

    /**
     * The issues of The Week in Chess, one packed PGN file each, from the one after the last issue
     * downloaded up to the latest the site lists. The first download starts at the issue the source
     * names, or a few issues back. An issue the site does not have is passed over, but counts as
     * done only once a later one came: the latest may just not be there yet. Only the names of the games of an issue not read to its end are
     * kept: an issue that is done is never asked for again.
     */
    private void twic() throws IOException {
        String page;
        try (InputStream in = request(twic + "/twic", "text/html", null).body()) {
            page = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (UnknownPlayerException e) {
            throw new IOException(source.service().title() + ": HTTP 404");
        }
        int latest = 0;
        Matcher m = ISSUE.matcher(page);
        while (m.find()) {
            latest = Math.max(latest, Integer.parseInt(m.group(1)));
        }
        if (latest == 0) {
            throw new IOException(source.service().title() + ": the page lists no issues");
        }
        String done = state.getProperty("issue");
        int asked = Integer.parseInt(source.user());
        int from = done != null ? Integer.parseInt(done) + 1
                : asked == 0 ? Math.max(GameSource.FIRST_ISSUE, latest - RECENT_ISSUES + 1) : asked;
        for (int issue = from; issue <= latest && !cancelled; issue++) {
            try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(
                    request(twic + "/zips/twic" + issue + "g.zip", "application/zip", null).body())) {
                for (java.util.zip.ZipEntry entry; !cancelled && (entry = zip.getNextEntry()) != null;) {
                    if (!entry.getName().toLowerCase(Locale.ROOT).endsWith(".pgn")) {
                        continue;
                    }
                    byte[] bytes = zip.readNBytes(ISSUE_AT_MOST + 1);
                    if (bytes.length > ISSUE_AT_MOST) {
                        throw new IOException(source.service().title() + ": issue " + issue + " is too long");
                    }
                    read(new BufferedReader(new StringReader(ChessCz.decode(bytes, java.nio.charset.Charset.forName("windows-1252")))));
                }
            } catch (UnknownPlayerException e) {
                missing++; // an issue the site does not have: the later ones are still worth having
                continue;
            }
            if (cancelled) {
                return;
            }
            store();
            state.setProperty("issue", Integer.toString(issue));
            saveState();
            Files.deleteIfExists(SourceList.knownGamesFile(source));
            known.clear();
        }
    }

    // --- a file at an address ---

    /** So many bytes may a file at an address have, and so many more what is unpacked from it. */
    static long fileAtMost = 2L << 30;
    private static final Set<String> CHESSBASE = Set.of("cbh", "cbg", "cba", "cbp", "cbt", "cbc", "cbj");
    /** The files of a ChessBase database in the newer format, by their endings. */
    private static final Set<String> CHESSBASE_2 = Set.of("2cbh", "2cbg", "2cba", "2lid");
    private long room;

    /**
     * The file at the address, read again only if the server says it changed: PGN, a ChessBase
     * archive (.cbv), a ChessBase database given by its .cbh or .2cbh file - the other files of it are
     * taken from beside it - or a zip with any of these. What the file is shows in its first bytes; only
     * the header file of a database is known by its name. A game that is in the database already is recognised by its
     * players, date and moves, so a file that grows adds only what is new.
     */
    private void address() throws IOException {
        HttpResponse<InputStream> response = request(source.user(), "*/*", state.getProperty("etag"), state.getProperty("modified"));
        if (response == null) {
            return; // the same file as last time
        }
        room = fileAtMost;
        Path dir = Files.createTempDirectory("openchessdb-source");
        try {
            String path = String.valueOf(URI.create(source.user()).getRawPath());
            boolean modern = path.toLowerCase(Locale.ROOT).endsWith(".2cbh");
            boolean cbh = modern || path.toLowerCase(Locale.ROOT).endsWith(".cbh");
            Path file = dir.resolve(modern ? "database.2cbh" : cbh ? "database.cbh" : "download");
            try (InputStream in = response.body()) {
                save(in, file);
            }
            if (cancelled) {
                return;
            }
            byte[] head;
            try (InputStream in = Files.newInputStream(file)) {
                head = in.readNBytes(4);
            }
            room = fileAtMost; // for what is unpacked
            if (head.length == 4 && head[0] == 'P' && head[1] == 'K' && head[2] == 3 && head[3] == 4) {
                zip(file, dir);
            } else if (cbh) {
                beside(path, dir, modern);
                chessBase(file);
            } else if (head.length >= 2 && head[0] == 8 && head[1] == 0) {
                archive(file, dir);
            } else {
                pgn(file);
            }
            if (cancelled) {
                return;
            }
            store();
            // what the server calls this content, or when it says the file changed last: either lets it say "the same" next time
            state.remove("etag");
            state.remove("modified");
            response.headers().firstValue("ETag").ifPresent(etag -> state.setProperty("etag", etag));
            response.headers().firstValue("Last-Modified").filter(date -> date.matches("[\\x20-\\x7e]{1,60}"))
                    .ifPresent(date -> state.setProperty("modified", date));
            saveState();
        } finally {
            try (java.util.stream.Stream<Path> files = Files.walk(dir)) {
                for (Path p : files.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(p);
                }
            } catch (IOException | RuntimeException e) {
                // what cannot be removed is left to the system's own cleaning
            }
        }
    }

    private void save(InputStream in, Path file) throws IOException {
        try (java.io.OutputStream out = Files.newOutputStream(file)) {
            byte[] buffer = new byte[1 << 16];
            for (int n; !cancelled && (n = in.read(buffer)) >= 0;) {
                room -= n;
                if (room < 0) {
                    throw new IOException(source + ": the file is too long");
                }
                out.write(buffer, 0, n);
            }
        }
    }

    /** The other files of a ChessBase database whose header file is at the address: the same name with another ending. */
    private void beside(String path, Path dir, boolean modern) throws IOException {
        String address = source.user();
        String header = modern ? "2cbh" : "cbh", moves = modern ? "2cbg" : "cbg";
        int at = address.indexOf(path) + path.length() - header.length(); // where the ending is
        boolean capitals = Character.isUpperCase(address.charAt(address.indexOf(path) + path.length() - 1));
        for (String ending : modern ? CHESSBASE_2 : CHESSBASE) {
            if (ending.equals(header) || cancelled) {
                continue;
            }
            String url = address.substring(0, at) + (capitals ? ending.toUpperCase(Locale.ROOT) : ending)
                    + address.substring(at + header.length());
            boolean there;
            try {
                HttpResponse<InputStream> response = request(url, "*/*", null);
                try (InputStream in = response.body()) {
                    // some servers answer for what they do not have with a page that says so
                    there = !response.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT).startsWith("text/html");
                    if (there) {
                        save(in, dir.resolve("database." + ending));
                    }
                }
            } catch (UnknownPlayerException e) {
                there = false;
            } catch (StatusException e) {
                if (ending.equals(moves)) {
                    throw e;
                }
                there = false; // some servers refuse what they do not have instead of saying it is not there
            }
            if (!there && ending.equals(moves)) {
                throw new IOException(source + ": the file with the moves (." + moves + ") is not beside the ." + header + " file");
            }
            // a database need not have the others
        }
    }

    /** The files of games in a zip: each folder of it into a directory of its own, then read by what they are. */
    private void zip(Path file, Path dir) throws IOException {
        List<Path> found = new ArrayList<>();
        java.util.Map<String, Path> folders = new java.util.HashMap<>();
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file.toFile())) {
            for (java.util.zip.ZipEntry entry : java.util.Collections.list(zip.entries())) {
                String whole = entry.getName().replace('\\', '/');
                int slash = whole.lastIndexOf('/');
                String name = whole.substring(slash + 1), folder = whole.substring(0, slash + 1);
                int dot = name.lastIndexOf('.');
                String ending = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
                if (cancelled || entry.isDirectory() || dot < 1 || name.indexOf(':') >= 0
                        || !(CHESSBASE.contains(ending) || CHESSBASE_2.contains(ending) || ending.equals("pgn") || ending.equals("cbv"))) {
                    continue;
                }
                Path into = folders.get(folder);
                if (into == null) {
                    into = Files.createTempDirectory(dir, "zip");
                    folders.put(folder, into);
                }
                Path unpacked = into.resolve(name);
                try (InputStream in = zip.getInputStream(entry)) {
                    save(in, unpacked);
                }
                if (ending.equals("pgn") || ending.equals("cbv") || ending.equals("cbh") || ending.equals("2cbh")) {
                    found.add(unpacked);
                }
            }
        }
        for (Path f : found) {
            if (cancelled) {
                return;
            }
            String name = f.getFileName().toString().toLowerCase(Locale.ROOT);
            if (name.endsWith(".pgn")) {
                pgn(f);
            } else if (name.endsWith(".cbv")) {
                archive(f, dir);
            } else {
                chessBase(f);
            }
        }
    }

    private void archive(Path cbv, Path dir) throws IOException {
        try (java.nio.channels.FileChannel channel = java.nio.channels.FileChannel.open(cbv)) {
            for (var member : cz.technecium.openchessdb.db.cbh.CbvArchive.members(channel)) {
                room -= member.size(); // unpacking stops at the length a member states
                if (room < 0) {
                    throw new IOException(source + ": the file is too long");
                }
            }
        }
        chessBase(cz.technecium.openchessdb.db.cbh.CbvArchive.unpackDatabase(cbv, Files.createTempDirectory(dir, "cbv")));
    }

    /** The games of a ChessBase database; its texts that are not UTF-8 are read in the encoding of the source. */
    private void chessBase(Path cbh) throws IOException {
        var progress = new cz.technecium.openchessdb.db.cbh.CbhDatabase.Progress();
        try (var database = cz.technecium.openchessdb.db.cbh.CbhDatabase.open(cbh, source.charset());
                BufferedReader games = new BufferedReader(database.pgnReader(progress))) {
            read(games);
        }
        rejected += (int) progress.failed();
    }

    /** A PGN file whose encoding nobody states: UTF-8 if it is valid UTF-8, otherwise the encoding of the source. */
    private void pgn(Path file) throws IOException {
        java.nio.charset.Charset charset = StandardCharsets.UTF_8;
        try (java.io.Reader all = new InputStreamReader(new java.io.BufferedInputStream(Files.newInputStream(file)),
                StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT))) {
            char[] buffer = new char[1 << 16];
            while (!cancelled && all.read(buffer) >= 0) {
                // only whether it can be read matters
            }
        } catch (java.nio.charset.CharacterCodingException e) {
            charset = source.charset();
        }
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(Files.newInputStream(file), charset))) {
            lines.mark(1);
            if (lines.read() != 0xfeff) {
                lines.reset(); // no mark of the byte order in front
            }
            read(lines);
        }
    }

    /** Asks for the address and returns the answer's content; waits and asks again if the server wants a pause. */
    private InputStream get(String url) throws IOException {
        return request(url, "application/x-chess-pgn", null).body();
    }

    /**
     * @param etag what the server called the content the last time, or null
     * @return the answer, or null if the content is still the one of that name
     */
    private HttpResponse<InputStream> request(String url, String accept, String etag) throws IOException {
        return request(url, accept, etag, null);
    }

    /** @param modified when the server said the content changed last, as it said it, or null */
    private HttpResponse<InputStream> request(String url, String accept, String etag, String modified) throws IOException {
        return request(url, accept, etag, modified, null);
    }

    /** @param form the fields of a form to send to the address, encoded; null to ask for what is at the address */
    private HttpResponse<InputStream> request(String url, String accept, String etag, String modified, byte[] form) throws IOException {
        for (int pauses = 0;; pauses++) {
            if (cancelled) {
                throw new IOException("cancelled");
            }
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(2))
                    .header("User-Agent", userAgent).header("Accept", accept);
            if (etag != null) {
                builder.header("If-None-Match", etag);
            }
            if (modified != null) {
                builder.header("If-Modified-Since", modified);
            }
            HttpRequest request = form == null ? builder.GET().build()
                    : builder.header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofByteArray(form)).build();
            HttpResponse<InputStream> response;
            try {
                response = CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted", e);
            }
            int status = response.statusCode();
            if (status == 200) {
                open = response.body();
                if (cancelled) {
                    open.close();
                    throw new IOException("cancelled");
                }
                return response;
            }
            response.body().close();
            if (status == 304 && (etag != null || modified != null)) {
                return null;
            }
            if (status == 404) {
                throw new UnknownPlayerException(source.user());
            }
            if (status != 429 || pauses == PAUSES_AT_MOST) {
                throw new StatusException(source.service().title() + ": HTTP " + status);
            }
            listener.waiting(pauseSeconds);
            for (int tenths = pauseSeconds * 10; tenths > 0 && !cancelled; tenths--) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", e);
                }
            }
        }
    }

    // --- the games ---

    /** Takes the PGN apart into games and passes each on. */
    private void read(InputStream in) throws IOException {
        read(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)));
    }

    private void read(BufferedReader lines) throws IOException {
        StringBuilder game = new StringBuilder();
        boolean moves = false; // the game in the making has text after its tags
        String line;
        while (!cancelled && (line = lines.readLine()) != null) {
            boolean tag = TAG.matcher(line).matches();
            if (tag && moves) {
                game(game.toString());
                game.setLength(0);
                moves = false;
            } else if (!tag && !line.isBlank()) {
                moves = true;
            }
            game.append(line).append('\n');
        }
        if (!cancelled && !game.toString().isBlank()) {
            game(game.toString());
        }
    }

    private void game(String pgn) throws IOException {
        String name = null, link = null, site = null, variant = null, date = null, time = null;
        String white = "", black = "", day = "";
        for (String line : pgn.split("\n")) {
            Matcher m = TAG.matcher(line);
            if (!m.matches()) {
                if (!line.isBlank()) {
                    break; // the moves
                }
                continue;
            }
            switch (m.group(1)) {
                case "GameId" -> name = m.group(2);
                case "Link" -> link = m.group(2);
                case "Site" -> site = m.group(2);
                case "Variant" -> variant = m.group(2);
                case "UTCDate" -> date = m.group(2);
                case "UTCTime" -> time = m.group(2);
                case "White" -> white = m.group(2);
                case "Black" -> black = m.group(2);
                case "Date" -> day = m.group(2);
                default -> { }
            }
        }
        // what the server calls the game: Lichess has its address in Site, Chess.com in Link;
        // the files of a competition say nothing of the kind, whatever their tags look like
        name = switch (source.service()) {
            case LICHESS -> name != null ? name : site != null && site.startsWith("http") ? site : null;
            case CHESS_COM -> link;
            case CHESS_CZ, CHESS_RESULTS, TWIC, URL -> null;
        };
        if (name == null) {
            name = nameByContent(white, black, day, pgn);
        }
        if (!known.add(name)) {
            return;
        }
        batchNames.add(name);
        newestInBatch = Math.max(newestInBatch, millis(date, time));
        if (storable(variant)) {
            batch.append(pgn).append('\n');
            batchGames++;
            listener.received(++received);
        } else {
            variants++;
        }
        if (batchGames >= BATCH) {
            store();
        }
    }

    /**
     * A name for a game the server gives none: the same for the same players, date and moves of the
     * main line - and start position, if it has one of its own -, however the game is written down - with or without comments, wrapped differently.
     */
    static String nameByContent(String white, String black, String date, String pgn) {
        StringBuilder moves = new StringBuilder();
        boolean inMoves = false;
        String start = "";
        for (String line : pgn.split("\n")) {
            Matcher tag = inMoves ? null : TAG.matcher(line);
            if (tag != null && tag.matches()) {
                if (tag.group(1).equals("FEN")) {
                    start = tag.group(2).strip();
                }
                continue;
            }
            inMoves |= !line.isBlank();
            if (inMoves) {
                moves.append(line).append(' ');
            }
        }
        String text = moves.toString().replaceAll("\\{[^}]*\\}", " ");
        for (String before = null; !text.equals(before);) { // variations, the inner ones first
            before = text;
            text = text.replaceAll("\\([^()]*\\)", " ");
        }
        StringBuilder key = new StringBuilder(white.strip().toLowerCase(Locale.ROOT)).append('|')
                .append(black.strip().toLowerCase(Locale.ROOT)).append('|').append(date.strip()).append('|');
        if (!start.isEmpty()) {
            key.append(start).append('|'); // studies and puzzles differ in nothing but the position they start from
        }
        for (String token : text.split("\\s+")) {
            String move = token.replaceFirst("^\\d+\\.+", "").replaceAll("[!?]+$", "");
            if (!move.isEmpty() && !move.startsWith("$") && !move.matches("1-0|0-1|1/2-1/2|\\*")) {
                key.append(move).append(' ');
            }
        }
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(key.toString().getBytes(StandardCharsets.UTF_8));
            return "#" + java.util.HexFormat.of().formatHex(hash, 0, 12);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Java has SHA-256
        }
    }

    /** True for chess as the database knows it: the usual game, from another start position too, and Chess960. */
    static boolean storable(String variant) {
        if (variant == null) {
            return true;
        }
        String v = variant.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return v.isEmpty() || v.equals("standard") || v.equals("chess") || v.equals("fromposition") || Chess960.isVariant(variant);
    }

    /** The time of a game in milliseconds since 1970 as Lichess counts it, or 0 if the tags do not say. */
    private static long millis(String date, String time) {
        try {
            return LocalDate.parse(date, DATE).atTime(LocalTime.parse(time)).toEpochSecond(ZoneOffset.UTC) * 1000;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Adds the games collected to the database and remembers them as downloaded. */
    private void store() throws IOException {
        if (batchNames.isEmpty()) {
            return;
        }
        if (batchGames > 0) {
            ImportResult result;
            try {
                result = db.importPgn(new StringReader(batch.toString()), null);
            } catch (IOException | RuntimeException e) {
                // Some of the games may be in the database: adding them all again would double those.
                // They are not remembered as downloaded, so that the next download brings the rest.
                batch.setLength(0);
                batchNames.clear();
                batchGames = 0;
                newestInBatch = 0;
                throw e;
            }
            added += result.imported();
            rejected += result.rejected();
        }
        Files.write(SourceList.knownGamesFile(source), batchNames, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        if (newestInBatch > 0) {
            long since = Math.max(newestInBatch, Long.parseLong(state.getProperty("since", "0")));
            state.setProperty("since", Long.toString(since));
            saveState();
        }
        boolean games = batchGames > 0;
        batch.setLength(0);
        batchNames.clear();
        batchGames = 0;
        newestInBatch = 0;
        if (games) {
            listener.stored();
        }
    }

    // --- what was downloaded before ---

    private void loadMemory() throws IOException {
        Path names = SourceList.knownGamesFile(source);
        Path file = SourceList.stateFile(source);
        if (db.gameCount() == 0) {
            // an empty database is filled from the start, whatever was downloaded into an earlier one
            Files.deleteIfExists(names);
            Files.deleteIfExists(file);
            return;
        }
        if (Files.exists(names)) {
            known.addAll(Files.readAllLines(names, StandardCharsets.UTF_8));
        }
        if (Files.exists(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                state.load(in);
            }
            String since = state.getProperty("since");
            if (since != null && !since.matches("\\d{1,18}")) {
                state.remove("since");
            }
            String issue = state.getProperty("issue");
            if (issue != null && !issue.matches("\\d{1,6}")) {
                state.remove("issue");
            }
        }
    }

    private void saveState() throws IOException {
        try (var out = Files.newOutputStream(SourceList.stateFile(source))) {
            state.store(out, null);
        }
    }
}
