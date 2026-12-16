package cz.technecium.openchessdb.db;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Command-line front end; everything goes through {@link ChessDatabase}. */
public final class Main {
    private static final String USAGE = """
            Usage:
              import <db> <file.pgn>... [--charset NAME]   import PGN files, creating the database if needed
              cbh <file.cbh> <number>...                   what a ChessBase database holds about its records, for a game that cannot be read
              index  <db>                                  rebuild the position index from scratch
              info   <db>                                  number of games
              show   <db> <id>                             print one game as PGN
              search <db> [filters] [--limit N]            list games (default limit 50)
                 --fen "FEN"                                   main line reaches this exact position
                 --player TEXT | --white TEXT | --black TEXT   name contains every word of TEXT (case and accents ignored)
                 --event TEXT | --site TEXT
                 --year Y | --year Y1-Y2
                 --date D | --date D1-D2                       D is 2024, 2024.05 or 2024.05.17
                 --result 1-0 | 0-1 | 1/2-1/2 | *
                 --eco B33 | --eco B30-B39
                 --elo MIN | --elo MIN-MAX                     both players
                 --round R | --round R1-R2                     R is 3 or 3.2
                 --moves N | --moves N1-N2
                 --sort id|date|white|black|event|result|eco|white_elo|black_elo|ply_count [--desc]
            """;

    public static void main(String[] args) throws IOException {
        if (args.length < 2) {
            System.err.print(USAGE);
            System.exit(2);
        }
        if (args[0].equals("cbh")) { // what a ChessBase database holds about one record: for a game that cannot be read
            try (cz.technecium.openchessdb.db.cbh.CbhDatabase cbh = cz.technecium.openchessdb.db.cbh.CbhDatabase.open(Path.of(args[1]))) {
                for (int i = 2; i < args.length; i++) {
                    System.out.println(cbh.describe(Integer.parseInt(args[i])));
                }
            } catch (IllegalArgumentException | IOException e) {
                System.err.println("Error: " + e.getMessage());
                System.exit(2);
            }
            return;
        }
        Path dir = Path.of(args[1]);
        try (ChessDatabase db = args[0].equals("import") && !ChessDatabase.isDatabase(dir)
                ? ChessDatabase.create(dir) : ChessDatabase.open(dir)) {
            switch (args[0]) {
                case "import" -> importPgn(db, args);
                case "index" -> {
                    long start = System.nanoTime();
                    db.rebuildPositionIndex();
                    System.out.printf(Locale.ROOT, "position index of %d games rebuilt in %.1f s%n",
                            db.gameCount(), (System.nanoTime() - start) / 1e9);
                }
                case "info" -> System.out.println("games: " + db.gameCount());
                case "show" -> System.out.print(db.game(Integer.parseInt(value(args, 2))).pgn());
                case "search" -> search(db, args);
                default -> {
                    System.err.print(USAGE);
                    System.exit(2);
                }
            }
        } catch (IllegalArgumentException | IndexOutOfBoundsException | IOException e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(2);
        }
    }

    private static void importPgn(ChessDatabase db, String[] args) throws IOException {
        Charset charset = StandardCharsets.UTF_8;
        List<Path> files = new ArrayList<>();
        for (int i = 2; i < args.length; i++) {
            if (args[i].equals("--charset")) {
                charset = Charset.forName(value(args, ++i));
            } else {
                files.add(Path.of(args[i]));
            }
        }
        if (files.isEmpty()) {
            throw new IllegalArgumentException("No PGN file given");
        }
        for (Path file : files) {
            long start = System.nanoTime();
            ImportResult r = db.importPgn(file, charset, new ImportListener() {
                @Override
                public void gamesProcessed(long count) {
                    System.err.println("  " + count + " games");
                }

                @Override
                public void indexingPositions() {
                    System.err.println("  indexing positions");
                }
            });
            System.out.printf(Locale.ROOT, "%s: imported %d, rejected %d in %.1f s%n", file, r.imported(), r.rejected(),
                    (System.nanoTime() - start) / 1e9);
            if (r.gamesWithTruncatedVariations() > 0) {
                System.out.printf("  %d games had a variation cut short at an illegal move%n", r.gamesWithTruncatedVariations());
            }
            int shown = Math.min(20, r.errors().size());
            for (String error : r.errors().subList(0, shown)) {
                System.out.println("  " + error);
            }
            if (r.rejected() > shown) {
                System.out.println("  ... and " + (r.rejected() - shown) + " more rejected");
            }
        }
    }

    private static void search(ChessDatabase db, String[] args) throws IOException {
        GameFilter filter = GameFilter.all();
        String fen = null;
        SortBy sort = null;
        boolean ascending = true;
        int limit = 50;
        for (int i = 2; i < args.length; i++) {
            if (args[i].equals("--desc")) {
                ascending = false;
                continue;
            }
            String v = value(args, i + 1);
            switch (args[i++]) {
                case "--fen" -> filter = filter.position(fen = v);
                case "--player" -> filter = filter.player(v);
                case "--white" -> filter = filter.white(v);
                case "--black" -> filter = filter.black(v);
                case "--event" -> filter = filter.event(v);
                case "--site" -> filter = filter.site(v);
                case "--date" -> {
                    String[] p = v.split("-", 2);
                    filter = filter.dates(p[0], p[p.length - 1]);
                }
                case "--elo" -> {
                    String[] p = v.split("-", 2);
                    filter = filter.elo(Integer.parseInt(p[0]),
                            p.length == 1 ? Integer.MAX_VALUE : Integer.parseInt(p[1]), GameFilter.EloOf.BOTH);
                }
                case "--round" -> {
                    String[] p = v.split("-", 2);
                    filter = filter.rounds(p[0], p[p.length - 1]);
                }
                case "--moves" -> {
                    String[] p = v.split("-", 2);
                    filter = filter.moves(Integer.parseInt(p[0]), Integer.parseInt(p[p.length - 1]));
                }
                case "--year" -> {
                    String[] p = v.split("-", 2);
                    filter = filter.years(Integer.parseInt(p[0]), Integer.parseInt(p[p.length - 1]));
                }
                case "--eco" -> {
                    String[] p = v.split("-", 2);
                    filter = filter.eco(p[0], p[p.length - 1]);
                }
                case "--result" -> filter = filter.result(Result.fromPgn(v));
                case "--sort" -> sort = SortBy.valueOf(v.toUpperCase(Locale.ROOT));
                case "--limit" -> limit = Integer.parseInt(v);
                default -> throw new IllegalArgumentException("Unknown option: " + args[i - 1]);
            }
        }
        long start = System.nanoTime();
        GameList list = db.find(filter);
        if (sort != null) {
            list = list.sorted(sort, ascending);
        }
        double ms = (System.nanoTime() - start) / 1e6;
        for (GameInfo g : list.page(0, limit)) {
            String where = "";
            if (fen != null) {
                int ply = db.game(g.id()).plyOfPosition(fen);
                where = ply < 0 ? "  (hash collision, position not in game)" : "  after ply " + ply;
            }
            System.out.printf("%8d  %s  %s - %s  %s  %s  %d plies%s%n", g.id(), g.date(), g.white(), g.black(),
                    g.result(), g.eco() == null ? "---" : g.eco(), g.plyCount(), where);
        }
        System.out.printf(Locale.ROOT, "%d games found in %.1f ms%s%n", list.size(), ms,
                list.size() > limit ? ", first " + limit + " shown" : "");
    }

    private static String value(String[] args, int i) {
        if (i >= args.length) {
            throw new IllegalArgumentException("Missing value for " + args[i - 1]);
        }
        return args[i];
    }
}
