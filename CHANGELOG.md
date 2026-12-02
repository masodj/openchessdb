# Changelog

All notable changes to Tabiya are listed here, newest first.

## Unreleased

### Added
- **Log file.** Tabiya writes a log of what it does: start, databases opened and closed, imports
  and exports, engines, and every error. *Settings → Log* opens the folder with the log files, so
  that they can be sent along with a problem report.
- **Unexpected errors are reported.** If something goes wrong that the application did not expect,
  a dialog says so and names the log file, instead of the error passing unnoticed.

## 1.0.2 – 2026-12-02

### Added
- **Export to PGN.** *Database → Export PGN* and the right-click menu of the game list write the
  selected games – or, without a selection, all games listed – into a PGN file.
- **New chess pieces.** The board now shows the classic piece set by Colin M.L. Burnett. The
  pieces come with the application, so they look the same on every system.
- **Czech notation.** With the Czech user interface, moves are written with K, D, V, S, J
  (Jf3, Dxd8+) in the notation and in the kibitzers. Games are still stored and exported in the
  English notation of PGN.
- **Click a comment to edit it.** A click on a comment in the notation opens it for editing and
  goes to its move.

### Fixed
- The `.deb` package could not be installed on systems where the ALSA sound library has a different
  package name than on the build machine. Tabiya makes no sound, so the package no longer asks
  for it.

### Changed
- The README explains which file to download for which system and links straight to the latest
  release.

## 1.0.1 – 2026-12-02

### Added
- **Dark mode.** *Settings → Dark mode* switches the look in place; the game, the open databases
  and the running kibitzers stay as they are. On the first start Tabiya follows the appearance set
  in macOS or Windows.

### Changed
- Language, dark mode and *About* moved from the Home tab of the ribbon to a tab of their own,
  *Settings* – they no longer fitted into a window of ordinary width.

## 1.0.0 – 2026-12-02

First release.

- **Database format** `.tby` for millions of games: search by exact position (with side to move,
  castling rights and en passant), by player, colour, event, year, result and ECO code; comments
  and variations; import from PGN.
- **Desktop application** for Windows, macOS and Linux:
  - several databases open in tabs, games copied between them with Ctrl+C / Ctrl+V;
  - games replayed with the arrow keys, entered and edited on the board, with variations,
    comments and move symbols;
  - position search from the board or from a position set up in a dialog;
  - player search that ignores word order, case and accents;
  - kibitzers: one or more UCI engines analysing the position on the board, with engine management;
  - English and Czech user interface.
- **Packages** with their own Java runtime, built by GitHub Actions.
