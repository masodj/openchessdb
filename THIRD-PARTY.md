# Third-party content

OpenChessDB itself is under the MIT License (see [LICENSE](LICENSE)). It contains or is distributed
with the following work of others.

## Chess pieces

The drawings of the chess pieces (`tools/pieces/cburnett/*.svg`, and
`openchessdb-ui/src/main/resources/cz/technecium/openchessdb/ui/pieces.txt` made from them) are by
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
The reader (`openchessdb-core/src/main/java/cz/technecium/openchessdb/db/cbh`) was written for
OpenChessDB in Java, after the description of the format and the Rust source of
[cbvault](https://github.com/itshak/cbvault), which in turn is a port of `cbformat` in
[oschess-cb-bridge](https://github.com/asavis/oschess-cb-bridge) (its MIT-licensed versions 1.0.0
and 1.0.3). The four byte tables of the move encodings in `CbhTables.java` are data taken over from
there; cbvault credits [asdfjkl/cbh2pgn](https://github.com/asdfjkl/cbh2pgn) (MIT) for them. The
unpacking of archives (`CbvArchive.java`) was written from cbvault's description of the container
alone (`docs/format-spec-uncbv.md`, a statement of the format's facts that names the GPL program
[uncbv](https://github.com/antoyo/uncbv) as where they were learnt); no code of uncbv was read or
used. All three projects named first are under the MIT License:

```
Copyright (c) 2026 cbvault Contributors
Copyright (c) 2026 the oschess-cb-bridge contributors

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

OpenChessDB is not affiliated with ChessBase GmbH; "ChessBase" is their trademark and names the
format here.

## Names of the openings

The table of opening names (`openchessdb-ui/src/main/resources/cz/technecium/openchessdb/analysis/openings.tsv`)
is that of the [chess-openings](https://github.com/lichess-org/chess-openings) project of Lichess,
its five files put together. Its authors have released it into the public domain under the
[CC0 Public Domain Dedication](https://creativecommons.org/publicdomain/zero/1.0/).

## FlatLaf

The look and feel, [FlatLaf](https://www.formdev.com/flatlaf/) by FormDev Software GmbH, is used
as a library under the Apache License 2.0.

## Logback and SLF4J

The log is written with [Logback](https://logback.qos.ch/) by QOS.ch, used as a library under
the Eclipse Public License 1.0 (it is dual-licensed with the LGPL 2.1), through the API of
[SLF4J](https://www.slf4j.org/), which is under the MIT License.

## Java runtime

The packaged application contains a Java runtime (OpenJDK), licensed under the GNU General Public
License, version 2, with the Classpath Exception.
