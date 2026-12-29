# Third-party content

OpenChessDB itself is under the MIT License (see [LICENSE](LICENSE)). It contains or is distributed
with the following work of others. This file and the full texts of the licenses named in it
(folder [licenses](licenses)) are inside every package: in `META-INF` of the jars and beside the
application's jars in the packaged application. The licenses of the Java runtime are in its folder
`legal`.

## Chess pieces

The drawings of the chess pieces (`tools/pieces/cburnett/*.svg`,
`openchessdb-ui/src/main/resources/cz/openchessdb/ui/pieces.txt` made from them, and their copies
for the page of a lesson in `openchessdb-cloud/src/main/resources/static/`) are by
Colin M.L. Burnett, published on [Wikimedia Commons](https://commons.wikimedia.org/wiki/Category:SVG_chess_pieces)
under several licenses of the user's choice. OpenChessDB uses them under the BSD 3-Clause License:

```
Copyright (c) Colin M.L. Burnett
All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this
   list of conditions and the following disclaimer.

2. Redistributions in binary form must reproduce the above copyright notice,
   this list of conditions and the following disclaimer in the documentation
   and/or other materials provided with the distribution.

3. Neither the name of the copyright holder nor the names of its contributors
   may be used to endorse or promote products derived from this software
   without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

## The ChessBase database format

OpenChessDB reads databases in ChessBase's classic format (`.cbh`) and the archives they are
packed into (`.cbv`). The formats are not published.
The reader (`openchessdb-core/src/main/java/cz/openchessdb/db/cbh`) was written for
OpenChessDB in Java, after the description of the format and the Rust source of
[cbvault](https://github.com/itshak/cbvault), which in turn is a port of `cbformat` in
[oschess-cb-bridge](https://github.com/asavis/oschess-cb-bridge) (its MIT-licensed versions 1.0.0
and 1.0.3). The four byte tables of the move encodings in `CbhTables.java` are data taken over from
there; cbvault credits [asdfjkl/cbh2pgn](https://github.com/asdfjkl/cbh2pgn) (MIT) for them. The
unpacking of archives (`CbvArchive.java`) was written from cbvault's description of the container
alone (`docs/format-spec-uncbv.md`, a statement of the format's facts that names the GPL program
[uncbv](https://github.com/antoyo/uncbv) as where they were learnt); no code of uncbv was read or
used.

The reader of the newer format (`.2cbh`, in `Cb2Database.java` and `Cb2Moves.java`) is no port of
anyone's code. From cbvault's description of that format (`docs/format-spec-2cbh.md`) it has the
facts stated there: the length of a header record, the 26 bytes a record of moves or annotations
begins with, that moves are words of 16 bits, and the values of the marks among them. Everything
else - the numbering of the moves, start positions and Chess960, the header fields, the file of
names, the items of annotations - was worked out for OpenChessDB by comparing a database that
exists in both formats (cbvault's public test corpus of games from Lichess, CC0) with what the
reader of the classic format gives for it, and was then checked on a larger database.

The reader of the oldest format (`.cbf` with `.cbi`, in `CbfDatabase.java`) is no port of anyone's
code either. No description of that format was published. Its facts - how the game data, the
names and the moves are made unreadable, what the bytes of the game data mean, the order in which
ChessBase listed the moves of a position, and how comments and start positions are stored - were
learned from what two programs under the GPL do: CBUFF 0.9.0 (Anjo Anjewierden and Horst Aurisch,
1993) and [Scidb](https://scidb.sourceforge.net/) (Gregor Cramer). The reader was written anew
from those facts and checked on a database that came with Fritz 3; no code of either was used.

What was worked from, exactly:

| Project | Revision | License of that revision |
|---|---|---|
| cbvault | version 0.4.0, commit `09326bbcd8232ac766ff0d5530d38267db956930`, as of 4 December 2026 | MIT |
| oschess-cb-bridge, through cbvault | commits `ca9e8f8e4389edd6430f02a14b33ff53552bcadc` (v1.0.0) and `bffebfc498d52b4e4631aed32b2f8e8194d125ff` (v1.0.3), the ones cbvault names as its source | MIT |
| asdfjkl/cbh2pgn, through both | the four tables of 256 bytes only | MIT |

Later revisions of oschess-cb-bridge are under the AGPL; nothing of them was read or used. Neither
was any code under the GPL or the AGPL: the programs of that kind that cbvault names (scidb, libcbh,
uncbv, Source2Metal, FelixKling/cbh2pgn) it runs only to compare results with, and OpenChessDB does
not use them at all. The archive in the tests (`sample.cbv`) was made for OpenChessDB by a generator
of its own and holds invented games.

The three projects are under the MIT License:

```
Copyright (c) 2026 cbvault Contributors
Copyright (c) 2026 the oschess-cb-bridge contributors
Copyright (c) 2022 Dominik Klein

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

OpenChessDB is an independent open-source application that reads ChessBase's database files for
the sake of interoperability. "ChessBase" is a trademark of its owner and only names the format
here. OpenChessDB is not affiliated with, endorsed by or sponsored by ChessBase GmbH.

## Opening books

The opening tree reads opening books in two formats; no code of another reader is in OpenChessDB
for either.

- **Polyglot** (`.bin`): the format is published by its author, Fabien Letouzey, with the 781
  constants of the key of a position (`PolyglotKeys.java`).
- **ChessBase** (`.ctg`, `.ctb`, `.cto`): the format was never published. `CtgBook.java` was
  written from its public description, *The CTG (Chessbase book) format, unofficial
  specification, version 0.2* (2007, by Steinar H. Gunderson, placed in the public domain), from
  which it has the table of 64 numbers for the sum over a position and the codes of the moves.
  The codes of a third queen, rook, bishop or knight, which that description does not have, and
  the one code it has twice, are as later readers list them ([jja](https://git.sr.ht/~alip/jja),
  [daydreamer](https://github.com/AaronBecker/daydreamer)) - facts of the format, taken as a
  list, not as code. The reader was checked against a book that exists in both formats.

## Names of the openings

The table of opening names (`openchessdb-ui/src/main/resources/cz/openchessdb/analysis/openings.tsv`)
is that of the [chess-openings](https://github.com/lichess-org/chess-openings) project of Lichess,
its five files put together. Its authors have released it into the public domain under the
[CC0 Public Domain Dedication](https://creativecommons.org/publicdomain/zero/1.0/).

## DejaVu Sans

The figurines of the pieces in moves are drawn with the font
[DejaVu Sans](https://dejavu-fonts.github.io/), version 2.37
(`openchessdb-ui/src/main/resources/cz/openchessdb/ui/DejaVuSans.ttf`, the file of its
release, unchanged). The fonts are Copyright (c) 2003 by Bitstream, Inc. (Bitstream Vera), with
glyphs Copyright (c) 2006 by Tavmjong Bah (Arev); the changes of the DejaVu project are in the
public domain. Its license is in [licenses/DejaVu-Fonts.txt](licenses/DejaVu-Fonts.txt).

## FlatLaf

The look and feel, [FlatLaf](https://www.formdev.com/flatlaf/) 3.8 by FormDev Software GmbH, is
used unchanged as a library under the Apache License 2.0
([licenses/Apache-2.0.txt](licenses/Apache-2.0.txt)). Its source is at
<https://github.com/JFormDesigner/FlatLaf>.

## Logback and SLF4J

The log is written with [Logback](https://logback.qos.ch/) 1.5.38 (`logback-classic` and
`logback-core`) by QOS.ch. Logback is offered under the Eclipse Public License 1.0 or the LGPL 2.1;
OpenChessDB uses it, unchanged, under the Eclipse Public License 1.0
([licenses/EPL-1.0.txt](licenses/EPL-1.0.txt)). Its source code is available at
<https://github.com/qos-ch/logback>. The license of OpenChessDB does not apply to Logback, and
QOS.ch and Logback's other contributors give no warranty and take no liability for it.

Logback is reached through the API of [SLF4J](https://www.slf4j.org/) 2.0.17, which is under the
MIT License ([licenses/SLF4J-MIT.txt](licenses/SLF4J-MIT.txt)), Copyright (c) 2004-2022 QOS.ch Sarl
(Switzerland).

No other library is inside the application; the tests use JUnit, which is not distributed with it.

## Java runtime

Every package but the `.jar` contains a Java runtime: a part of the
[Eclipse Temurin](https://adoptium.net/temurin/) build of OpenJDK 25, cut down with the JDK's own
tools `jlink` and `jpackage` to the modules the application uses, and otherwise unchanged. It is
licensed under the GNU General Public License, version 2, with the Classpath Exception; that
license, and the licenses of what OpenJDK itself contains, are in the folder `legal` of the runtime
inside the package. The file `release` beside it names the exact version. The source code of that
version is published by the Eclipse Adoptium project: <https://adoptium.net/temurin/releases/>
(*Source code archives*) and <https://github.com/adoptium/jdk25u>.

## What is downloaded, not distributed

OpenChessDB comes with no games and no chess engine. What the user asks it to download comes from
its publisher and stays under the publisher's terms: games from Lichess, Chess.com, The Week in
Chess, www.chess.cz, chess-results.com or an address the user gives, the answers of the opening explorer and the
endgame tablebase of Lichess, and [Stockfish](https://stockfishchess.org/), which is under the
GPL 3 and is fetched from its own releases.

## chess.js

The page of a lesson for browsers (`openchessdb-cloud/src/main/resources/static/`) knows the rules
of chess from [chess.js](https://github.com/jhlywa/chess.js) 1.4.0 by Jeff Hlywa, which the service
hands out unchanged as `chess.js`; it is used under the BSD 2-Clause License, whose text is beside
it in `chess.js.LICENSE.txt`.

## LiveKit

Where the service of the lessons has video of its own, the page of a lesson talks to a
[LiveKit](https://livekit.io) server with [livekit-client](https://github.com/livekit/client-sdk-js)
2.26.3, which the service hands out unchanged as `livekit-client.umd.js`; it is used under the
Apache License 2.0, whose text is beside it in `livekit-client.LICENSE.txt`. The LiveKit server
itself (Apache License 2.0) is not part of OpenChessDB: `dist/deploy-cloud.sh` downloads it from
its releases to the server it is to run on.

## Spring Boot

The service of the lessons (`openchessdb-cloud`) is a [Spring Boot](https://spring.io/projects/spring-boot)
application; its jar holds Spring Boot, the Spring Framework, Apache Tomcat, Micrometer, Jackson,
Hibernate Validator, Logback and SLF4J, each under its own license - the Apache License 2.0 for
most, the Eclipse Public License 1.0 or LGPL 2.1 for Logback and MIT for SLF4J. None of them is
part of the desktop application.
