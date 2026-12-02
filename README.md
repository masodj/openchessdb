<p align="center">
  <img src="docs/splash.png" alt="Tabiya – chess database" width="620">
</p>

# Tabiya

**A lightweight, super-fast chess database.**

Tabiya keeps millions of games in a compact format of its own and finds every game that reached
the position on your board in a blink. It is a desktop application for Windows, macOS and Linux in
the spirit of ChessBase: browse and search games, replay and annotate them, and let one or more
engines kibitz along.

> *Tabiya* (from Arabic *ṭabīʿa*) is a well-known opening position from which the real game begins –
> the position both players reach by heart before they start to think.

![The Tabiya main window](docs/screenshot.png)

## Highlights

- **Instant position search.** Set up any position – or take the one on the board – and get every
  game in which it occurred, including side to move, castling rights and en passant. A lookup takes
  microseconds, whatever the size of the database.
- **Built for millions of games.** Two million games import from PGN in about 23 seconds, position
  index included, and take roughly 400 bytes each on disk.
- **Search that forgives.** Find players as `Novak,Jan`, `jan novák` or `Novak J` – word order, case
  and accents do not matter. Restrict the search to White or Black and combine it with a position.
- **Several databases side by side.** Each database opens in its own tab. Copy games between them
  with Ctrl+C / Ctrl+V – as plain PGN, so it also works with other chess programs.
- **Full game editing.** Enter moves on the board, add variations, comments and move symbols
  (`!`, `?`, `!?` …), promote or delete lines, edit the game data.
- **Kibitzers.** Run Stockfish or any other UCI engine on the current position – several at once
  if you like, each with its own thread and hash settings.
- **Open source.** MIT licensed, the database library included.
- **Small and self-contained.** One dependency (the look and feel), no database server, no
  installation of Java needed for the packaged application. English and Czech user interface, light and dark mode.

## Speed

Measured with 2 million games (1.25 GB of PGN, 157 million positions); details in
[tabiya-db/README.md](tabiya-db/README.md#performance).

| Operation | Time |
|---|---|
| Import of 2 million games, position index included | 23 s |
| Lookup of a rare position (about 10 games) | about 2 µs |
| Position search returning 2 million games, from the command line | 132 ms including JVM start |
| Metadata scan of 2 million games (year + result + ECO) | about 10 ms |

## Getting Tabiya

Download the package for your system from the **Releases** page of this repository. Every package
contains its own Java runtime, so Java does not have to be installed.

To build a package yourself, one command is enough:

| System | Command | Result in `dist/out` |
|---|---|---|
| macOS | `dist/package.sh` | `Tabiya.app`, zipped |
| macOS | `dist/package.sh installer` | a `.dmg` in addition |
| Linux | `dist/package.sh` | `Tabiya-…-linux-….tar.gz` |
| Linux | `dist/package.sh installer` | a `.deb` or `.rpm` in addition |
| Windows | `dist\package.ps1` | `Tabiya-…-windows-x64.zip` with `Tabiya.exe` |
| Windows | `dist\package.ps1 -Installer` | an `.msi` in addition (needs the WiX Toolset) |

A package can only be built on the system it is for. The packages are not signed, so macOS and
Windows warn when the application is opened for the first time.

Releases are built by GitHub Actions ([release.yml](.github/workflows/release.yml)): pushing a tag
such as `v1.0.0` builds the packages for all systems and attaches them to the release of that name.

### Running from source

Requirements: JDK 25 and Maven.

```
mvn package
java -jar tabiya-ui/target/tabiya-ui-1.0.1.jar [database.tby]
```

## A short tour

1. **Create a database** (*Database → New*) and **import a PGN file** – or open an existing `.tby`
   database. Databases you had open are there again next time.
2. **Double-click a game** in the list to load it. Replay it with the arrow keys.
3. **Search**: type a name into *Player*, or press *Position…* to search for the position on the
   board or one you set up.
4. **Edit**: drag pieces to enter moves. A different move in the middle of a game starts a
   variation. The *Annotate* tab and the right-click menu in the notation add comments and symbols.
5. **Analyse**: *Engine → Kibitzer* opens an engine on the current position. Set up your engines
   under *Engine → Engines*.

### Keyboard

| Key | Action |
|---|---|
| ← / → | Previous / next move |
| Home / End | Start / end of the game |
| ↑ / ↓ | Switch between variations |
| Ctrl+N / Ctrl+S | New game / save game |
| Ctrl+D | Game data |
| Ctrl+K | Comment on the current move |
| Ctrl+O / Ctrl+I | Open a database / import PGN |
| Ctrl+F | Search for a position |
| Ctrl+E | Start or stop the kibitzers |
| Ctrl+B | Flip the board |
| Ctrl+C / Ctrl+V in the game list | Copy the selected games / paste games |

On macOS use ⌘ instead of Ctrl.

## The database format

A Tabiya database is a directory, by convention named `something.tby`. Inside are fixed-size game
headers, moves packed into one byte each, name dictionaries and a position index of immutable
sorted segments keyed by Zobrist hash. The format, the Java API and a command-line tool are
described in [tabiya-db/README.md](tabiya-db/README.md).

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
tabiya-db/   the database format and library, no dependencies
tabiya-ui/   the desktop application (Swing, FlatLaf)
dist/        packaging scripts for Windows, macOS and Linux
docs/        images for this page
```

## Limitations

- Null moves (`Z0`, `--`) are not supported: a game with one in its main line is not imported, a
  variation is cut at it.
- Position search covers the main line of a game, not its variations.
- A database can be open in one process at a time.

## License

Tabiya is open source under the [MIT License](LICENSE): use it, change it and pass it on freely,
as long as the copyright notice stays.

The packaged application includes [FlatLaf](https://www.formdev.com/flatlaf/) (Apache License 2.0)
and a Java runtime (GPL 2 with the Classpath Exception).

Copyright © 2026 Martin Sobek (masodj@centrum.cz)
