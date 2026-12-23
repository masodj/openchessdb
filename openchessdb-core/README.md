# OpenChessDB database

The game database of the OpenChessDB chess application: a library that stores chess games in its own
compact on-disk format (`.tby`), written in Java with no runtime dependencies. It is built for fast
searching, above all by exact position:

- search by position (FEN), including side to move, castling rights and en passant
- search by player, event, site, date, rating, round, result, ECO code and length, in any combination with a position
- comments, annotation glyphs (NAGs) and nested variations
- adding, editing and deleting games after the initial import; a deleted game can be brought
  back until the database is compacted
- PGN import on all cores and PGN export
- import of ChessBase databases in the classic and the newer format (`.cbh`, `.2cbh`, the old `.cbf`, or packed as `.cbv`)

Standard chess and Chess960 (Fischer random chess): `Chess960.start(number)` gives any of the 960
start positions, `GameFilter.chess960()` the Chess960 games of a database.

## Requirements and build

Java 25 and Maven.

```
mvn package
```

This runs the tests and produces `target/openchessdb-core-1.9.5.jar`.

## Using it from an application

Maven coordinates: `cz.openchessdb:openchessdb-core:1.9.5`.

Everything an application needs is in the package `cz.openchessdb.db`, starting from one
class, `ChessDatabase`. Its subpackages (`store`, `index`, `pgn`, `chess`, `cbh`, `util`) are internals.

```java
try (ChessDatabase db = ChessDatabase.create(Path.of("my-games.tby"))) {   // or ChessDatabase.open(...)
    ImportResult imported = db.importPgn(Path.of("games.pgn"));

    // search, sort, fill a table
    GameList list = db.find(GameFilter.all()
                .player("kasparov")
                .years(1990, 2005)
                .position("rnbqkbnr/pp1ppppp/8/2p5/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2"))
            .sorted(SortBy.DATE, false);
    for (GameInfo row : list.page(0, 50)) {
        System.out.println(row.white() + " - " + row.black() + "  " + row.result());
    }

    // show a game
    Game game = db.game(list.id(0));
    for (GameMove move : game.moves()) {
        System.out.println(move.san() + move.symbol() + "  " + move.fenAfter());
    }
}
```

### API overview

| Task | API |
|---|---|
| Create / open | `ChessDatabase.create(dir)`, `open(dir)`, `isDatabase(dir)`, `path()`, `gameCount()`, `close()` |
| Import PGN | `importPgn(file)`, `importPgn(file, charset, listener)` or `importPgn(reader, listener)`; returns an `ImportResult` |
| Import a ChessBase database | `importCbh(cbhFile, codePage, listener)`, `importCbv(cbvFile, codePage, listener)` |
| Add, edit, delete | `addGame(pgn)`, `replaceGame(id, pgn)`, `deleteGame(id)`, `deleteGames(ids)` |
| Deleted games | `isDeleted(id)`, `deletedGames()`, `restoreGames(ids)` |
| Search | `find(GameFilter)`, `allGames()`, `games(ids)`; all return a `GameList` |
| Search through the moves | `findPattern(GameFilter, GamePattern, listener)`: moves played one after the other (`Bxh7+ Kxh7 Ng5+`, with `?` and `*`) or a theme; plays every game of the filter through |
| List rows | `GameList.size()`, `id(row)`, `get(row)`, `page(firstRow, count)`, `sorted(SortBy, ascending)` |
| One row | `info(id)` returns a `GameInfo` (players, event, date, result, ECO, Elo, ply count, has comments / variations, Chess960) |
| Show a game | `game(id)` returns a `Game`: tags, move tree, `fenAfter(ply)`, `plyOfPosition(fen)`, `pgn()` |
| Compare games | `storedLine(id)` returns the main line as stored, one byte per move, and the start position |
| Name suggestions | `playerNames(text, limit)` |
| Repair | `rebuildPositionIndex()` |
| Compact | `ChessDatabase.compact(dir, listener)`, on a database that is not open |

**Filters.** `GameFilter` is immutable; each method adds a condition and all conditions must hold:
`player`, `white`, `black`, `event`, `site` (each word of the text begins a word of the name, in any
order - a single word of an event or a site may be anywhere in it; case and diacritics are ignored: `"Novak,J"` finds `Novák, Jan`; `*` stands for any letters, `?` for
one, and a word in quotation marks is a whole word of the name), `withDeleted` (deleted games are found too), `ignoreColours` (White and Black
may be the other way round), `year`, `years`, `dates` (`"2023.09"` to `"2024"`), `elo` (a range for
both players, at least one, or their average), `rounds` (`"3"` covers 3.1, 3.2 …), `moves`,
`result`, `results`, `eco` (single code or range), `commented`, `withVariations`, `chess960` and
`position` (FEN; the move counters are ignored). `a.and(b)` combines two filters, for two conditions of the
same kind.

**Game lists.** A `GameList` holds only game ids, so a result with millions of games is cheap, and
rows are read when asked for. It is a snapshot: games added later are not in it, and a game deleted
later is still listed and readable.

**Moves, comments and variations.** A `GameMove` carries its SAN, origin and destination squares,
promotion piece, the position before and after it (`fenBefore`, `fenAfter`), its NAGs, the
move-quality mark (`symbol()`: `!`, `?`, `!!`, `??`, `!?`, `?!`), a comment before and after the
move, and its `variations`. Each variation is a `GameLine` of further `GameMove`s that starts from
the parent move's `fenBefore` and can have variations of its own. `Game.mainLine().trailingComment()`
is the comment that ends the game.

**Editing.** `replaceGame(id, pgn)` stores an edited version of a game. The game keeps its id,
whatever was edited - tags, comments, variations or the moves of the main line - and position
search finds it by its new moves. Ids are never reused; only compacting numbers the games anew.

**Deleting and restoring.** `deleteGame` and `deleteGames` only mark a game: it is no longer listed
or found, but it stays in the files and `game(id)` still reads it. `deletedGames()` lists the
marked games and `restoreGames(ids)` brings them back under the ids they had, found by position
again.

**Compacting.** `ChessDatabase.compact(dir, listener)` writes the database anew without its deleted
games, without the earlier versions of edited games and without names no game uses any more. This
cannot be undone. The games keep their order but get new ids that close up over the gaps;
`Compacted.newIds()` maps every old id to the new one, or to -1 for a game that was taken out. The
database must not be open anywhere. The new database is written beside the old one and takes its
place only when it is complete, so a failure leaves the old one as it was.

**Comparing games.** `storedLine(id)` gives the main line in the form it is stored in, one byte per
move, with the start position. Two games were played alike exactly when both are equal, and one is
the beginning of the other when its bytes are the beginning of the other's. No position has to be
set up for it, which makes a search for duplicates fast.

**Threads.** All `ChessDatabase` methods can be called from any thread, but calls are serialized. A
long import blocks other calls until it finishes, so run it off the UI thread. An import cannot be
cancelled. Only one process may have a database open at a time; nothing enforces this.

### What import does with imperfect PGN

- A game with an illegal or ambiguous move in the **main line**, or with an invalid start position,
  is rejected. `ImportResult.errors()` lists the first rejections with their line in the file.
- An illegal move inside a **variation** (a typo) cuts that variation
  short at that move; the rest of the game is imported. `gamesWithTruncatedVariations()` counts
  the games this happened to.
- A null move - a pass, written `--`, `Z0`, `0000`, `@@@@`, `<>`, `null` or `pass` - is a move of
  its line, in the main line and in a variation: `GameMove.isNull()`, with `san()` "--" and no
  squares. Only a side in check cannot pass; there it is an illegal move like any other.
- Text between games that is neither tags nor moves (a stray character, the DOS end-of-file mark)
  is ignored. A comment right after a game's result is kept as part of that game.
- Bytes that cannot be decoded in the given charset are replaced, they do not stop the import.
- Whitespace inside comments is collapsed to single spaces.
- Tags are kept losslessly, including non-standard values such as `Round "3.1"` or `Date "1994"`.
  The one exception: `WhiteElo`, `BlackElo` and `ECO` with an empty value are treated as absent.

### Importing a ChessBase database

`importCbh` reads a ChessBase database: in the classic format, given by its `.cbh` file with the
`.cbg`, `.cba`, `.cbp`, `.cbt` files beside it, or in the newer format of ChessBase 17 and later,
given by its `.2cbh` file with the `.2cbg`, `.2cba`, `.2lid` files, or in the oldest format (ChessBase and
Fritz for DOS), given by its `.cbf` file with the `.cbi` file; `importCbv` unpacks a `.cbv` archive into a
temporary directory first. Both only read. The `codePage` says how to read names and comments that
are not UTF-8: the Windows code page of the computer the database was written on (windows-1252 in
western Europe, windows-1250 for Czech).

- Read: the game data, all moves with their variations, text comments and move symbols.
- Not read: archives protected by a password (`.cbz`), coloured arrows
  and squares, clock times and engine evaluations, training questions, pictures and sounds, and
  the texts between the games.
- Games deleted in ChessBase are left out. A game that cannot be read counts as rejected.
- A null move is read as one. A game in which a side in check passes counts as rejected.

The formats are not published. The reader of the classic one follows the description of it in the
MIT-licensed cbvault project; the newer one was largely worked out from databases; see `THIRD-PARTY.md` in the root of the repository.

## Command line

The jar is also a small command-line tool on top of the same API. It imports PGN only; ChessBase
import, restoring deleted games and compacting are in the API, not on the command line.

```
java -jar target/openchessdb-core-1.9.5.jar <command> <db> ...
```

| Command | What it does |
|---|---|
| `import <db> <file.pgn>... [--charset NAME]` | Import PGN files (default UTF-8), creating the database if needed |
| `search <db> [filters] [--limit N]` | List matching games (default limit 50) |
| `show <db> <id>` | Print one game as PGN |
| `info <db>` | Number of games |
| `index <db>` | Rebuild the position index from scratch |

Search filters:

```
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
```

Example:

```
java -jar target/openchessdb-core-1.9.5.jar import mydb.tby games.pgn
java -jar target/openchessdb-core-1.9.5.jar search mydb.tby --player kasparov --year 1990-2005 --eco B30-B39
java -jar target/openchessdb-core-1.9.5.jar search mydb.tby --fen "rnbqkbnr/pp1ppppp/8/2p5/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2" --sort date --desc
```

## How position search works

Every position of every main line is hashed with a 64-bit Zobrist hash, and an inverted index maps
each hash to the ids of the games that reach it. Transpositions are found for free, because the
hash depends only on the position, not on the moves that led to it.

The hash is the key of the Polyglot opening book format, so it can be checked against any Polyglot
implementation. Two positions are the same when they have the same piece placement, side to move
and castling rights. The en passant square counts only when a pawn of the side to move stands next
to the pawn that just made a double step. Move counters are not part of the position.

A match is a hash match. A 64-bit collision is very unlikely but possible; `Game.plyOfPosition(fen)`
replays the game and returns -1 if the position is not really in it.

Positions that occur only in variations are not indexed.

## On-disk format

A database is a directory, by convention named with the extension `.tby` (for example
`my-games.tby`; `ChessDatabase.FILE_EXTENSION`). The extension is not enforced: any directory with
the files below is a database. All integers are little-endian.

```
manifest          text, "format=1"
games.hdr         one fixed-width record per game; game id = record index
moves.dat         append-only game records: moves, extra tags, comments, variations
names.dat         dictionaries of player, event and site names
dirty             empty marker file, present only while there are uncommitted appends
pos/index         text: number of indexed games, list of segments
pos/seg-N.idx     immutable position index segments
```

`games.hdr`, `moves.dat` and `names.dat` are the source of truth. Everything under `pos/` is
derived and can be deleted; it is rebuilt from the games, also automatically when a segment turns
out to be missing or damaged.

**Crash safety.** A header is never written before the moves and names it refers to. If a session
dies with uncommitted appends (the `dirty` marker is still there at the next open), every header is
checked and the games from the first incomplete one on are dropped; games committed earlier are
never affected.

### games.hdr

A 48-byte file header (magic `TBY-HDR1`) followed by 48-byte records:

| Field | Type | Meaning |
|---|---|---|
| whiteId, blackId, eventId, siteId | 4 × u32 | ids into the name dictionaries |
| date | u32 | `year << 9 \| month << 5 \| day`, 0 for an unknown part |
| round, whiteElo, blackElo | 3 × u16 | 0 = unknown |
| eco | u16 | `letter * 100 + number`, `0xFFFF` = unknown |
| plyCount | u16 | half-moves in the main line |
| result | u8 | 0 = `*`, 1 = `1-0`, 2 = `0-1`, 3 = `1/2-1/2` |
| flags | u8 | 1 = deleted, 2 = has comments, 4 = has variations, 8 = custom start position, 16 = Chess960 |
| movesOffset | u64 | position of the game's record in `moves.dat` |
| movesLen | u32 | length of that record |
| subround | u16 | the part of the round after the dot (2 for `3.2`), 0 = none |
| reserved | u16 | |

Fixed width makes metadata edits an in-place overwrite, and lets a metadata search scan the
memory-mapped file without allocating.

### moves.dat

An 8-byte magic (`TBY-MOV1`), then one record per game:

```
u8[plyCount]   main line, one byte per move (255: a null move)
u8             sections: bit 0 = start position, bit 1 = extra tags, bit 2 = annotations
[start]        u16 length, UTF-8 FEN (castling rights of a Chess960 position by the files of the rooks, e.g. HAha)
[tags]         u16 count, then per tag: u16 length + name, u16 length + value
[annotations]  comments, NAGs and variations of the move tree, to the end of the record
```

**Move encoding.** A move is stored as its index in the list of legal moves of the position it is
played in, with that list sorted by (from square, to square, promotion piece); squares are numbered
a1 = 0 to h8 = 63 and promotions N < B < R < Q. This order is part of the format and independent of
how a move generator produces its moves. A position has at most 218 legal moves, so one byte is
always enough - and 255 is free for the null move, a pass: the same position with the other side
to move and nothing to take in passing. It is written since version 1.8.0; a reader older than
that takes the byte for damage. Variations use the same encoding.
Castling is the king's move of two squares. In a Chess960 position - one whose castling rights
belong to a king off the e-file or to a rook out of the corner - it is the king's move onto its own
rook, a move no king can make otherwise.

**Annotations.** The main line comes first so that replaying a game for the position index reads
only `plyCount` bytes. The annotation block attaches comments, NAGs and variations to move indexes
of a line, recursively for variations. The exact layout is in the class comment of
`cz.openchessdb.db.store.GameCodec`.

**Tags.** Tags with a header field are stored there. Any other tag, and any header tag whose text
does not survive the round trip through its field, is stored verbatim as an extra tag.

### names.dat

An 8-byte magic (`TBY-NAM1`), then an append-only log. A name's id is its ordinal among the "add"
records of its kind (0 = player, 1 = event, 2 = site):

```
add:     u8 kind          u16 length, UTF-8
rename:  u8 kind | 0x80   u32 id, u16 length, UTF-8
```

The dictionaries are held in memory while the database is open.

### Position index

Each segment covers a contiguous range of game ids and stores (hash, game id) pairs sorted by hash:

```
magic "TBY-POS1"
blocks        about 8 kB each: runs of (hash, list of game ids), delta-encoded varints
block index   per block: u64 first hash, u64 file offset
footer        u64 index offset, u64 block count, u64 pair count, magic "TBY-END1"
```

A lookup binary-searches the in-memory block index and decodes one block per segment. The details
of the block encoding are in the class comment of `cz.openchessdb.db.index.SegmentWriter`.

The newest games are kept in an in-memory table instead of a segment. Nothing is logged for it: when
the database is opened, the games after the last segment are replayed. Once the table grows past
about a million positions it becomes a new segment, and when more than eight segments exist they
are merged into one.

## Performance

Measured on a 6-core machine with synthetic games (random legal moves, about 79 plies per game).
Real games were not measured; they share far more positions, which should make the index smaller.

| Operation | Result |
|---|---|
| Import of 2 million games (1.25 GB of PGN), position index included | 23 s |
| Building the position index alone, 157 million positions | 11 s |
| Position lookup of a rare position (about 10 games), warm process | about 2 µs |
| Position search returning 2 million games, from the command line | 132 ms including JVM start |
| Metadata scan of 2 million games (year + result + ECO), warm process | about 10 ms |

Sizes for those 2 million games: 92 MB headers, 152 MB moves, 546 MB position index (about 8.6
bytes per indexed position, close to the worst case because almost every position was unique).

Building the index for a large import needs temporary disk space of about 12 bytes per position.

## Limitations

- A main line can have at most 65 535 half-moves; variations can nest 64 levels deep.
- Deleted games and the old records of edited games stay in `moves.dat` until the database is
  compacted, which is started by hand and never happens by itself.
- Merging index segments rewrites the whole index. With a very large database and many separate
  imports this becomes noticeable.
- No file locking: opening the same database from two processes at once will corrupt it.
- The Zobrist constants in `PolyglotKeys` are the "Random64" table of the Polyglot book format.

## Project layout

```
src/main/java/cz/openchessdb/db/          public API: ChessDatabase, GameFilter, GameList, Game, GameMove, ...
src/main/java/cz/openchessdb/db/chess/    board, legal move generation, SAN, Zobrist hash
src/main/java/cz/openchessdb/db/pgn/      PGN parser, splitter for parallel import, writer
src/main/java/cz/openchessdb/db/store/    games.hdr, moves.dat, names.dat, record codec, importer
src/main/java/cz/openchessdb/db/index/    position index
src/main/java/cz/openchessdb/db/cbh/      reader of ChessBase databases (.cbh, .2cbh, .cbf) and archives (.cbv)
src/main/java/cz/openchessdb/db/util/     parallel tasks with results in submission order
```
