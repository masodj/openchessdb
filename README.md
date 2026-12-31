<p align="center">
  <img src="docs/splash.png" alt="OpenChessDB – chess database" width="620">
</p>

# OpenChessDB

**A lightweight, super-fast chess database.**

OpenChessDB keeps millions of games in a compact format of its own and finds every game that reached
the position on your board in a blink. It is a desktop application for Windows, macOS and Linux in
the spirit of ChessBase: browse and search games, replay and annotate them, and let one or more
engines kibitz along.

Website: **[openchessdb.com](https://openchessdb.com/)**
([česky](https://openchessdb.cz/))

If OpenChessDB is useful to you, you can support its development on
[Ko-fi](https://ko-fi.com/masodj).

> OpenChessDB was called *Tabiya* up to version 1.0.5. The name changed because another chess
> program already carries it; the database format and the `.tby` extension stayed as they were,
> so existing databases open as before.

![The OpenChessDB main window](docs/screenshot.png)

## Highlights

- **Instant position search.** Set up any position – or take the one on the board – and get every
  game in which it occurred, including side to move, castling rights and en passant. A lookup takes
  microseconds, whatever the size of the database.
- **Built for millions of games.** Two million games import from PGN in about 23 seconds, position
  index included, and take roughly 400 bytes each on disk.
- **Search that forgives.** Find players as `Novak,Jan`, `jan novák` or `Novak J` – word order, case
  and accents do not matter. What you type begins a word of the name: `Navar` finds Navara, not
  Kanavaris. `*` stands for any letters and `?` for one (`*ova`, `Kor*no?`), and a word in
  quotation marks has to be a whole word (`"Navara"` does not find Navaratham). Restrict the search to White or Black and combine it with a position.
- **Search by everything.** One dialog combines players, event, site, date, Elo, round, ECO,
  number of moves, result, annotations and a position.
- **Several databases side by side.** Each database opens in its own tab. Drag a tab out and
  its game list becomes a window of its own. Copy games between them
  with Ctrl+C / Ctrl+V – as plain PGN, so it also works with other chess programs.
- **Full game editing.** Enter moves on the board, add variations, comments and move symbols
  (`!`, `?`, `!?` …), promote or delete lines, edit the game data. Click a comment to change it. Several games
  selected in the list merge into one, with their lines as variations; *Clean games* takes clock
  times, engine evaluations, comments or variations out of a game or of a whole database.
- **A game that plays by itself.** The ▶ button (or `P`) replays a game at the speed you choose,
  the next game of the list after it if you like, and says the moves aloud with the voice of
  your system. With the arrow keys, where a game branches a small window asks which line to follow.
- **PGN in and out.** Import PGN files of any size; export a whole database, a search result or
  just the selected games.
- **ChessBase databases.** *Import* also reads a ChessBase database, in the classic format and in
  the newer one of ChessBase 17 and later: choose its `.cbh` or `.2cbh` file, or the `.cbv`
  archive it was packed into, and the games come over with their variations, comments and move
  symbols. So do the databases of the oldest ChessBase and of Fritz for DOS (`.cbf`).
- **Your games from Lichess and Chess.com.** Name a player and OpenChessDB downloads their games
  into a database of its own; later downloads fetch only what is new. Copy the games you want to
  keep into your own database.
- **Broadcasts of Lichess, live.** *Broadcast* lists the tournaments Lichess relays; pick a round,
  or paste its address from the browser, and its games open side by side in a multiboard, every
  board moving on as the moves are played. The games of the round go into your database with one
  command. Lichess reads a round only with the access token of an account, which you give once.
- **Czech team competitions.** Pick a league or a regional competition from www.chess.cz and get
  the games its organisers publish, whether they attach a file per round or one that grows.
- **Tournaments on chess-results.com.** Give the address of a tournament's or league's page there
  (or its number) and get the games its organisers published, round by round; a later download
  brings the rounds played since. The games are for your own database: the site's terms do not
  allow publishing them elsewhere.
- **The Week in Chess.** The games of the weekly magazine come issue by issue into a database of
  their own: the latest ten issues, or every issue from the one you name; later downloads bring
  the issues that came out since.
- **Any file of games on the web.** Give the address of a PGN file, of a ChessBase database
  (`.cbh`) or archive (`.cbv`), or of a zip with those, and its games are kept in a database of
  their own; when the file changes, the next download adds the games that are new.
- **Opening tree.** A tab beside the notation shows what masters played in the position on the
  board, how those games ended and the best-known of them, from the opening explorer of Lichess.
  An opening book of yours, in the format of Polyglot (`.bin`) or of ChessBase (`.ctg`), is a tab
  of its own beside it, read without the internet.
- **Main database.** A right click on the tab of a database makes it the main one. A tab beside
  the opening tree then shows what its games played in the position on the board: how often
  each move, how it scored, the average rating of the twenty strongest who played it and the
  names of the strongest.
- **Endgame tablebase.** With seven men or fewer on the board, a *Tablebase* tab appears and shows
  every move and who wins after it with perfect play, from the Syzygy tablebase of Lichess. With
  eight men it appears when a white and a black pawn block each other on a file, which is what
  the eight-men tables of Lichess cover.
- **Chess960.** Games of Fischer random chess are imported, stored, searched and replayed like any
  others; start a new one from any of the 960 positions and let the engines analyse it.
- **Printing.** Print the game on the board or the games selected in the list the way chess books
  set them: two columns, main line in bold, variations and comments, and diagrams wherever you
  ask for one. The print dialog of your system can also save the pages as a PDF.
- **Player profile.** A report on one player from the games of a database, for both colours or
  one: results by colour, year and strength of the opponent, the lines the player goes for with
  the score in each, and - with an engine looking at the latest games - where the player goes
  wrong: by phase of the game, by the state of the position, and the same weak move repeated in
  the same position. The numbers in the report list the games behind them; the report can be
  saved as HTML or printed.
- **Duplicates and deleted games.** *Maintenance → Duplicates* finds the games that are in a database
  more than once - the same players, moves and result, however the names are written, and a
  game that breaks off as a copy of the whole one if you like - and keeps the fullest of each.
  A deleted game is only marked: it stays in the list, crossed out, *Maintenance → Deleted games*
  lists them alone, and the right-click menu brings them back - until *Maintenance → Compact*
  takes them out of the database for good. *Maintenance → Delete database* removes a whole
  database from the disk.
- **Automatic comments.** Let an engine comment a game: it marks the mistakes, says in words what
  they lose and adds the better moves as variations - in English, Czech or German. You choose what is
  written: marks, words, the evaluation in numbers, and where the engine's lines go in - for the
  whole game or from a move on, for one game or all those selected in the list.
- **Lessons on a shared board.** *Lesson → Start a lesson* makes the game in front the game of
  a lesson and gives a code and a link. What the trainer does - moves, variations, comments,
  arrows - is seen by everyone who joined: in OpenChessDB by the code, or in a browser by the
  link, with nothing to install. Students raise a hand and move on the trainer's board when
  given the word, answer *Find the move* each for themselves, chat, see each other on video,
  see of the game only what the trainer has shown so far (or all of it, as the trainer chooses),
  browse the game on their own and download it as PGN. See
  [openchessdb-cloud](openchessdb-cloud/README.md) for the service behind it.
- **Several games at once.** Every game has a tab of its own with its board, notation and
  engines; drag a tab out and the game gets a window of its own. Engines think only about the
  games you can see. Several selected games open in a tab each, or as a multiboard: side by side
  in one tab, with the notation and the engines following the board that has the focus. Further
  games of the list and games in tabs of their own (right-click the tab, or drag it onto the
  tab of the multiboard) are added to a
  multiboard that is open, tabs of games are joined into a new one, and a multiboard can be
  given a name (right-click its tab). The saved games that are open when you leave - tabs and multiboards -
  are open again at the next start, each at the move it was at and with its board turned as it was.
- **Kibitzers.** Run Stockfish or any other UCI engine on the current position – several at once
  if you like, each with its own thread and hash settings, its Syzygy tablebases on your disk (with or
  without the fifty-move rule) and any further options of its own. A double click on a line adds it to the game.
  *Engines play it out* lets two engines play the position on the board against each other, by
  time or depth, to the end or to a decisive advantage, with their evaluations written to the moves.
- **Open source.** MIT licensed, the database library included.
- **Small and self-contained.** Two small libraries (look and feel, logging), no database server, no
  installation of Java needed for the packaged application. English, Czech and German user interface, light and dark mode, five font sizes. In Czech the moves are
  written in Czech notation (Jf3, Dxd8+), in German in German (Sf3, Dxd8+). *Settings → Figurines* writes the pieces as figurines
  (♘f3, ♕xd8+) in either language, with a chess font of your own if you add one under
  *Settings → Font*; *Settings → Sounds* has the sounds of the board and the voice for the moves.
  A font to try: `FreeSerif` of [GNU FreeFont](https://www.gnu.org/software/freefont/), which is
  free and has the pieces where Unicode has them (the regular `FreeSerif.ttf` or `.otf` only;
  the other files of that family have no chess pieces).

## Speed

Measured with 2 million games (1.25 GB of PGN, 157 million positions); details in
[openchessdb-core/README.md](openchessdb-core/README.md#performance).

| Operation | Time |
|---|---|
| Import of 2 million games, position index included | 23 s |
| Lookup of a rare position (about 10 games) | about 2 µs |
| Position search returning 2 million games, from the command line | 132 ms including JVM start |
| Metadata scan of 2 million games (year + result + ECO) | about 10 ms |

## Getting OpenChessDB

**[Download the latest release](https://github.com/masodj/openchessdb/releases/latest)** and pick the
file for your system from the list under *Assets*:

| Your system | File to download | What to do with it |
|---|---|---|
| Windows | `OpenChessDB-…-windows-x64.msi` | Run it to install OpenChessDB |
| Windows, without installing | `OpenChessDB-…-windows-x64.zip` | Unpack anywhere and run `OpenChessDB.exe`. Portable: settings, log and downloads stay in the folder `data` beside it |
| macOS, Apple silicon (M1 and newer) | `OpenChessDB-…-macos-arm64.dmg` | Open it and drag OpenChessDB to Applications |
| macOS, Intel | `OpenChessDB-…-macos-x86_64.dmg` | Open it and drag OpenChessDB to Applications |
| Debian, Ubuntu, Mint | `openchessdb_…_amd64.deb` (`arm64` for ARM) | `sudo apt install ./openchessdb_….deb` |
| Any other Linux | `OpenChessDB-…-linux-x86_64.tar.gz` (`aarch64` for ARM) | Unpack anywhere and run `OpenChessDB/bin/OpenChessDB`. Portable, as the Windows `.zip` |

The Windows `.zip` and the Linux `.tar.gz` are portable: the file `portable` in the folder of the program makes it keep
its settings, its log and what it downloads (games of the sources, engines) in the folder `data`
beside it - nothing goes to the registry or to `AppData` - and a database or an engine kept inside
the folder of the program is found again on another disc or computer. Delete the file to have all
that in the usual places of the system; create one beside the jar to have the program run as a
jar behave the same way. The application for macOS keeps its settings where macOS has them.
| Any system with Java 25 or newer | `OpenChessDB-….jar` | `java -jar OpenChessDB-….jar` |

Every package but the last contains its own Java runtime, so Java does not have to be installed.
The `.jar` is the application alone, with its libraries inside: one file for every system, for
those who have Java already.

The packages are not signed. Windows therefore shows a SmartScreen warning the first time (*More
info → Run anyway*), and macOS refuses to open the application until you allow it in *System
Settings → Privacy & Security → Open Anyway*.

### Checking a download

Every release comes with the file `SHA256SUMS`, the checksums of its packages:

```
sha256sum --check --ignore-missing SHA256SUMS
```

On macOS the command is `shasum -a 256 --check --ignore-missing SHA256SUMS`. On Windows,
`Get-FileHash OpenChessDB-…-windows-x64.msi` in PowerShell prints the checksum to compare with the
line in `SHA256SUMS`.

`SHA256SUMS.asc` is the signature of that file, made with the key in [KEYS](KEYS)
(fingerprint `3B5D 773C C13F 9683 E462  8111 07C4 630F 24F4 2218`):

```
gpg --import KEYS
gpg --verify SHA256SUMS.asc SHA256SUMS
```

Each package also carries an attestation that GitHub built it from this repository. The
[GitHub CLI](https://cli.github.com/) checks it:

```
gh attestation verify OpenChessDB-…-linux-x86_64.tar.gz --repo masodj/openchessdb
```

### Building a package yourself

One command builds the package for the system it runs on:

| System | Command | Result in `dist/out` |
|---|---|---|
| macOS | `dist/package.sh` | `OpenChessDB.app`, zipped |
| macOS | `dist/package.sh installer` | a `.dmg` in addition |
| Linux | `dist/package.sh` | `OpenChessDB-…-linux-….tar.gz` |
| Linux | `dist/package.sh installer` | a `.deb` or `.rpm` in addition |
| Windows | `dist\package.ps1` | `OpenChessDB-…-windows-x64.zip` with `OpenChessDB.exe` |
| Windows | `dist\package.ps1 -Installer` | an `.msi` in addition (needs the WiX Toolset) |

A package can only be built on the system it is for. `dist/jar.sh` builds the runnable jar,
`OpenChessDB-….jar`, on any of them.

Releases are built by GitHub Actions ([release.yml](.github/workflows/release.yml)): pushing a tag
such as `v1.0.0` builds the packages for all systems and the runnable jar and attaches them to the release of that name.

### Running from source

Requirements: JDK 25 and Maven.

```
mvn package
java -jar openchessdb-ui/target/openchessdb-ui-2.0.2.jar [database.tby]
```

`mvn -DskipCloud package` leaves out the service of the lessons (`openchessdb-cloud`, a Spring
Boot application with dependencies of its own) and the tests that talk to it; the packages of a
release are built that way. Building the service needs Docker: its database classes are generated
from a throwaway PostgreSQL in a container (see `openchessdb-cloud/README.md`).

## A short tour

1. **Create a database** (*Database → New*) and **import a PGN file** – or open an existing `.tby`
   database. Databases you had open are there again next time.
2. **Double-click a game** in the list, or press Enter there, to open it in place of the game in
   front; with Ctrl it gets a tab of its own (*Open in a new tab* in the right-click menu). F10
   goes on to the next game of the list, Ctrl+F10 back. Replay it with the arrow keys
   or with the mouse wheel over the board.
3. **Search**: type a name into *Player*, press *Filter…* for a search by all game data, or
   *Position…* to search for the position on the board or one you set up. For a row of similar positions the
   set-up has *Last position* (the last three you took from it, in turn), *Swap colours*, *Mirror wings* and
   arrows that move all pieces by a file or a rank. Tick *Follow the board*
   and the list keeps to the position on the board while you make or replay moves.
4. **Opening tree**: the *Opening tree* tab beside the notation lists the moves masters played in
   the position on the board, from Lichess. An opening book of yours gets a tab of its own beside
   it: right-click the tabs and choose *Add an opening book…* - a Polyglot book (`.bin`) or one of
   ChessBase (`.ctg`, with its `.ctb` and `.cto` beside it); a right click on the tab of a book
   removes it. A Polyglot book shows how much it prefers each move, a ChessBase book the games,
   their results and the moves it recommends (green) or warns of (red). Double-click a move to play it, or a game to open it. Selected games go onto the
   clipboard with Ctrl+C or into an open database from the right-click menu. Once at most seven
   men are left (and nobody may castle), a *Tablebase* tab appears next to it: each move
   with its result, the moves to mate and DTZ (half-moves to the next capture or pawn move).
5. **Edit**: drag pieces to enter moves. A different move in the middle of a game starts a
   variation. The *Annotate* tab and the right-click menu in the notation add comments and symbols.
   *Null move* there lets the side to move pass (`--`): for a game at odds, for a move that is not
   known, or to show what one side threatens.
   Arrows and coloured squares are drawn on the board with the right mouse button: drag for an arrow
   (orange; with Ctrl red, with Shift green, with Alt blue), click for a square (red, or the colour of
   the key held). The same again takes one away. They are kept with the move, in the way ChessBase,
   Lichess and Chess.com write them into PGN (`[%cal …]`, `[%csl …]`), so those of imported games show too.
6. **Download**: *Database → Sources* keeps a list of players on Lichess and Chess.com, of team
   competitions on www.chess.cz, of tournaments on chess-results.com, of The Week in Chess and of files at addresses of your own. *Download* opens the games of a source in a tab and adds the new
   ones while you go on working; *Download by itself* in the same dialog has the application fetch the new
   games of a source in the background - at every start, once a day or once a week - without opening its database; *Copy to
   database* in the right-click menu of the list puts the selected games into another open database.
   **Broadcasts**: *Database → Broadcast* shows the broadcasts of Lichess with their rounds; choose
   one, or paste the address of a round, of one of its games or of a tournament from the browser. The
   first time it asks for an access token of your Lichess account that may read studies
   (`study:read`) - *Make a token at Lichess* opens the page where it is made; *Settings → Lichess
   token* changes it later. The games of the round come into a multiboard called as the round, sixteen
   boards; a round with more games gets further multiboards, up to eight. A board at the last move shows every new move; if you go back in a game, it stays
   where you are; a game you write into is yours and is not touched any more. *Back to the broadcast*
   (↺ under such a board) returns it to the last move of the game as it is played, without what you
   played or wrote there. A game of the round you open in a tab of its own keeps its board in the multiboard and is
   followed in both places; the tab of what is followed has a red dot. The multiboard of a round takes the games of that
   round only, and they go into no other multiboard. The menu of the tab has
   *Save the games of the round into …* for the database in front - all games of the round, also those
   that have no board. The round is followed for as long as its multiboard is open and its games are
   being played; it is not opened again at the next start.
7. **Print**: *Database → Print* (or the right-click menu of the game list) shows a preview of the
   pages. *Annotate → Diagram* marks the moves after which a diagram is printed.
8. **Analyse**: *Analysis → Kibitzer* opens an engine on the current position; double-click one of its
   lines to add it to the game. Set up your engines under *Analysis → Engines*;
   *Download Stockfish* there gets the latest Stockfish for your computer from its project, and
   *Change* gives an engine the folder of the Syzygy tablebases on your disk and any further
   options it knows, one a line (`SyzygyProbeDepth = 4`).

### Keyboard

| Key | Action |
|---|---|
| ← / → | Previous / next move |
| Home / End | Start / end of the game |
| ↑ / ↓ | Switch between variations (the alternatives to the current move) |
| Ctrl+↓ / Ctrl+↑ | Next / previous game of the list (also F10 / Ctrl+F10) |
| Enter or double-click in the game list | Open the game in place of the one in front; with Ctrl, or with a click of the mouse wheel, in a new tab. With several games selected, Enter gives each a tab. The list keeps the focus |
| Ctrl+T / Ctrl+W | New game in a tab of its own, also with a multiboard in front / close the tab of the game |
| Drag a tab of a game | To another place among the tabs; onto the tab of a multiboard to add the game to it; out of the tabs for a window of its own |
| Ctrl+N / Ctrl+S | New game – in a tab of its own, or as another board of the multiboard in front; the game that is open stays / save game |
| Ctrl+D | Game data |
| Ctrl+K | Comment on the current move |
| Ctrl+U | Null move: the side to move passes |
| Ctrl+O / Ctrl+I | Open a database / import PGN |
| Ctrl+F | Search for a position |
| Ctrl+G | Search games by players, event, date, Elo, result, moves played (`Bxh7+ Kxh7 Ng5+`), material and patterns (`R+1 m+1`, `R2:a-h7`, `{Kd3 Pe2 kf2 pe3}HV`; see [SEARCH.md](SEARCH.md)), theme … |
| Ctrl+P | Print the game or the selected games |
| Ctrl+E | Start or stop the kibitzers |
| Ctrl+B | Flip the board |
| Ctrl+C / Ctrl+V in the game list | Copy the selected games / paste games |

On macOS use ⌘ instead of Ctrl.

## The database format

A OpenChessDB database is a directory, by convention named `something.tby`. Inside are fixed-size game
headers, moves packed into one byte each, name dictionaries and a position index of immutable
sorted segments keyed by Zobrist hash. The format, the Java API and a command-line tool are
described in [openchessdb-core/README.md](openchessdb-core/README.md).

The database library has no dependencies and can be used on its own:

```java
try (ChessDatabase db = ChessDatabase.create(Path.of("games.tby"))) {
    db.importPgn(Path.of("games.pgn"));
    GameList found = db.find(GameFilter.all()
            .player("kasparov")
            .position("rnbqkbnr/pp1ppppp/8/2p5/4P3/8/PPPP1PPP/RNBQKBNR w KQkq c6 0 2"));
    System.out.println(found.size() + " games");
}
```

## Project layout

```
openchessdb-core/   the database format and library, no dependencies
openchessdb-ui/   the desktop application (Swing, FlatLaf)
openchessdb-cloud/   the service behind the lessons on a shared board (Spring Boot)
dist/        packaging scripts for Windows, macOS and Linux
tools/       the piece drawings and the script that prepares them for the application
docs/        the website (GitHub Pages) and the images for this page
```

## Limitations

- A database with null moves in it is not for versions before 1.8.0: they call such a game
  damaged and cannot build the index of positions of such a database.
- Position search covers the main line of a game, not its variations.
- ChessBase databases are read, and only read: in the classic format a `.cbh` file with its
  `.cbg`, `.cba`, `.cbp`, `.cbt` files beside it, in the newer format a `.2cbh` file with its
  `.2cbg`, `.2cba`, `.2lid` files, or all of them packed in a `.cbv` archive; in the oldest
  format a `.cbf` file with its `.cbi` file. Not
  read: archives protected by a password (`.cbz`), coloured arrows and
  squares, clock times and engine evaluations, training questions, pictures and sounds, and the
  texts between the games. Names and comments
  that are not UTF-8 are read in the code page chosen as *Encoding* in the import dialog
  (windows-1250 for Czech; UTF-8 there stands for western Europe).
- A database can be open in one process at a time.
- Of the games downloaded from Lichess and Chess.com, those of other variants than chess and
  Chess960 (Crazyhouse, Atomic, Three-check …) are left out.

## What OpenChessDB sends over the network

When it starts, at most once a day, OpenChessDB asks GitHub (api.github.com) for the number of the
latest release, to tell you about a newer version; it sends its own name and version and nothing
else, and *Settings → Updates* switches it off. Apart from that it sends nothing, unless you download games under *Sources* (by hand, or by itself for the sources you set that for - none to begin with) follow a *Broadcast* or look at the *Opening tree* or the *Tablebase*. For a download it asks lichess.org or api.chess.com for
the public games of the user name you entered, reads the pages and PGN files of the competition
you chose from www.chess.cz, or the page of the tournament you named on chess-results.com and its
page of games, whose form it sends for the rounds that have new games, or the list of issues and the game files of The Week in Chess from
theweekinchess.com, or the file at the address you gave, and tells the server its own name and version. For a *Broadcast* it asks lichess.org for the list of its broadcasts and for the games of the round you chose, as long as its multiboard is open; with the round goes the access token of your Lichess account, which you gave for that and which is kept in the settings of the application on your computer and sent nowhere else. While the *Opening tree* tab is showing - and
only then - the position on the board is sent to the opening explorer of Lichess; likewise to its endgame tablebase while the *Tablebase* tab is showing. The
For a *Lesson* - only while you lead or follow one - the application talks to the service of the lessons
(openchessdb.cz unless you set another): it sends the name you entered for the lesson, what you write in its talk and,
if you lead it, the game of the lesson as you go through it. The service keeps that in memory while the lesson lasts and
writes nothing to disk; the video of a lesson opens in your browser: a room of Jitsi Meet (meet.jit.si), or - where the service has
video of its own, as the one at openchessdb.cz may - a page of the service, where camera and microphone go through
its LiveKit server only when you switch them on. The
downloaded games are kept in the data folder of the application (`%LOCALAPPDATA%\OpenChessDB\sources`,
`~/Library/Application Support/OpenChessDB/sources`, `~/.local/share/openchessdb/sources`).

## Reporting a problem

OpenChessDB keeps a log of what it does and, if something goes wrong unexpectedly, of where. Please
attach it when you report a problem: *Settings → Log* opens the folder with the log files.

| System | Log folder |
|---|---|
| Windows | `%LOCALAPPDATA%\OpenChessDB\logs` |
| macOS | `~/Library/Logs/OpenChessDB` |
| Linux | `~/.local/state/openchessdb` |

The log holds file names and paths of your databases and engines, but no games. It is limited to
four files of 2 MB.

## What is new

See the [changelog](CHANGELOG.md) ([česky](CHANGELOG.cs.md)).

## Thanks

To [Lichess](https://lichess.org), the free and open-source chess server. The *Opening tree* and
the *Tablebase* show what its opening explorer and its Syzygy endgame tablebase answer, and the
games of a player on Lichess and the rounds of its broadcasts come through its public interface. The names of the openings in the
*Player profile* are from its table of openings; the Czech names were added for OpenChessDB. Lichess runs on donations; if
you use it, consider [supporting it](https://lichess.org/patron).

OpenChessDB is an independent project. It is not part of Lichess and Lichess does not endorse it.

## ChessBase files and the games of others

OpenChessDB is an independent open-source chess database application that reads ChessBase's
database files. ChessBase is a trademark of its owner. OpenChessDB is not affiliated with, endorsed
by or sponsored by ChessBase GmbH.

OpenChessDB reads file formats and manages databases; it comes with no games and gives no rights
to the databases of others or to what is in them. Whether you may open, import, download, copy,
export or pass on a database, its comments and analyses included, is between you and whoever
holds the rights to it.

## License

OpenChessDB is open source under the [MIT License](LICENSE): use it, change it and pass it on freely,
as long as the copyright notice stays.

The chess pieces are the set by Colin M.L. Burnett, used under the BSD 3-Clause License; the
figurines in moves are drawn with the font DejaVu Sans (its own free license). The
packaged application includes [FlatLaf](https://www.formdev.com/flatlaf/) (Apache License 2.0),
[Logback](https://logback.qos.ch/) and SLF4J (EPL 1.0 / LGPL 2.1 and MIT) and
a Java runtime, the Eclipse Temurin build of OpenJDK (GPL 2 with the Classpath Exception). Where each
comes from, the code the reader of ChessBase files was written after, and where the source of the
runtime is, is in [THIRD-PARTY.md](THIRD-PARTY.md); the full texts of the licenses are in
[licenses](licenses) and inside every package.

Copyright © 2026 Martin Sobek (masodj@centrum.cz)
