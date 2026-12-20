# Searching for material and patterns

A guide to the line **Material, pattern** of the *Search games* dialog (Ctrl+G). [Česky](SEARCH.cs.md)

The line takes a **mask**: conditions with spaces between them, which a position has to meet all
at once. OpenChessDB plays through the main lines of the games and finds those in which such a
position arose; a found game opens at the move where it did.

The letters in this guide are the English ones. In the Czech version of the application the
Czech letters are written (see the [Czech guide](SEARCH.cs.md)).

## Letters

| Letter | Meaning |
|---|---|
| **Q R B N P** | queen, rook, bishop, knight, pawn |
| **L D** | a bishop on light squares, a bishop on dark squares |
| **M** | a minor piece: a bishop or a knight |
| **K** | the king |
| **A** | any piece of the side, king and pawns included |

A capital letter is a white piece, a small letter a black one: `R` is a white rook, `r` a black one.

## Numbers

After the letter come the fewest and the most. One digit means "exactly so many".

| Mask | Meaning |
|---|---|
| `R1` | White has exactly one rook |
| `R12` | White has one or two rooks |
| `N0` | White has no knight |
| `P05` | White has up to five pawns |
| `M2 m1` | White has two minor pieces, Black one |
| `Q1R0B0N0 q1r0b0n0` | a queen ending: a queen each and no other piece |
| `R1P1 r1p0 Q0B0N0 q0b0n0` | rook and pawn against rook |

Of a piece the mask does not name there may be any number. So `R1 r1` finds positions with
queens too; add `Q0 q0` to leave them out.

## Differences

With `+` the numbers say **how many more** the side has than the other. The rest of the material
does not matter, so the exchange is found with other pieces on the board as well.

| Mask | Meaning |
|---|---|
| `R+1 m+1` | the exchange: White a rook up, Black a minor piece up |
| `R+1 m+2` | a rook against two minor pieces |
| `Q+1 r+2` | a queen against two rooks |
| `Q+1 r+1 m+1` | a queen against a rook and a minor piece |
| `Q+1 m+3` | a queen against three minor pieces |
| `R+2 m+3` | two rooks against three minor pieces |
| `P+1` | White is a pawn up |
| `P+12` | White is one or two pawns up |
| `P+0` | as many pawns as the other side |
| `R+1 m+1 Q0 q0` | the exchange without queens |
| `M+1 P+0 Q0R0 q0r0` | a minor piece up with equal pawns, without heavy pieces |

A capital letter is White's advantage, a small letter Black's. With *also from the other side of
the board* ticked both are found.

## Zones

After a colon comes a **zone**: the squares the pieces are counted on. A zone is made of parts
with commas between them.

| Part | Meaning |
|---|---|
| **e7** | a square |
| **a-h7** | a rank (the files a to h on the seventh rank) |
| **f2-7** | a part of a file (f2 to f7) |
| **c-f2-3** | a rectangle (the files c to f, the ranks 2 to 3) |
| **a2-c4** | a line from a square to a square: a diagonal, or a part of a rank or a file |

| Mask | Meaning |
|---|---|
| `R2:a-h7` | two white rooks on the seventh rank |
| `r2:a-h2` | two black rooks on the second rank |
| `R1:a-h7 R1:a-h8` | a rook on the seventh and a rook on the eighth rank |
| `P2:d2-7` | doubled white pawns on the d-file |
| `p3:f2-7` | tripled black pawns on the f-file, wherever they stand |
| `P1:d2-7 P0:c2-7,e2-7` | an isolated white d-pawn: no white pawn on the c- and e-files |
| `P1:d2-7 P0:c2-7,e2-7 p0:d2-7` | the same, and no black pawn on the d-file |
| `P1:c2-7 P1:d2-7 P0:b2-7,e2-7` | hanging pawns on the c- and d-files |
| `P1:d5 p0:c-e6-7` | a passed white pawn on d5: no black pawn before it or beside its path |
| `B1:a1-h8` | a white bishop on the long diagonal |
| `N1:d5,e5` | a white knight on d5 or e5 |
| `N1:c-f4-5 p0:c-f6-7` | a white knight in the centre that no black pawn of the 6th and 7th rank reaches |
| `A0:a-h3-6` | no white piece on the four ranks in the middle |
| `P+2:a-c2-7` | White has two pawns more on the queenside |
| `K1:a-c1-2 k1:f-h7-8` | castled to opposite sides |

The same piece may be named several times, each time with another zone. Zones stand in for the
"Or-board" and the "Exclude-board" of other programs: "at least one" is `P19:d2-7`, "none" is
`P0:c2-7`.

## Opposite-coloured bishops

The letter `O` alone says that each side has exactly one bishop and that the two stand on squares
of different colours.

| Mask | Meaning |
|---|---|
| `O` | opposite-coloured bishops, with anything else |
| `B1 O b1 Q0R0N0 q0r0n0` | an ending of opposite-coloured bishops with pawns |
| `O R1 r1 Q0N0 q0n0` | rooks and opposite-coloured bishops |
| `L2` | two white bishops on light squares |
| `L1 D0 l1 d0` | bishops of the same (light) colour |

## Pieces on squares

A letter and a square say that the piece stands on the square. `_` before a square says that
nothing stands on it. What is on the other squares does not matter.

| Mask | Meaning |
|---|---|
| `Kd3 Pe2 kf2 pe3` | white king d3 and pawn e2 against king f2 and pawn e3 |
| `Kg1 Rf1 Pf2 Pg2 Ph2` | White castled short, the pawns unmoved |
| `Bg2 Pf2 Pg3 Ph2` | a fianchetto on the kingside |
| `Pd4 Pe4 _d5 _e5` | a white pawn centre with free squares before it |
| `Nd5 _c6 _e6` | a knight on d5, nothing on c6 and e6 |
| `Ad4 ae5` | some white piece on d4 and some black piece on e5 |
| `Mf3 mf6` | minor pieces on f3 and f6 |
| `qd3` | the black queen on d3 |

## Shifting a pattern

Pieces in braces are a **pattern** that may be shifted as a whole: `H` after the brace means
along the ranks, `V` along the files, `HV` both. A pattern never goes round the edge of the
board, and a place where a pawn would stand on the first or the eighth rank is not tried.

| Mask | Meaning |
|---|---|
| `{Kd3 Pe2 kf2 pe3}HV` | these four anywhere on the board |
| `{Kd3 Pe2 kf2 pe3}H` | the same on the same ranks only, on any files |
| `{Pe5 pd5 pf5}H` | a white pawn on the 5th rank between two black ones |
| `{Pd5 pd6}HV` | a blocked white pawn, anywhere |
| `{Pd4 Pd5}HV` | doubled white pawns one right behind the other, anywhere |
| `{Ra7 Rb7}H` | two white rooks side by side on the seventh rank |
| `{Nd6 pd7}H` | a white knight before a black pawn on the 7th rank |
| `{Kg1 Pf2 Pg2 Ph2 _f1 _h1}H` | a king behind three pawns with no piece beside it on the first rank |
| `{Kd3 Pe2}HV {kf2}HV` | two patterns: each is found on its own, each anywhere |
| `{Pd5 pd6}HV Q0 q0` | a pattern together with numbers |

Pieces outside braces are not shifted: in `{Kd3 Pe2}HV kg8` the black king stands on g8.

## Shifting zones

Numbers with zones may stand in braces too, and their zones are shifted with the pattern. That
says "on any file" or "on any rank".

| Mask | Meaning |
|---|---|
| `{P3:a2-7}H` | tripled white pawns on any file |
| `{P2:a2-7}H` | doubled white pawns on any file |
| `{P1:d2-7 P0:c2-7,e2-7}H` | an isolated white pawn on any file |
| `{P1:d2 p0:c-e3-7}HV` | a passed white pawn anywhere |
| `{P0:a2-7 p0:a2-7}H` | an open file: a file without pawns |
| `{R2:a-h2}V` | two white rooks on the same rank |
| `{R1:a1-8 P0:a2-7}H` | a white rook on a file without white pawns |
| `{Kg1 P3:f-h2}H` | a king on the first rank with three pawns before it on the 2nd rank |
| `{P+2:a-c2-7}H` | two pawns more on some three files side by side |

What has to stay on the board when a pattern is shifted is what asks for pieces: the pieces on
squares and the zones with a number of at least 1 (or with a difference, `+`). A zone that may be
empty (a number from 0) goes along and is cut at the edge. That is why the mask of the isolated
pawn finds pawns on the a- and h-files too, which have one file beside them. Write a passed pawn
on its lowest square (`d2`) with the whole zone before it (`c-e3-7`): shifted up, the zone is cut
at the top.

A mask of numbers and zones alone counts after three moves, in braces as well.

## Also from the other side of the board

With *also from the other side of the board* ticked (it is, until you untick it) the same is
found with the colours changed too: white pieces become black, the first rank the eighth, and a
bishop on light squares one on dark squares. So `R2:a-h7` also finds two black rooks on the
second rank, and `{Kd3 Pe2 kf2 pe3}HV` the same trap with Black's king and pawn. The files stay.

## How long the position has to stay

- A mask with **pieces on squares** counts the moment the position is on the board.
- A mask of **numbers, differences and zones** alone counts when it stays for **three moves**
  (six plies) on end. That leaves out the moment in the middle of an exchange.

## Together with the other conditions

The mask goes together with everything else in the dialog: players, dates, result, theme and the
moves played. A game has to meet all of it. Narrowing by players or years makes the search
faster, as fewer games are played through.

## Searching in what was found

**Only in the games listed now** keeps a new search to the games the list shows at that moment.
The conditions of the search before are not kept, only its games. That allows a search in steps:

1. Write `P1:d2-7 P0:c2-7,e2-7` into *Material, pattern* and search: games with an isolated d-pawn.
2. Open the dialog again, clear the mask, tick *only in the games listed now* and write `d8=N`
   into *Moves played*: of the games found, those in which a pawn was promoted to a knight on d8
   remain.

The second search does not know that the promoted pawn is the isolated one, so a few games too
many remain; looking through them is quicker than refining a query.

## Things to watch

- **Put spaces between conditions.** Writing them together as before (`Q01R12`) still works, but
  a comma after a zone makes the zone longer: `P0:c2-7,e2-7` is one condition with two files.
- **`b` and `d` are pieces and files.** The place decides: after the letter of a piece comes
  either a number (`b1` is one black bishop) or a square (`bb1` is a black bishop on b1).
- **Put a space after the shifts `H` and `V`.**
- **A bishop by the colour of its squares cannot stand on a square**: `Le4` is refused, write `Be4`.
- **A zone outside braces is not shifted.** `P3:f2-7` is the f-file; "on any file" is
  `{P3:a2-7}H`.
- Only main lines are searched, not variations.
- When a mask cannot be read, the application says from where on.

## Speed

A search by mask plays through every game that meets the other conditions. On a database of
4.5 million games it took 7 to 12 seconds on a six-core machine; shifted patterns are somewhat
slower than numbers and zones.
