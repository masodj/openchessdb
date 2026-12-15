package cz.technecium.openchessdb.source;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The broadcasts of Lichess: tournaments relayed move by move, each a list of rounds, each round a
 * list of games. The list of broadcasts is open to everybody; a round is read with the access
 * token of a Lichess account that may read studies ({@code study:read}), which the user gives.
 */
public final class Broadcasts {
    /** A system property with the token, in place of the one in the preferences: for tests. */
    public static final String TOKEN_PROPERTY = "openchessdb.lichess.token";
    /** Preferences: the access token. */
    private static final String TOKEN = "lichessToken";
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9]{8}");
    private static final Pattern TAG = Pattern.compile("^\\[(\\w+)\\s+\"(.*)\"\\]\\s*$");

    /**
     * A round of a broadcast.
     *
     * @param startsAt   when it begins, in milliseconds, or 0 if that is not known
     * @param finishedAt when it was over, in milliseconds, or 0 if it is not
     */
    public record Round(String id, String name, boolean ongoing, long startsAt, long finishedAt) {
        public boolean finished() {
            return finishedAt > 0;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** @param rounds its rounds in their order; {@code chosen} is the one Lichess would show: the one going on, or the last */
    public record Broadcast(String id, String name, List<Round> rounds, String chosen) {
        /** Whether one of its rounds is being played. */
        public boolean live() {
            return rounds.stream().anyMatch(Round::ongoing);
        }

        /** The round to show first. */
        public Round round() {
            for (Round round : rounds) {
                if (round.id().equals(chosen)) {
                    return round;
                }
            }
            for (Round round : rounds) {
                if (round.ongoing()) {
                    return round;
                }
            }
            Round last = null;
            for (Round round : rounds) {
                if (round.finished() || last == null) {
                    last = round;
                }
            }
            return last;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** What an address the user gave leads to: a round, or a tournament whose round is still to be picked; one of the two is null. */
    public record Address(String tournament, String round) {}

    /** Lichess does not take the token, or there is none: the round cannot be read. */
    public static final class TokenException extends IOException {
        private static final long serialVersionUID = 1L;

        TokenException(int status) {
            super("HTTP " + status);
        }
    }

    /** There is no such broadcast or round. */
    public static final class MissingException extends IOException {
        private static final long serialVersionUID = 1L;

        MissingException() {
            super("HTTP 404");
        }
    }

    private Broadcasts() {}

    /** The access token the user gave, or an empty text. */
    public static String token() {
        String given = System.getProperty(TOKEN_PROPERTY);
        if (given != null) {
            return given.strip();
        }
        try {
            return Preferences.userRoot().node("cz/technecium/openchessdb").get(TOKEN, "").strip();
        } catch (RuntimeException e) {
            return ""; // preferences are a convenience only
        }
    }

    /** Keeps the token for the next time; an empty one forgets it. */
    public static void setToken(String token) {
        String clean = token == null ? "" : token.strip();
        if (System.getProperty(TOKEN_PROPERTY) != null) {
            System.setProperty(TOKEN_PROPERTY, clean);
            return;
        }
        try {
            Preferences prefs = Preferences.userRoot().node("cz/technecium/openchessdb");
            if (clean.isEmpty()) {
                prefs.remove(TOKEN);
            } else {
                prefs.put(TOKEN, clean);
            }
        } catch (RuntimeException e) {
            // preferences are a convenience only
        }
    }

    /** Where a token for reading broadcasts is made at Lichess, with its purpose filled in. */
    public static String tokenPage() {
        return "https://lichess.org/account/oauth/token/create?scopes[]=study:read&description=OpenChessDB";
    }

    /**
     * Reads an address of a broadcast as it stands in the browser - of a round, of a game of a
     * round, or of a tournament - or one of the interface, or the bare id of a round.
     *
     * @return null if the text is none of these
     */
    public static Address parse(String text) {
        String address = text == null ? "" : text.strip();
        if (ID.matcher(address).matches()) {
            return new Address(null, address);
        }
        int at = address.indexOf("/broadcast/");
        if (at < 0) {
            return null;
        }
        String path = address.substring(at + "/broadcast/".length());
        path = path.replaceFirst("[?#].*$", "");
        List<String> parts = new ArrayList<>();
        for (String part : path.split("/")) {
            if (!part.isEmpty()) {
                parts.add(part.replaceFirst("\\.pgn$", ""));
            }
        }
        if (parts.size() >= 2 && parts.get(0).equals("round")) {
            return id(parts.get(1)) ? new Address(null, parts.get(1)) : null; // of the interface: /api/broadcast/round/{id}.pgn
        }
        if (parts.size() >= 3) {
            return id(parts.get(2)) ? new Address(null, parts.get(2)) : null; // tournament, round, id of the round, perhaps a game
        }
        if (parts.size() == 2) {
            return id(parts.get(1)) ? new Address(parts.get(1), null) : null; // tournament and its id
        }
        return parts.size() == 1 && id(parts.get(0)) ? new Address(parts.get(0), null) : null; // of the interface: /api/broadcast/{id}
    }

    private static boolean id(String text) {
        return ID.matcher(text).matches();
    }

    /**
     * The broadcasts Lichess shows, those with a round being played right now first; among these,
     * and among the others, in the order of Lichess: what is going on or coming before what is
     * over, the latest first.
     *
     * @param version the application's version, to tell the server who is asking; may be null
     */
    public static List<Broadcast> list(String version) throws IOException {
        String body = text(SourceDownload.lichess + "/api/broadcast?nb=60", "application/x-ndjson", null, version);
        List<Broadcast> broadcasts = new ArrayList<>();
        for (String line : body.split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            try {
                Broadcast broadcast = broadcast(Json.parse(line));
                if (broadcast != null) {
                    broadcasts.add(broadcast);
                }
            } catch (IllegalArgumentException e) {
                throw new IOException("Lichess: " + e.getMessage());
            }
        }
        broadcasts.sort(java.util.Comparator.comparing(b -> !b.live())); // keeps the order of Lichess among equals
        return broadcasts;
    }

    /** One broadcast with its rounds, by the id of the tournament. */
    public static Broadcast tournament(String id, String token, String version) throws IOException {
        if (!id(id)) {
            throw new MissingException();
        }
        try {
            Broadcast broadcast = broadcast(Json.parse(text(SourceDownload.lichess + "/api/broadcast/" + id, "application/json", token, version)));
            if (broadcast == null) {
                throw new MissingException();
            }
            return broadcast;
        } catch (IllegalArgumentException e) {
            throw new IOException("Lichess: " + e.getMessage());
        }
    }

    /** What a round is called, with its tournament before it; an empty text if Lichess does not say. */
    public static String roundName(String round, String token, String version) throws IOException {
        if (!id(round)) {
            throw new MissingException();
        }
        try {
            Object json = Json.parse(text(SourceDownload.lichess + "/api/broadcast/-/-/" + round, "application/json", token, version));
            return name(Json.text(Json.get(json, "tour"), "name"), Json.text(Json.get(json, "round"), "name"));
        } catch (IllegalArgumentException e) {
            throw new IOException("Lichess: " + e.getMessage());
        }
    }

    /** Whether Lichess says the round is finished - not merely that every game it has so far is over. */
    public static boolean finished(String round, String token, String version) throws IOException {
        if (!id(round)) {
            throw new MissingException();
        }
        try {
            Object json = Json.get(Json.parse(text(SourceDownload.lichess + "/api/broadcast/-/-/" + round, "application/json", token, version)),
                    "round");
            return Boolean.TRUE.equals(Json.get(json, "finished")) || Json.number(json, "finishedAt") > 0;
        } catch (IllegalArgumentException e) {
            throw new IOException("Lichess: " + e.getMessage());
        }
    }

    /** The name of a round for a tab: the tournament and the round. */
    public static String name(String tournament, String round) {
        return tournament.isBlank() ? round.strip() : round.isBlank() ? tournament.strip() : tournament.strip() + " – " + round.strip();
    }

    private static Broadcast broadcast(Object json) {
        Object tour = Json.get(json, "tour");
        String id = Json.text(tour, "id");
        if (!id(id)) {
            return null;
        }
        List<Round> rounds = new ArrayList<>();
        for (Object r : Json.list(json, "rounds")) {
            String round = Json.text(r, "id");
            if (id(round)) {
                rounds.add(new Round(round, Json.text(r, "name"), Boolean.TRUE.equals(Json.get(r, "ongoing")),
                        Json.number(r, "startsAt"), Json.number(r, "finishedAt")));
            }
        }
        return rounds.isEmpty() ? null : new Broadcast(id, Json.text(tour, "name"), List.copyOf(rounds), Json.text(json, "defaultRoundId"));
    }

    /**
     * Follows a round: Lichess sends all its games as PGN, and then every game again, whole,
     * whenever a move is played in it or it is added to the round. Returns when Lichess ends the
     * answer; an interrupt of the thread ends it too.
     *
     * @param game takes the PGN of one game at a time
     * @throws TokenException   if the token is not taken
     * @throws MissingException if there is no such round
     * @throws OpeningExplorer.BusyException if Lichess wants a pause
     */
    public static void follow(String round, String token, String version, Consumer<String> game) throws IOException {
        if (!id(round)) {
            throw new MissingException();
        }
        HttpRequest request = request(SourceDownload.lichess + "/api/stream/broadcast/round/" + round + ".pgn", "application/x-chess-pgn",
                token, version);
        try {
            HttpResponse<InputStream> response = SourceDownload.CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = response.body()) {
                check(response.statusCode());
                Splitter games = new Splitter(game);
                BufferedReader lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                for (String line; (line = lines.readLine()) != null; ) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new IOException("interrupted");
                    }
                    games.line(line);
                }
                games.end();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    /**
     * Cuts PGN that comes line by line into its games, each handed on as soon as it is whole: its
     * tags, an empty line, its moves and an empty line again - the next game may be long in coming.
     */
    public static final class Splitter {
        private final Consumer<String> game;
        private final StringBuilder text = new StringBuilder();
        private boolean moves;

        public Splitter(Consumer<String> game) {
            this.game = game;
        }

        public void line(String line) {
            boolean tag = line.startsWith("[") && TAG.matcher(line).matches();
            if (line.isBlank()) {
                if (moves) {
                    end(); // the empty line after the moves
                } else if (!text.isEmpty()) {
                    text.append('\n');
                }
                return;
            }
            if (tag && moves) {
                end(); // no empty line between two games
            }
            moves |= !tag;
            text.append(line).append('\n');
        }

        /** Hands on what there is: the text is over. */
        public void end() {
            if (!text.toString().isBlank()) {
                game.accept(text.toString());
            }
            text.setLength(0);
            moves = false;
        }
    }

    /** The tags of a game given as PGN, as they stand before its moves. */
    public static Map<String, String> tags(String pgn) {
        Map<String, String> tags = new java.util.LinkedHashMap<>();
        for (String line : pgn.split("\n")) {
            Matcher tag = TAG.matcher(line);
            if (tag.matches()) {
                tags.put(tag.group(1), tag.group(2).replace("\\\"", "\"").replace("\\\\", "\\"));
            } else if (!line.isBlank()) {
                break;
            }
        }
        return tags;
    }

    /**
     * Whether this is no game yet but the place of one: nobody plays it and it has no move. A
     * round of Lichess has such a chapter - "Chapter 1" - before its games come, and may keep it.
     */
    public static boolean placeholder(String pgn) {
        Map<String, String> tags = tags(pgn);
        for (String side : new String[] {"White", "Black"}) {
            String name = tags.getOrDefault(side, "").trim();
            if (!name.isEmpty() && !name.equals("?")) {
                return false;
            }
        }
        for (String line : pgn.split("\n")) {
            String text = line.trim();
            if (!text.isEmpty() && !TAG.matcher(text).matches() && !text.equals("*") && !text.equals("1-0") && !text.equals("0-1")
                    && !text.equals("1/2-1/2")) {
                return false;
            }
        }
        return true;
    }

    /**
     * What tells a game of a round from the others, so that the same game is known when it comes
     * again with one more move: its address at Lichess, or else who plays it.
     */
    public static String key(String pgn) {
        Map<String, String> tags = tags(pgn);
        for (String address : new String[] {"GameURL", "ChapterURL"}) {
            String value = tags.getOrDefault(address, "");
            if (!value.isBlank()) {
                return value;
            }
        }
        return tags.getOrDefault("White", "") + "|" + tags.getOrDefault("Black", "") + "|" + tags.getOrDefault("Round", "");
    }

    private static String text(String address, String accept, String token, String version) throws IOException {
        try {
            HttpResponse<String> response = SourceDownload.CLIENT.send(request(address, accept, token, version),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            check(response.statusCode());
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    private static HttpRequest request(String address, String accept, String token, String version) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(30))
                .header("User-Agent", version == null ? "OpenChessDB" : "OpenChessDB/" + version).header("Accept", accept);
        if (token != null && !token.isBlank()) {
            request.header("Authorization", "Bearer " + token.strip());
        }
        return request.GET().build();
    }

    private static void check(int status) throws IOException {
        if (status == 401 || status == 403) {
            throw new TokenException(status);
        }
        if (status == 404) {
            throw new MissingException();
        }
        if (status == 429) {
            throw new OpeningExplorer.BusyException();
        }
        if (status != 200) {
            throw new IOException("Lichess: HTTP " + status);
        }
    }
}
