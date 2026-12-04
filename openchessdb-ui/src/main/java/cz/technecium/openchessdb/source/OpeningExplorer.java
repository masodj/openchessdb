package cz.technecium.openchessdb.source;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * The opening explorer of Lichess over its database of master games: for a position, the moves
 * played in it with their results, and the best-known games that reached it.
 */
public final class OpeningExplorer {
    /** The address of the explorer; tests point it at a server of their own. */
    static String site = "https://explorer.lichess.ovh";

    /**
     * A move played in the position.
     *
     * @param san    the move in English notation
     * @param white  games White won after it; likewise {@code draws} and {@code black}
     * @param rating the average rating of the players who chose it, or 0
     */
    public record Move(String san, long white, long draws, long black, int rating) {
        public long games() {
            return white + draws + black;
        }
    }

    /**
     * A game that reached the position.
     *
     * @param id     what Lichess calls the game, for {@link #pgn}
     * @param result "1-0", "0-1" or "½-½"
     * @param year   the year it was played in, or 0
     */
    public record TopGame(String id, String white, int whiteElo, String black, int blackElo, String result, int year) {}

    /**
     * @param opening the name of the opening with its ECO code, or an empty text
     * @param moves   the moves played, the most frequent first
     */
    public record Position(long white, long draws, long black, String opening, List<Move> moves, List<TopGame> games) {
        public long total() {
            return white + draws + black;
        }
    }

    /** The server has had too many requests and wants a pause. */
    public static final class BusyException extends IOException {
        private static final long serialVersionUID = 1L;

        BusyException() {
            super("HTTP 429");
        }
    }

    private OpeningExplorer() {}

    /**
     * Asks for the position.
     *
     * @param version the application's version, to tell the server who is asking; may be null
     * @throws BusyException if the server wants a pause
     */
    public static Position lookup(String fen, String version) throws IOException {
        String body = get(site + "/masters?moves=30&topGames=15&fen=" + URLEncoder.encode(fen, StandardCharsets.UTF_8).replace("+", "%20"),
                "application/json", version);
        try {
            return read(Json.parse(body));
        } catch (IllegalArgumentException e) {
            throw new IOException("Lichess: " + e.getMessage());
        }
    }

    /** The game as PGN. */
    public static String pgn(String gameId, String version) throws IOException {
        if (!gameId.matches("[A-Za-z0-9]{1,16}")) {
            throw new IOException("Not a game: " + gameId);
        }
        return get(site + "/masters/pgn/" + gameId, "application/x-chess-pgn", version);
    }

    static Position read(Object json) {
        List<Move> moves = new ArrayList<>();
        for (Object m : Json.list(json, "moves")) {
            String san = Json.text(m, "san");
            if (!san.isEmpty()) {
                moves.add(new Move(san, Json.number(m, "white"), Json.number(m, "draws"), Json.number(m, "black"),
                        (int) Json.number(m, "averageRating")));
            }
        }
        List<TopGame> games = new ArrayList<>();
        for (Object g : Json.list(json, "topGames")) {
            Object white = Json.get(g, "white"), black = Json.get(g, "black");
            String winner = Json.text(g, "winner");
            games.add(new TopGame(Json.text(g, "id"), Json.text(white, "name"), (int) Json.number(white, "rating"),
                    Json.text(black, "name"), (int) Json.number(black, "rating"),
                    winner.equals("white") ? "1-0" : winner.equals("black") ? "0-1" : "½-½", (int) Json.number(g, "year")));
        }
        Object opening = Json.get(json, "opening");
        String name = (Json.text(opening, "eco") + " " + Json.text(opening, "name")).strip();
        return new Position(Json.number(json, "white"), Json.number(json, "draws"), Json.number(json, "black"), name, moves, games);
    }

    private static String get(String address, String accept, String version) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(30))
                .header("User-Agent", version == null ? "OpenChessDB" : "OpenChessDB/" + version)
                .header("Accept", accept).GET().build();
        try {
            HttpResponse<String> response = SourceDownload.CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 429) {
                throw new BusyException();
            }
            if (response.statusCode() != 200) {
                throw new IOException("Lichess: HTTP " + response.statusCode());
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }
}
