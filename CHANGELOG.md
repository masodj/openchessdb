# Changelog

All notable changes to OpenChessDB are listed here, newest first. [Česky](CHANGELOG.cs.md)

## 2.0.2 – 2026-12-31

- The tab of the main database names the strongest players of a move by surname and initial.
- The tabs beside the board - the notation, the opening tree, a book, the main database, the
  tablebase - can each be taken out into a pane of its own, to see the notation and the tree at
  once: right click on a tab, "In a pane of its own". The panes line up from the right.
- The tab of the endgame tablebase is always there; for a position the tables do not know it
  says so.
- The tabs beside the board are put in another order by dragging them, like the tabs of the games.
- Fixed: the side with the notation and the tree could not be made narrower than the header of
  the game above it.
- The service of the lessons can keep them in PostgreSQL (profile `database`; schema by Flyway,
  jOOQ): the lessons going on are there again after the service was started anew, and their
  people come back by themselves. `DATABASE=1 dist/deploy-cloud.sh` sets it up on the server.
  Building the service needs Docker now.
- The service of the lessons lets one address of the internet have only so many lessons (10) and
  connections (100) at a time, so that nobody takes it for themselves.

## 2.0.1 – 2026-12-30

- German: the program speaks German (*Settings → Language*), with the German letters of the
  pieces in the notation; so do the page of a lesson in the browser and the website.

- Lessons: of the game, the others see only the moves and variations the trainer has been at -
  what is still to come stays with the trainer -, unless *Students see the whole game* is ticked
  in the tab of the lesson.

- Lessons: the window that shows the link of a lesson that began has the link as a QR code too,
  to be read off the screen by a phone, and a button that copies the code as a picture; *QR code*
  in the tab of the lesson shows the window again.

- Lessons: a message in the talk and a hand that goes up are heard; *Settings → Sounds* has a
  switch for the sounds of a lesson.

- The service of the lessons writes its log to a file as well as to the console: a file a day,
  packed, kept for 30 days (`openchessdb-cloud/README.md` says where and how to change it).

- A kibitzer shows as many lines as its engine showed the last time: the number is kept for
  every engine.

- The Windows `.zip` and the Linux `.tar.gz` are portable now: settings, log, downloaded games and
  engines stay in the folder `data` in the folder of the program, nothing is written to the registry, to `AppData` or to the home folder, and
  paths into the folder of the program hold on another disc or computer. Its first start takes
  the settings the program had on the computer over; without the file `portable` in its folder the
  program keeps everything where it did before. It asks once whether the databases open from
  elsewhere on the computer - the main database, the games downloaded from sources and the downloaded engines among them - shall be copied or moved into its folder.

- *Recent* beside *Open* lists the ten databases that were open lately; a click opens one again.

## 2.0.0 – 2026-12-29

- The dividers between the game and the list of the games, and between the board and the
  notation, stay where you put them: the next time the program runs, and in every new game -
  the board no longer jumps back to its usual size. The divider above the kibitzers is kept
  too, as the height of one kibitzer.

- *Copy → Copy the position as FEN* and *Copy the board as a picture* put the position on the
  board on the clipboard, to be pasted into a mail or a chat; the picture is the board as it is
  shown, with its arrows and from the side it is seen from.

- Lessons on a shared board: *Lesson → Begin a lesson* makes the game in front the game of a
  lesson and gives a code and a link for the others, shown in a small window with a button that copies the link. What the trainer does in the game - moves,
  variations, comments, arrows, going through it - is seen by everybody who joined: in
  OpenChessDB by the code (*Lesson → Join a lesson*), where the game comes into a tab of its own,
  or in a browser by the link, with nothing to install. One who follows in OpenChessDB can go
  through the game alone and try moves; a button leads back to the trainer.
  One who follows can raise a hand; the trainer gives the word with a click on a name, and the
  moves of the one who has it - made in OpenChessDB or in the browser, by dragging a piece or by two clicks - are played on
  the trainer's board for everybody, until the trainer takes the word back. With *Ask for a move*
  the trainer asks everybody at once: each answers with a move on their own board, and only the
  trainer sees who answered what. The trainer can also lock the lesson, so that nobody else
  joins, and send somebody away. A tab beside the
  notation has the people of the lesson and their talk, and a button that opens the video of
  the lesson in the browser: a room of Jitsi Meet, or - where the service of the lessons has a
  LiveKit server - video of its own, which those in a browser have right beside the board. The lessons go through a small service of their own
  (the new module `openchessdb-cloud`, a Spring Boot application); see the README for what is sent to it.
  The trainer can have several games ready in tabs and go on with another one (*Show this game
  in the lesson*, in the menu of the lessons and on the tab); a badge at the bottom of the window
  and a mark on the tab of the game say that a lesson is on. A hand that
  goes up and what is said while the trainer looks elsewhere show on the tab of the lesson and
  in the badge. A student whose connection breaks comes back by themselves, also into a
  lesson locked meanwhile; going through the game fast no longer ends the lesson for the
  trainer, and a game too big for the service is said so instead of the lesson hanging.
  In a browser the page of a lesson shows the whole game with its variations and comments; one
  who follows can click through it, try moves of their own on the board, and come back to the
  trainer's board with *Back to the lesson*. The page names the game above its moves - who plays, where and when - and
  *Download PGN* saves it as the trainer has it, with its variations and comments. In a multiboard the lesson goes with the trainer from
  board to board: the board that is clicked is the one the others see.

- Multiboard: the button Evaluation puts a bar beside every board that shows who stands better.
  One engine of yours goes from board to board, a short while on each (half a second to five,
  as you choose under ▾, with the engine); a board where a move came goes first, and while
  nothing moves the evaluations get deeper. The score and the depth are in the tip of the bar.
  It works for a broadcast that is followed live and for any games side by side.

- Import of the oldest ChessBase format (`.cbf`): the games that were still refused are read.
  ChessBase counted the moves around a pawn that had just gone two squares in two ways, an
  earlier and a later one, and both are known now: all 12,839 games of an issue of The Week in
  Chess come out move for move as in its PGN.

## 1.9.7 – 2026-12-28

- A chess font of your own is read into memory: its file is no longer kept open, so on Windows
  it can be moved or deleted while the application runs.

- A chess font of your own is checked more closely: one that has the places of the pieces but
  draws nothing there (or one sign for all) is refused, and an older chess font with its pieces
  on letters is told apart, with a hint to look for its Unicode version.

- Main database: what it has for a position is kept while the application runs, for all games
  on show, so a position seen before comes at once; and a position one move after one that was
  just looked at is worked out from it instead of from scratch, which makes stepping through a
  game much faster on a large database. Anything that changes the database empties what is kept.

- A game that plays by itself can say its moves: "Say the moves" in the menu of the speeds.
  The button Sounds now opens a window with the sounds of the board and the voice for the moves.
  The voice is the one of the system (macOS `say`, the speech of Windows, speech-dispatcher or
  espeak on Linux), in the language of the application if the system has a voice for it, in
  English otherwise; the window lets you choose among the voices of the system and
  try them. The next move waits until the last one has been said.

- A right click on the tab of a database has "Delete the database from the disk…" too; it
  asks first, as the button of the ribbon does. The main database cannot be deleted.

- After a click into the number of lines of a kibitzer the arrow keys no longer went through
  the game. The number is set with its arrows now and never takes the keyboard, and a click
  into the notation brings the keyboard back to the game.

- Going through a game: where it branches, the right arrow (and the button) asks
  which line to go on with; a game that plays by itself keeps to the main line. The main line is picked out; Up and Down or
  the mouse pick another, Enter or the right arrow goes on, Escape gives up.

- Engines play it out: "Write the engine's evaluation to every move" puts a comment like
  `+0.35/20` (evaluation as White sees it, and the depth) to each move the engines play.

- With a chess font of your own, the moves in the opening tree, the books, the main
  database and the lines of the engines were set in that font as a whole, so its letters and
  digits came out small (or not at all). Only the figurines are taken from it now; the rest
  stays in the usual font.

- Import of the oldest ChessBase format (`.cbf`): about one game in twenty-five of a large
  database was refused ("the position has no move number", "illegal move", "a move that is
  none"). The moves were counted wrongly when a pawn stood on a5 (a4 for Black) right after
  another pawn went two squares. Such games are read now.

- Main database: a right click on the tab of a database makes it the main one, and its tab
  gets a colour of its own. The tab "Main database" beside the opening tree, which is always
  there and lets you choose the database while none is chosen, then shows
  what its games played in the position on the board: every move with how often it was played,
  how it did, the average rating of the twenty strongest who played it and the names of the strongest. A double
  click plays the move. The database is remembered and is the main one again when it is opened. The
  arrow to the right plays the move picked out there, as in the opening tree, and the import
  window has "Import into the main database".

- Merge games: right click on the games selected in the list → Merge games makes one game of
  them, as a repertoire is kept. Where the games go the same way they are one line, where they
  part each goes on as a variation, the move most of them played being the main one. Their
  comments, symbols and variations come along, and the last move of each says which game it was.
  The result is a new game that is not saved yet; the games themselves stay as they are.

- One dialog for all that is about letters: Settings → Font has the size of the letters, the
  figurines in the moves and the chess font; the separate buttons are gone.
- A chess font of your own: Settings → Font takes a font file (.ttf, .otf) that has the
  chess pieces where Unicode has them, for the figurines of the notation and – if wanted – for
  the pieces on the board. Several fonts can be kept in the list and switched between. No font is
  added to the application; "The usual" in the list returns to what comes with it.

## 1.9.6 – 2026-12-25

- The ribbon has one Search button: its dialog asks for a position as well, so the separate
  Position button is gone. The position alone is still asked for with Ctrl+F and from the list.

- Engines play a position out: Analysis → Engines play it out asks for an engine for White and
  one for Black and for the seconds per move or a fixed depth; the engines then move in turn from
  the position on the board, their moves going into the game, until mate or a draw by the rules –
  or until Stop, which ends it at any time. On request they play only until a decisive advantage:
  until both see an advantage of the pawns given (5.00, say) for the same side, or a mate.

- A game plays by itself: the ▶ button under the board, Play in the ribbon or the key P starts
  and stops it; the menu beside the button sets the speed (0.5 to 10 s per move) and whether the
  next game follows: the one below in the list, or in a multiboard the one on the board beside it. Any step of the user in the game stops the playing.

- Auto-comment from a move on: the dialog asks from which move number the engine is to look at
  the game, so that the opening is not gone through again.
- Auto-comment of several games: right click on the games selected in the list → Auto-comment…
  has the engine comment them one after another and saves each with its notes.

- Clean games: takes clock times, engine evaluations, comments with arrows, variations, symbols
  and extra header tags out of the games, whichever of them are ticked – out of the whole database
  (Maintenance → Clean games) or out of the games selected in the list (right click → Clean
  games…) or out of the game in the editor (right click on a move in the notation → Clean the
  game…; this one can be taken back, and the game is not saved by it). The moves stay as they are.

## 1.9.5 – 2026-12-23

- Searching for a player: what is typed has to begin a word of the name, a single word too -
  `Navar` finds Navara and Navaratham, no longer Kanavaris. `*` stands for any letters of a word
  and `?` for one (`*ova` finds a word anywhere in a name, `Kor*no?` finds Kortschnoj), and a word
  in quotation marks has to be a whole word of the name (`"Navara"` does not find Navaratham).
  The stars, question marks and quotation marks work for an event and a place as well; a single
  plain word is still found anywhere in those.
- A double click on a game of the list, and Enter there, open the game in place of the one in
  front; with Ctrl, or with a click of the mouse wheel, the game gets a tab of its own. With several games selected, Enter still gives
  each a tab.
- The right-click menu of the game list has *Next game* (F10) and *Previous game* (Ctrl+F10, on a Mac ⌘F10), so
  that the keys are found.
- Deleted games stay in the list, crossed out, until the database is compacted. What is done with
  the whole list or a selection (export, printing, copying, a player's profile, a search within
  it) leaves them out, the number of games above the list does not count them, and F10 passes
  over them.
- *Maintenance → Delete database* deletes the database in front from the disk, after a warning.
- The *Tablebase* tab also shows positions of eight men in which a white and a black pawn block
  each other on a file (the op1 tables of Lichess), with the number of moves to the next capture
  or promotion (DTC) where there is none to mate.
- Player profile: a favourite line ends with a move of the player, not with what the opponents
  answered - as White `1. e4 e6 2. d4 d5` is no longer a line of its own.

- Sounds of the board: a move, a capture and mate are heard when a move is played or the
  game is stepped through; jumps in the game are silent. In a multiboard of a broadcast that is
  followed, the moves that come are heard on all its boards. *Settings → Sounds* turns them off. The
  sounds are made by the program itself, no recordings are used. On Linux they need the sound
  system ALSA, which the `.deb` package recommends and does not require.

## 1.9.4 – 2026-12-22

- *Import* also reads databases in the oldest format of ChessBase, the one of ChessBase and Fritz
  for DOS: choose the `.cbf` file (its `.cbi` file must be beside it). Games come over with their
  variations, comments, move symbols and start positions; a round and an annotator written into
  the names are taken out of them. A game whose last move alone cannot be read is taken without
  it, with a comment saying so. A game that cannot be read is described in the import report,
  as with the other ChessBase formats.
- The packages of the program and of the library are now under `cz.openchessdb`, and the Maven
  artifact of the library is `cz.openchessdb:openchessdb-core`. The settings are taken over at the
  first start. On a Mac the identifier of the application changed with it (`cz.openchessdb`).

## 1.9.3 – 2026-12-21

- **Opening books of your own beside the opening tree.** A right click on the tabs beside the
  board (*Notation*, *Opening tree*) has *Add an opening book…*: a Polyglot book (`.bin`) or one
  of ChessBase (`.ctg`) becomes a tab of its own, with the moves it has for the position on the
  board. A book is read from the disk, without the internet; the books are remembered, and a
  right click on the tab of a book removes it.
- **The opening tree follows the game.** While the tree or a book is showing, the move the game
  goes on with is picked out among its moves. At the end of the line the arrow to the right plays
  the move picked out in the tree - the first, or the one you clicked.
- A game of a ChessBase database in the newer format whose start position has one word more
  before the number of its move is imported (one game of Mega Database 2027 was refused with
  *unknown word 0000 in the start position*).

## 1.9.2 – 2026-12-21

- **Databases of ChessBase '27 in the newer format (`.2cbh`) are imported.** Their header records
  are 208 bytes long, not 192 as in databases written before; most games of such a database (Mega
  Database 2027) were refused with *the record of the moves is damaged* or *the moves are outside
  their file*, and millions of games were counted as texts. The length is now read from the file.

## 1.9.1 – 2026-12-20

- **Search by material says more** - the line is now *Material, pattern* in *Search games*, and
  [SEARCH.md](SEARCH.md) is a guide to it with examples. Masks written before work as they did.
  - a difference: `R+1 m+1` is White a rook up and Black a minor piece up - the exchange, whatever
    else is on the board; `Q+1 r+2` a queen against two rooks; `P+0` equal pawns;
  - new letters: `M` a minor piece (bishop or knight), `K` the king, `A` any piece;
  - `O` says that each side has one bishop and the two are on squares of different colours;
  - zones: after a colon, the squares the pieces are counted on - `R2:a-h7` two rooks on the
    seventh rank, `p3:f2-7` tripled pawns on the f-file, `P1:d2-7 P0:c2-7,e2-7` an isolated d-pawn;
  - pieces on squares: `Kd3 Pe2 kf2 pe3`, with `_e4` for a square with nothing on it; in braces
    with `H`, `V` or both after them the whole pattern is found shifted along the ranks, the files
    or anywhere: `{Kd3 Pe2 kf2 pe3}HV`. Such a pattern counts the moment it is on the board;
    numbers and zones when they stay for three moves, as before;
  - zones are shifted in braces too: `{P3:a2-7}H` is tripled pawns on any file,
    `{P1:d2-7 P0:c2-7,e2-7}H` an isolated pawn on any file, `{P1:d2 p0:c-e3-7}HV` a passed pawn
    anywhere.
- **Searching in what was found**: *only in the games listed now* in *Search games* keeps a new
  search to the games the list shows - isolated pawns first, then, among those games, a promotion.
- Searching by material, by moves played and by themes is up to a third faster: a game is
  played through without listing all the moves there were at each turn.

## 1.9.0 – 2026-12-19

- **ChessBase databases in the newer format** (`.2cbh`, ChessBase 17 and later) are imported:
  choose the `.2cbh` file - its `.2cbg`, `.2cba` and `.2lid` files are beside it - or a `.cbv`
  archive that holds such a database. The games come over with their data, variations, text
  comments and move symbols, with start positions and Chess960. When games cannot be read, the
  report of the import says what the files hold about the first of them, as for the classic
  format. A source of games on the web can be such a database too: the address of its `.2cbh`
  file, or a zip that holds it.

## 1.8.6 – 2026-12-18

- **Setting up similar positions**: the board on which a position is set up - for a search and
  for a new game from a position - has four new helpers. *Last position* brings back the position
  taken from it last, and with further clicks the two before it. *Swap colours* gives the same
  position from the other side, *Mirror wings* exchanges the king's side and the queen's side,
  and four arrows move all pieces by a file or a rank; a piece pushed over the edge is removed,
  and is back when the pieces are moved the other way.
- **Search by name with an initial**: of several words typed for a name, each now has to begin a
  word of the name. `sobek r` finds Sobek, Rostislav and no longer Sobek, Martin for the r inside
  Martin. A single word is still found anywhere in the name.

## 1.8.5 – 2026-12-17

- **Search by the material on the board**: *Search games* has a new line, *Material*. It takes a
  mask that says, for a piece, how few and how many of them a side has: `Q01R12L11D11N00P05` is no
  or one queen, one or two rooks, a bishop on light squares and one on dark squares, no knight and
  up to five pawns. The letters are `Q R B N P`, `L` for a bishop on light squares and `D` for one
  on dark squares; capital letters are White's pieces and small letters Black's (`Q1 q0r2` is a
  queen against two rooks). One digit is an exact number, and of a piece that is not named there
  may be any number. The material counts when it stays on the board for three moves, and with
  *also from the other side of the board* it is found with the colours changed too. It can be
  combined with moves played and with a theme. The themes stay as they were.
- **More in the moves played**:
  - square brackets hold what may stand in their place - `Q[h5g4]` is the queen to h5 or to g4,
    `[RQ]d8`, `K[gh][12]`, and with commas whole moves: `[Qh5,Ng5,O-O]`;
  - a promotion can be written with the pawn, anywhere on the rank: `P?8=N`, `?8=[NBR]`;
  - `ep` after a pawn's capture finds a capture in passing: `exd6ep`, or `P?x??ep` for any;
  - `++` finds a double check: `Nf6++`, or `???++` by any move;
  - the file or the rank a piece comes from is found where the game writes it: `Nbd7` no longer
    finds the move of an only knight, which a game has as `Nd7` - `Nd7` finds both.
- **A new theme, discovered check**: a move after which a piece other than the one that moved
  gives check.
- The fields *Moves played* and *Material* have a tooltip with a short guide and examples, which
  stays for as long as the mouse is over the field.
- A search by moves played is no longer misread after the language of the application is changed.

## 1.8.4 – 2026-12-17

- **ChessBase databases past two gigabytes**: an import from a ChessBase database whose file of
  moves (`.cbg`) is larger than 2 GB stopped reading games where that file passes 2 GB - every
  game after it was left out as "illegal move". The record of such a game has no room for the
  place of its moves; the place is in the `.cbj` file, which is now read whenever the record
  has none. Keep the `.cbj` file beside the `.cbh` file: without it those games cannot be found,
  and the report of the import now says so. A `.cbj` file that is locked or cannot be read no
  longer stands in the way of the games that do not need it.
- The report of an import that left ChessBase games out shows what the `.cbj` file holds about
  the first of them, too.

## 1.8.3 – 2026-12-16

- **A ChessBase database that cannot be read says why**: when an import from a ChessBase
  database leaves games out because they cannot be read, the report of the import beside the
  log now holds what the files say about the first of them - sizes, records and bytes, no names
  of players - so that sending that one file is enough to look into it. The window with the
  result of the import names the file.
- **Search by moves played and by themes** (a first version): *Search games* has two new lines.
  *Moves played* takes moves one after the other as they are written in a game -
  `Bxh7+ Kxh7 Ng5+` - and finds the games in whose main line they were played, by either side;
  the same moves from the other side of the board (`Bxh2+ Kxh2 Ng4+`) are found too, unless the
  box under the moves is switched off - then only the moves as they are written. `?` stands
  for any piece, file or rank (`?xh7`, `Rd?`), `*` for any move (`Bxh7+ * Ng5+`); `x` takes, `+`
  gives check and `#` mates, and a move without `+` may give check or not. In Czech the pieces
  are written with their Czech letters. *Theme* offers the isolated d-pawn, hanging pawns on the
  c- and d-file, bishops of opposite colours in the middlegame - each has to stay on the board for ten moves -,
  the rook, double rook, queen, bishop and knight endgame (a rook, two rooks, a queen, a bishop
  or a knight each, kings and pawns, for three moves at least), likewise bishops of opposite colours alone, a bishop against a
  knight, two bishops against a bishop and a knight or two knights, two minor pieces against a rook, a rook against a minor piece, a rook and a minor piece against a rook without pawns, a queen against two or more minor pieces or against two rooks, and the pawn endgame, any mate, a mate on
  the back rank and a smothered mate that were played in the game, stalemate, a double check, an underpromotion, and sacrifices - of the
  queen, a rook, the exchange, a bishop or a knight: a piece given up for less by the side that
  goes on to win the game. Both go together with every other
  condition of the dialog, and a game found opens where the moves or the structure begin. Such
  a search plays every game through, on all the processors of the computer, behind a dialog that
  shows how far it is and can stop it: about two hundred thousand games take a second here.
  The position searched for can be changed or dropped afterwards without a new search; a game
  saved with other moves is in the list as long as it still has what was searched for, and a
  game added later shows there too.
  Variations are not looked at. In the library: `ChessDatabase.findPattern`, `GamePattern` and
  `GameFilter.among`.
- **Tablebases on the disk and further options for an engine**: the settings of an engine
  (*Analysis → Engines → Change*) take the folder with Syzygy tablebases on this computer - several
  folders, for instance one with the WDL tables and one with the DTZ tables, are chosen together -
  and the engine is given it as `SyzygyPath` when it starts. *Tablebases without the fifty-move
  rule* is for studies and correspondence chess, where a win that the rule would turn into a draw
  counts as a win (`Syzygy50MoveRule`). *Other options* takes whatever else the engine knows, one
  option a line as `Name = value`; a whole `setoption` command of UCI is taken as it is. All of
  it goes to the engine wherever it is used: as a kibitzer, for automatic comments and for the
  profile of a player. What the engine answers when it starts - how many tablebase files it
  found, or that it does not know an option - is in the tooltip of its name above the kibitzer
  and in the log. Who needs none of this leaves the fields empty.

## 1.8.2 – 2026-12-15

- **The open games come back as they were left**: at the next start every game that is open
  again - in its tab or among the boards of a multiboard - is at the move it was at, in a
  variation too, and its board is turned as it was. Until now each began at its first move.
  The same holds when the language or the size of the letters is changed.
- **Broadcasts of Lichess in a multiboard**: *Database → Broadcast* lists the tournaments
  Lichess relays, with their rounds, in a dialog that can be made larger; a round is chosen there, or by its address from the
  browser (of the round, of one of its games, or of the tournament - then the round being
  played). Its games open side by side in a multiboard called as the round - sixteen
  boards, and a round with more games gets further multiboards, up to eight - and every board
  moves on as the moves are played: at the last move the new one
  shows, who went back in a game stays there, and a game that was written into is left as it
  is. Such a board has a button under it, *Back to the broadcast*: to the last move, without
  what was played or written there, and moving on with the game again. *Save the games of the round into …* in the menu of the tab copies all games of the
  round into the database in front. A game of the round
  opened in a tab of its own keeps its board in the multiboard and is followed in both places. The tab of a round -
  or of such a game - that is followed has a red dot. A round that has
  not begun is waited for - asking for it again offers to stop waiting - and a round is
  followed until Lichess calls it finished, since a game may be added to it later. The empty
  chapter Lichess keeps in a round before its games come is no game: it gets no board and is not saved. The
  games of a broadcast and other games are not mixed: a multiboard of a round takes the games of that round only, and they go into
  no other multiboard. The round is followed while its
  multiboard is open and games are played; a lost connection is taken up again. Lichess reads a round only with the
  access token of an account (permission `study:read`): the application asks for it the first
  time, *Settings → Lichess token* changes it, and it is kept in the settings on this computer
  and sent to Lichess only.
- **A new game never takes the place of a game that is open**: *New game* (Ctrl+N; standard,
  Chess960 or from a position) used to put the new game in the tab in front, after asking
  about the unsaved changes of the game there. Now the game there stays as it is and the new
  one gets a tab of its own; with a multiboard in front it is another board of that
  multiboard, as long as it has room. Only an empty new game nothing was done to gives way.
  *New game in a new tab* is gone from the menu of the button: every new game is one.

- **A window over the whole screen is so again at the next start** (macOS): the green button
  puts a window over the whole screen, which is not what Java calls maximized, so the
  application came back as an ordinary window of the size of the screen. Now it comes back
  over the whole screen, and leaving that mode gives the size the window had before. The
  system lets a window go there only once it shows; it shows in the size of the screen, so
  that the way there is a small step.
- **A window that hangs over an edge of the screen comes back there**: the window used to be
  brought wholly onto its screen at the start, so one that was left partly off the screen, or
  lower than a window of the height of the screen can be, came back somewhere else. It now
  comes back where it was left as long as enough of its title shows; only a window larger
  than the screen is cut to it. And where the system shows the window elsewhere than it was
  placed, it is put back.
- **The website gives another address to write to**: martin@openchessdb.cz.
- **The place of the window is remembered as it changes**: it used to be written down only when
  the application was left by closing its window or by *Quit*. One that was stopped from
  outside - the stop button of an IDE, a signal - came back where it was the time before.

## 1.8.1 – 2026-12-14

- **Several selected games open in a tab each**: with more than one game selected in the list,
  the menu offered only the multiboard. Now *Open in new tabs* there, and Ctrl+Enter, open every
  selected game in a tab of its own and bring the first of them to the front. A game that is
  open already keeps its tab; one command opens at most 16 new tabs and says how many games it
  left out.
- **Games are added to an open multiboard**: while a multiboard is open, the menu of the game
  list has *Add to a multiboard* with the multiboards that are open - the selected games, one
  or several, get a board in the one you pick, beside those it has; the first of them gets the
  focus. As before, a game that is open already is not opened twice and a multiboard takes 16
  games. The menu of the tab of a game (right-click) has the same, and so does dragging the tab
  of a game onto the tab of a multiboard: the game goes out of its tab to the boards of the
  multiboard as it is, with its unsaved changes and what can be taken back.
- **Tabs can be put in another order**: drag the tab of a game or of a multiboard onto another
  tab and it takes that place; dropped after the last tab it becomes the last. On its way the
  tab is seen: its outline follows the pointer, a line marks the place it would take, and the
  tab of a multiboard that would take the game in is framed. The order is the
  one the games come back in at the next start. (The middle of the tab of a multiboard still
  takes a game in; its ends are places among the tabs.)
- **Closing several tabs**: the menu of a tab (right-click) has *Close all tabs*, *Close all to
  the left* and *Close all to the right*. Every game with unsaved changes asks about them; if
  you stay with one, the rest stay open as well.
- **Tabs of games are joined into a multiboard**: the menu of the tab of a game (right-click)
  has *New multiboard with* - another game that has a tab of its own, or all of them. The games
  go side by side as they are, and the multiboard takes the place of the tab that was clicked.
- **A multiboard has a name**: *Rename…* in the menu of its tab (right-click) calls it as you
  like, "Sicilian (4)" instead of "Multiboard (4)"; an empty name takes that back. Without a
  name, a second multiboard is "Multiboard 2", a third "Multiboard 3". The names are what the
  menu of the list offers the multiboards by.
- **The open games are there again at the next start**: the application remembers the saved
  games that were open when it was left - each in its tab, or side by side in its multiboard
  under the name it was given - and which of them was in front, and opens them again with the
  databases. A game that had a window of its own comes back in a tab; every game is at its
  start. Games that were never saved are not kept, and a game that is not there any more - its
  database is not open, or it cannot be read - is passed over.
- **Enter and a double click in the list open in a new tab**: both open the game in a tab of
  its own - Enter several selected games in a tab each - instead of replacing the game in
  front, and the list keeps the focus: the arrow keys and Enter go on to the next game. *Open*
  in the menu of the list still puts the game in place of the one in front, and is called *Open
  in the current tab* now.
- **What is open already is not offered again**: a game is open in one place only - a tab, a
  window or a multiboard. For such a game *Open in a new tab*, *Open as a multiboard* and *Add
  to a multiboard* in the menu of the list are greyed out now, with a hint why, where before
  they only brought the game to the front. Enter and a double click do that as before.
- **A compaction that makes the database larger says why**: the positions of the games added
  last are kept in memory until they are enough for the index on the disk; a compaction writes
  that index whole, so with few deleted games the database can come out a little larger. The
  sizes in the message were right, but looked swapped; now the message says what happened.
- **Initials in the names of the tabs**: the tab and the window of a game name the players with
  the first letter of the first name, "Karpov,A – Kasparov,G", as under the boards of a
  multiboard - so that two players of one surname can be told apart.

## 1.8.0 – 2026-12-14

- **Null moves**: a game can have a move in which a side passes, written `--`. Such moves are in
  games at odds (White moves twice), stand for moves that the score does not have, and show a
  threat in commentary. Until now a line ended at one - in Mega Database 2027 that cut 2,123
  games short, more than half of them in the main line - and a PGN game with one in its main
  line was not imported at all. Now they are read from PGN and from ChessBase databases, kept,
  shown, printed and written to PGN, in the main line and in variations; the position after one
  is found by the position search. *Null move* on the *Annotate* tab (Ctrl+U) enters one. Only a
  side in check cannot pass. The automatic commentary does not judge a pass.
  Games imported before have to be imported again to get their missing moves back. A database
  with null moves is not for older versions of OpenChessDB: they call such a game damaged, and
  cannot build the index of positions of a database that has one.
- For those who use `openchessdb-core`: new are `GameMove.isNull()`, `Move.NULL`, `San.NULL`,
  `Board.canPass()` and `GameCodec.NULL_MOVE`. For a null move `GameMove.from()` and `to()` are
  null, and `San.parse()` gives `Move.NULL` for "--" instead of -1. Gone again, there being
  nothing left to count, is what 1.7.1 added for lines cut at a null move:
  `ImportResult.nullMoves()` (also in the record's constructor), `ImportResult.NOTE_TAG` and
  `NULL_MOVE`, `CbhDatabase.Progress.withNullMoves()` and `GameCodec.Prepared.cutAtNullMove()`.

## 1.7.1 – 2026-12-14

- **The window is where it was**: the application remembers the place and the size of its main
  window, and whether it was maximized, and starts that way the next time. If the screen the
  window was on is not there any more, it opens in the middle of the main screen as before.
- **An import names the games it cut short**: a line that ends at a move that cannot be played
  is cut there, and the result of the import now says in which games - the number of the game
  in the database, its players, the move, and whether it was a null move (a pass, which
  OpenChessDB does not have) or an illegal one; for a ChessBase database also the number of
  the game there. The first ten are in the window, the rest - up to 100,000 - in a file
  beside the log, whose place the window gives; that file also has the reason for the games
  that were not imported, up to 10,000 of them and not just the first twenty. The log says how
  many games were cut, which it did not. A null move is known in all its spellings (`--`, `Z0`,
  `0000`, `@@@@`, `<>`, `null`, `pass`).
- In a multiboard the names under the boards have the first letter of the first name, as in
  "Sobek,M": among several games a surname may well be there twice.

## 1.7.0 – 2026-12-14

- **Several games at once**: every game has a tab of its own above the board, with its own
  board, notation, opening tree and kibitzers. **+** beside the tabs or Ctrl+T begins a new
  game in a new tab, Ctrl+W closes the tab; Ctrl+double-click, Ctrl+Enter or *Open in a new
  tab* in the menu of the game list opens a game beside the ones that are open. A game that is
  open already is not opened twice: its tab comes to the front.
- **A game in a window of its own**: drag the tab of a game out of the tabs, or choose *Open in
  a window of its own* in its menu; closing the window brings the game back among the tabs.
  The window has a ribbon of its own with what is done to a game - the tabs *Game*, *Annotate*
  and *Analysis*. The ribbon and the keys of the main window act on the game of the tab in
  front there; where several games can be seen, the one that commands act on is the one whose
  players are not greyed.
- **Multiboard**: select several games in the list and choose *Open as a multiboard* in its
  menu - they open side by side in one tab, a board each, up to 16 of them. One game has the
  focus, shown by a frame around its board: its notation is beside the boards, the keys and the
  ribbon act on it, and the kibitzers, which the games of the tab share, think about it. A
  click on another board gives the focus to that game. The two buttons under a board move its
  game into a tab of its own, as it is, and take it out of the multiboard.
- **Engines think only about games that can be seen**: the kibitzers of a game whose tab is
  behind another one pause, and go on by themselves when the tab is chosen again.
- The databases stay open once: deleting games, closing or compacting a database and removing
  copies reach every game that is open from it, and unsaved changes are asked about game by game.

## 1.6.4 – 2026-12-12

- **An import says what it left out**: after the import of a ChessBase database the result names
  the records that were deleted in the source and the texts that are not games - both were
  always left out, but without a word, so that the numbers did not add up. The games that could
  not be read are counted by reason ("12× start position: more than eight pawns"), with the first
  of them as examples as before.
- **Progress while positions are indexed**: after a large import the bar shows how much of the
  indexing is done, in percent, in place of running to and fro.
- **Games from a position are marked in the list**: a game that starts from a position of its
  own - a fragment, a study - has a **P** in the last column, beside C for comments and V for
  variations.

- **Keys for the next and the previous game**: Ctrl+↓ and Ctrl+↑ (also F10 and Ctrl+F10) open
  the game listed below and above the one on the board, wherever the keyboard focus is, and
  Enter opens the game selected in the list. With the arrows for moves and variations, a list
  of games can now be played through without the mouse.

## 1.6.3 – 2026-12-12

- **Tournaments on chess-results.com as a source of games**: in *Database → Sources* choose
  *Chess-Results* and give the address of the tournament's page, or its number. The games the
  organisers published come round by round, and a later download asks only for the rounds whose
  number of games changed. It works for any tournament or league there - the Slovak leagues, for
  one.
- **Figurines in the notation**: *Settings → Figurines* writes the pieces in moves as figurines
  (♘f3, ♕xd8+) in place of letters: in the notation, the opening tree, the lines of the kibitzers
  and on paper. They are drawn with the font DejaVu Sans, which comes with the application, so
  they look the same on every system. Games are stored and exported with letters as before, and
  so are the comments an engine writes.
- **Licenses in every package**: `LICENSE`, `THIRD-PARTY.md` and the full texts of the licenses of
  the libraries are now beside the application's jars in the packaged application and in
  `META-INF` of the jars. `THIRD-PARTY.md` names the exact revisions the reader of ChessBase files
  was written after, with the copyright notice of the move tables, the build of the Java runtime
  and where its source is.

## 1.6.2 – 2026-12-08

- **Arrows and coloured squares** on the board: drag with the right mouse button for an arrow,
  click with it for a square; Ctrl, Shift and Alt choose red, green and blue. Drawing the same
  again removes it. They are saved with the move as `[%cal …]` and `[%csl …]` in its comment, as
  ChessBase, Lichess and Chess.com do, so the arrows of games from there are shown as well, and
  those drawn here go out with an export. *Remove comments* removes them too.
- **Sources downloaded by themselves**: in *Database → Sources* each source can be set to be
  downloaded at every start of the application, once a day or once a week. The new games arrive
  in the background, one source after the other, without a tab being opened; a database that is
  open gets them in its list. The status bar says so when a download brought games. Nothing is
  downloaded by itself until it is set for a source.

## 1.6.1 – 2026-12-07

- **Earlier seasons of the federation's own leagues** on chess.cz: once a league is picked in
  the chooser of competitions (Extraliga, 1. liga, 2. liga, the leagues of the young), the
  *Season* box offers every year it was played in. Until now only the regions had a choice of
  season.
- **A runnable jar** comes with every release from this one on: `OpenChessDB-….jar`, the application
  with its libraries in one file, for any system that has Java 25 or newer
  (`java -jar OpenChessDB-….jar`). `dist/jar.sh` builds it.

## 1.6.0 – 2026-12-06

- **An Analysis tab** in the ribbon holds all that is done with engines: the kibitzers and the
  list of engines (from the *Home* tab), the automatic comments and the player profile (from
  the *Annotate* tab). The *Home* tab keeps one button that starts and stops the kibitzers, and
  opens one if there is none.
- **Duplicates**: *Maintenance → Duplicates* looks for the games that are in the
  database more than once: the same players (told by surname and initial, without accents, so
  "Novák, Jan" is "Novak,J"), the same moves, the same result and dates that do not contradict
  each other. On request a game that breaks off is a copy of the game it is the beginning of.
  The copies can be shown in the list or deleted; of each game the copy that says most is kept -
  the longest, the one with comments, the one with a result, the one with more data - and a game
  with comments or with a result is never deleted for one without.
- **Deleted games can be brought back**: *Maintenance → Deleted games* lists the deleted
  games of the database, and *Restore deleted* in the right-click menu of the list returns the
  selected ones under their old numbers. A deleted game was only ever marked; now there is a way
  to take the mark off.
- **Compacting**: *Maintenance → Compact* writes the database anew without its deleted games.
  They are gone for good then - the program warns that this cannot be taken back - and the room
  they took is free, as is the room of earlier versions of edited games. The games are numbered
  anew. The new database replaces the old one only when it is complete.
- **A Maintenance tab** in the ribbon holds the three: Duplicates, Deleted games, Compact.
- **What the automatic comments write is a matter of choice**: the marks of the moves and the
  symbols for the position, the comments in words, the engine's evaluation in numbers after
  every move ("+0.35", from White's side), and the engine's lines as variations - at none, at
  mistakes and inaccuracies, or at every move the engine would have played otherwise. The choice
  is remembered. Before, marks, words and the lines at mistakes were always written.
- **What an export to PGN writes** too: the save dialog asks whether the comments and symbols
  and whether the variations go with the moves - so the bare game, the game with comments only,
  with variations only, or all of it.
- Deleting many games at once is much faster.
- With a large type, the season could not be chosen when picking a competition of chess.cz as
  a source: the box was pushed out of the dialog. Region and season now stay in one row.

## 1.5.1 – 2026-12-05

- **A line of a kibitzer goes into the game with a double click**: its moves are added from the move on
  the board - on at the end of a line, as a variation elsewhere. The board stays where it is,
  and Ctrl+Z takes the line away again.
- **Download Stockfish**: a button in *Engine → Engines* gets the latest Stockfish for the
  computer from the Stockfish project on GitHub, checks the download against the checksum
  given there, and adds the engine to the list - no need to find, unpack and point at it.
- The dialog of the sources says where the games are kept on the computer: the database of the
  source chosen in the list, with the path to select and copy.

## 1.5.0 – 2026-12-05

- **Player profile**: *Annotate → Player profile*, or the right-click menu of the game list,
  makes a report on a player from the games of the database in front - all of them or those in
  the list, for both colours or one. It shows the results by colour, year and strength of the
  opponent, an approximate performance, the length of the games, the most frequent opponents,
  and the opening lines the player goes for, with their names and the score in each. On request
  an engine looks at the latest games and the report adds the frequent mistakes: accuracy,
  mistakes by phase of the game and by the state of the position, won positions not won, kinds
  of mistakes, weak moves repeated in the same position with the better move, and the openings
  that cost most. A number of games in the report lists those games; the report can be saved as
  HTML or printed.
- **Symbols for the position** when annotating: the *Position* button of the *Annotate* tab and the right-click
  menu of the notation offer `=`, `∞`, `+=`, `=+`, `±`, `∓`, `+-` and `-+` for the position after a
  move, next to the symbols for the move itself.
- **Undo and redo** for the game being edited: Ctrl+Z and Ctrl+Y, or the two arrows under the
  board, take back and repeat any change - a move entered, a comment or symbol, a variation
  promoted or deleted, the automatic comments, the game data. A saved game can be undone too.
- The names of the openings come from the table of the Lichess project (public domain, see
  THIRD-PARTY.md). In Czech, the main openings and their best-known lines have their Czech
  names ("Sicilská obrana, Najdorfova varianta"); a Czech name may say less than the English
  one, and a rare opening keeps its English name.
- **Copy the game on the board**: the *Copy* button now asks what to copy - the game on the
  board as it is, saved or not, with the comments just added, or the games selected in the
  list. Ctrl+C outside the list and the right-click menu of the notation copy the game on the
  board too.
- An engine is seen off properly when its work is done: one that does not quit when asked is
  ended, one that still works on is killed, and so is whatever it started - an engine behind a
  start script could go on using the processor after the analysis.

## 1.4.1 – 2026-12-05

- **The Week in Chess** as a source of games: *Database → Sources → Add* offers it next to
  Lichess, Chess.com and chess.cz. The games of the weekly issues are downloaded into a database
  of their own - the latest ten issues, or every issue from the number you give (the site has them
  from 920 on) - and the next download brings only the issues that came out since.

- **A file on the web** as a source of games: give the address of a PGN file, a ChessBase
  database (`.cbh`, the other files of it are taken from beside it), a ChessBase archive (`.cbv`)
  or a zip with any of these, a name for it and the encoding of its texts that are not UTF-8
  (western European or Czech). A later download reads the file only if the
  server says it changed, and adds only the games that are not in the database yet.

## 1.4.0 – 2026-12-04

- **Automatic comments**: *Annotate → Auto-comment* has an engine look at every move of the game
  and writes what it finds into the notation, in the language of the application: `?!`, `?` and
  `??` at the moves that give something away, with a sentence on what they lose ("Loses the
  exchange after 29.Nd4.", "Misses mate in 3.", "Lets the win slip; the position is level now.")
  and the better move with its line as a variation; `!` at only moves and sacrifices; and a note
  at the end on how precisely each side played. You choose the engine, the time per move and
  whose moves to comment.
- **Remove comments**: *Annotate → Remove comments* (in the *Text* group) takes all comments and symbols out of the
  game, and the variations too if you say so.
- **A game list in a window of its own**: drag the tab of a database out of the tabs, or right-click
  it and choose *Open in a window of its own*, and its game list becomes a separate window - to
  see two databases at once, or to put a list on a second screen. The board stays the one of the
  main window: a game opened from the list is shown there. Closing the window brings the list
  back among the tabs.
- **Font size**: *Settings → Font size* offers five sizes of the letters, from small to half as
  large again as normal; lists, buttons and spacing grow with them.
- **Mouse wheel**: turning the wheel over the board plays the game - towards you a move forward
  along the main line, away from you a move back.

## 1.3.0 – 2026-12-04

- **Import of ChessBase databases**: *Import* now also takes a database in ChessBase's classic
  format - its `.cbh` file, or the `.cbv` archive it was packed into - and brings in its games
  with their data, variations, text comments and move symbols. The *Encoding* of the import dialog
  says how to read names and comments that are not UTF-8 (windows-1250 for Czech databases). Not
  read yet: the newer `.2cbh` format, archives with a password (`.cbz`), coloured arrows and
  squares, clock times and engine evaluations, and the texts between the games; a game that cannot
  be read is reported and left out.
- **Endgame tablebase**: once at most seven men are left and nobody may castle, a *Tablebase* tab
  appears beside the notation and the opening tree. It shows, from the Syzygy tablebase of
  Lichess, every move that can be played, who wins after it with perfect play (the fifty-move
  rule included), the number of moves to mate where the tables know it, and DTZ. Double-click a
  move to play it. Like the opening tree, it asks Lichess only while the tab is showing.
- **Updates**: once a day, when it starts, OpenChessDB asks GitHub for the latest release and says
  in the status bar when a newer version is available; a click opens its page. Nothing is
  downloaded or installed by itself. *Settings → Updates* looks at once and has the switch for the
  look at the start.
- **Setting up a position**: a right click on a square puts the selected piece there in the other
  colour, so both sides can be set up without going back to the palette. (It used to remove the
  piece; for that, click the piece with itself selected, drag it off the board, or use *Erase*.)

## 1.2.1 – 2026-12-04

- **Opening tree**: a second tab beside the notation shows, for the position on the board, the
  moves masters played, their results and the best-known games, from the opening explorer of
  Lichess. A double click plays a move or opens a game. The explorer is asked only while the tab
  is showing. Games selected among the best-known ones are copied with Ctrl+C or put into an
  open database from the right-click menu.
- The project has a website, in English and Czech (`docs/`, served by GitHub Pages).

## 1.2.0 – 2026-12-04

- **Sources**: the games of a player on Lichess or Chess.com are downloaded into a database of
  their own (*Database → Sources*). The download runs in the background, can be stopped and goes
  on where it ended; the next one fetches only the new games. Games of chess variants other than
  Chess960 are left out.
- Team competitions of the Czech chess federation are a source too: choose a league or a regional
  competition of any season from www.chess.cz, or paste the address of its page. The PGN files
  attached to it are read again only when they change, and a game that is in more than one file
  is taken once.
- **Copy to database** in the right-click menu of the game list copies the selected games straight
  into another open database.
- The *Import PGN* and *Export PGN* buttons are now called *Import* and *Export*, to make room.
- **Follow the board**: a box above the game list. While it is ticked, the list shows the games
  with the position on the main board and changes with every move made or replayed there.
- Releases come with checksums (`SHA256SUMS`), signed with the key in `KEYS`, and every package
  with an attestation that GitHub built it from this repository; see *Checking a download* in the
  README.

## 1.1.1 – 2026-12-03

### Added
- **Chess960 (Fischer random chess).** Games of Chess960 are imported from PGN – recognised by
  their `Variant` tag or by castling rights that standard chess does not have –, stored, replayed,
  searched by position and exported again. *New game* now opens a small menu: a standard game, a
  Chess960 game from one of the 960 start positions (by number or drawn at random) or a game from
  any position set up on the board. Castle by moving the king onto the rook or onto the square it
  ends on. The engines are told that the game is Chess960; an engine that does not know the
  variant says so instead of analysing nonsense. In the game list the ECO column shows
  *960* for these games, and the search dialog can show only them. Databases of standard games
  are read and written exactly as before.
  (Library: `Chess960`, `Board.fromFen(fen, chess960)`, `Board.isChess960()`, `isCastling(move)`,
  `GameFilter.chess960()`, `GameInfo.chess960()`; a Chess960 start position is stored with its
  castling rights by the files of the rooks, and castling in it is the king's move onto the rook.)
- **New game from a position.** *New game → Game from a position…* starts a game from a position
  set up in the position editor.

## 1.1.0 – 2026-12-03

### Changed
- **New name: OpenChessDB.** The application was called Tabiya; another chess program already
  carries that name. The database format and the `.tby` extension are unchanged, so existing
  databases open as before, and the settings (language, theme, engines, open databases) are taken
  over on the first start. The log now lives in a folder named after the new name, and the Linux
  package is called `openchessdb` – remove the old `tabiya` package by hand.
  (Library: the Maven artifact is now `cz.technecium:openchessdb-core` and the packages are under
  `cz.technecium.openchessdb`.)

## 1.0.5 – 2026-12-03

### Added
- **Printing.** *Database → Print* (Ctrl+P) and *Print…* in the right-click menu of the game list
  print the game on the board or the games selected in the list – without a selection, all games
  listed. The pages are set like a chess book: two columns, players and event as a heading, the
  main line in bold, variations in parentheses, comments in italics, in the notation of the
  language chosen. A preview shows the pages before they go to the printer; each game can start
  on a new page and the text can be justified or left ragged on the right, in one of three sizes of type. No library was added: the print dialog of the system does the printing and, where
  the system offers it, the saving as PDF.
- **Diagrams.** *Annotate → Diagram* (also in the right-click menu of a move) asks for a diagram
  of the position after that move when the game is printed; the notation shows it as *[diagram]*.
  It is stored the way ChessBase does it, as `[#]` in the comment, so it survives a PGN export and
  import. In addition, the print dialog can put a diagram after every so many moves.

## 1.0.4 – 2026-12-03

### Fixed
- A paused kibitzer started to analyse again as soon as another move was shown.
- Closing a kibitzer while its engine was still starting left the engine running in the background.
- After the columns of the game list had been dragged into another order, a click on a column
  header sorted by the wrong column.
- A database reached by a link, or written in another letter case, could be opened in a second
  tab next to itself.
- *Game data* replaced an unusual result (anything but `1-0`, `0-1`, `1/2-1/2`, `*`) by `*`.
- Adding a program that is not a chess engine could freeze the window for up to 15 seconds.
- Smaller things: a line of the previous position could flash in a kibitzer, an engine that quit
  at once was reported as "stopped" instead of "could not be started", the right-click menu of
  the game list kept the colours of the previous theme, and the saved-state label wrote the game
  number with a thousands separator.

## 1.0.3 – 2026-12-02

### Added
- **Saved or not?** The header of the game shows whether the game in the editor is saved: grey for
  an empty new game, red for a game that was never saved or has unsaved changes, green with the
  database and the game number once it is saved.
- **Search games dialog.** *Search → Games* (Ctrl+G) and the *Filter…* button under the game list
  open a dialog with every search condition in one place: White and Black (also regardless of
  colours), event, site, date range, Elo range (both players, at least one, or the average), round,
  ECO range, number of moves, results, games with comments or variations, and a position. The
  player field under the list stays as a quick filter and narrows the result further.
  (Library: `GameFilter` gained `site`, `dates`, `elo`, `rounds`, `moves`, `results`, `commented`,
  `withVariations`, `ignoreColours` and `and`; the command line `--site`, `--date`, `--elo`,
  `--round` and `--moves`.)
- **Round column.** The game list shows the round and sorts by it: by round first and then by the
  number after the dot (1.1, 1.2, 2.1, 2.2, … 10.1). Databases made by earlier versions work as
  they are. (Library: `SortBy.ROUND`; the header keeps the sub-round in two of its reserved bytes.)
- **Deleting from the game list.** *Delete* now deletes the games selected in the list – several
  at once if you like – also with the Delete key and from the right-click menu.

### Fixed
- After a game had been deleted, *Delete* did nothing until another game was opened: it only ever
  deleted the game on the board.

### Changed
- **A game keeps its number when its moves are edited.** Until now, saving a game whose main line
  had changed deleted it and added it again at the end of the database. (Library:
  `ChessDatabase.replaceGame` now always returns the id it was given.)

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
- **Log file.** OpenChessDB writes a log of what it does: start, databases opened and closed, imports
  and exports, engines, and every error. *Settings → Log* opens the folder with the log files, so
  that they can be sent along with a problem report.
- **Unexpected errors are reported.** If something goes wrong that the application did not expect,
  a dialog says so and names the log file, instead of the error passing unnoticed.

### Fixed
- The `.deb` package could not be installed on systems where the ALSA sound library has a different
  package name than on the build machine. OpenChessDB makes no sound, so the package no longer asks
  for it.

### Changed
- The README explains which file to download for which system and links straight to the latest
  release.

## 1.0.1 – 2026-12-02

### Added
- **Dark mode.** *Settings → Dark mode* switches the look in place; the game, the open databases
  and the running kibitzers stay as they are. On the first start OpenChessDB follows the appearance set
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
