# Hledání materiálu a vzorků

Návod k řádku **Materiál, vzorek** v dialogu *Hledat partie* (Ctrl+G). [English](SEARCH.md)

Do řádku se píše **maska**: podmínky oddělené mezerami, které má pozice splnit všechny najednou.
Program přehraje hlavní varianty partií a najde ty, ve kterých taková pozice nastala; nalezená
partie se otevře na tahu, kde to bylo.

Písmena v tomto návodu jsou česká, jak se píší v českém prostředí. V anglickém prostředí se píší
anglická (viz [anglický návod](SEARCH.md)).

## Písmena

| Písmeno | Význam |
|---|---|
| **D V S J P** | dáma, věž, střelec, jezdec, pěšec |
| **B C** | bělopolný střelec, černopolný střelec |
| **M** | lehká figura: střelec nebo jezdec |
| **K** | král |
| **A** | jakýkoli kámen strany, včetně krále a pěšců |

Velké písmeno je bílý kámen, malé černý: `V` je bílá věž, `v` černá.

## Počty

Za písmenem je nejmenší a největší počet. Jedna číslice znamená „právě tolik“.

| Maska | Význam |
|---|---|
| `V1` | bílý má právě jednu věž |
| `V12` | bílý má jednu nebo dvě věže |
| `J0` | bílý nemá jezdce |
| `P05` | bílý má nejvýš pět pěšců |
| `M2 m1` | bílý má dvě lehké figury, černý jednu |
| `D1V0S0J0 d1v0s0j0` | dámská koncovka: po dámě a žádná jiná figura |
| `V1P1 v1p0 D0S0J0 d0s0j0` | věž a pěšec proti věži |

Figur, které maska nejmenuje, může být libovolně. `V1 v1` tedy najde i pozice s dámami; kdo je
nechce, připíše `D0 d0`.

## Rozdíly

Se znaménkem `+` čísla říkají, **o kolik víc** má strana než soupeř. Na ostatním materiálu
nezáleží, takže se najde třeba převaha kvality i s dalšími figurami na šachovnici.

| Maska | Význam |
|---|---|
| `V+1 m+1` | převaha kvality: bílý má o věž víc, černý o lehkou figuru víc |
| `V+1 m+2` | věž proti dvěma lehkým figurám |
| `D+1 v+2` | dáma proti dvěma věžím |
| `D+1 v+1 m+1` | dáma proti věži a lehké figuře |
| `D+1 m+3` | dáma proti třem lehkým figurám |
| `V+2 m+3` | dvě věže proti třem lehkým figurám |
| `P+1` | bílý má o pěšce víc |
| `P+12` | bílý má o jednoho až dva pěšce víc |
| `P+0` | stejně pěšců |
| `V+1 m+1 D0 d0` | převaha kvality bez dam |
| `M+1 P+0 D0V0 d0v0` | lehká figura navíc při stejných pěšcích, bez těžkých figur |

Velké písmeno je převaha bílého, malé převaha černého. Se zaškrtnutým *i z druhé strany
šachovnice* se najde obojí.

## Zóny

Za dvojtečkou je **zóna**: pole, na kterých se figury počítají. Zóna se skládá z prvků
oddělených čárkou.

| Prvek | Význam |
|---|---|
| **e7** | pole |
| **a-h7** | řada (sloupce a až h na sedmé řadě) |
| **f2-7** | část sloupce (f2 až f7) |
| **c-f2-3** | obdélník (sloupce c až f, řady 2 až 3) |
| **a2-c4** | čára od pole k poli: diagonála, nebo část řady či sloupce |

| Maska | Význam |
|---|---|
| `V2:a-h7` | dvě bílé věže na sedmé řadě |
| `v2:a-h2` | dvě černé věže na druhé řadě |
| `V1:a-h7 V1:a-h8` | jedna věž na sedmé a jedna na osmé řadě |
| `P2:d2-7` | bílý dvojpěšec na sloupci d |
| `p3:f2-7` | černý trojpěšec na sloupci f, ať stojí kdekoli |
| `P1:d2-7 P0:c2-7,e2-7` | izolovaný bílý d-pěšec: na sloupcích c a e žádný bílý pěšec |
| `P1:d2-7 P0:c2-7,e2-7 p0:d2-7` | totéž a na sloupci d žádný černý pěšec |
| `P1:c2-7 P1:d2-7 P0:b2-7,e2-7` | visící pěšci na sloupcích c a d |
| `P1:d5 p0:c-e6-7` | volný bílý pěšec na d5: před ním a vedle něj žádný černý pěšec |
| `S1:a1-h8` | bílý střelec na dlouhé diagonále |
| `J1:d5,e5` | bílý jezdec na d5 nebo e5 |
| `J1:c-f4-5 p0:c-f6-7` | bílý jezdec v centru, kam nedosáhne žádný černý pěšec z 6. a 7. řady |
| `A0:a-h3-6` | prostřední čtyři řady bez bílých kamenů |
| `P+2:a-c2-7` | bílý má na dámském křídle o dva pěšce víc |
| `K1:a-c1-2 k1:f-h7-8` | rošády na opačná křídla |

Tutéž figuru lze v masce jmenovat víckrát, pokaždé s jinou zónou. Zóny nahrazují „Or-board“
a „Exclude-board“ z jiných programů: „aspoň jeden“ je `P19:d2-7`, „žádný“ je `P0:c2-7`.

## Nestejnopolní střelci

Samotné písmeno `O` říká, že každá strana má právě jednoho střelce a ti stojí na polích různé
barvy.

| Maska | Význam |
|---|---|
| `O` | nestejnopolní střelci, s čímkoli dalším |
| `S1 O s1 D0V0J0 d0v0j0` | koncovka nestejnopolných střelců s pěšci |
| `O V1 v1 D0J0 d0j0` | věže a nestejnopolní střelci |
| `B2` | dva bílí bělopolní střelci |
| `B1 C0 b1 c0` | stejnopolní (bělopolní) střelci |

## Kameny na polích

Písmeno a pole říká, že na poli stojí ten kámen. `_` před polem říká, že na něm nestojí nic.
Co je na ostatních polích, je jedno.

| Maska | Význam |
|---|---|
| `Kd3 Pe2 kf2 pe3` | bílý král d3 a pěšec e2 proti králi f2 a pěšci e3 |
| `Kg1 Vf1 Pf2 Pg2 Ph2` | bílá krátká rošáda s nepohnutými pěšci |
| `Sg2 Pf2 Pg3 Ph2` | fianchetto na královském křídle |
| `Pd4 Pe4 _d5 _e5` | bílé pěšcové centrum, pole před ním volná |
| `Jd5 _c6 _e6` | jezdec na d5, na c6 a e6 nic |
| `Ad4 ae5` | nějaký bílý kámen na d4 a nějaký černý na e5 |
| `Mf3 mf6` | lehké figury na f3 a f6 |
| `dd3` | černá dáma na d3 (první `d` je dáma, druhé sloupec) |

## Posun vzorku

Kameny ve složených závorkách tvoří **vzorek**, který se smí jako celek posunout: `H` za
závorkou znamená vodorovně (po řadách), `V` svisle (po sloupcích), `HV` obojí. Vzorek se nikdy
nepřetáčí přes okraj a umístění, kde by pěšec vyšel na první nebo osmou řadu, se nezkouší.

| Maska | Význam |
|---|---|
| `{Kd3 Pe2 kf2 pe3}HV` | tato čtveřice kdekoli na šachovnici |
| `{Kd3 Pe2 kf2 pe3}H` | totéž jen na téže řadě, na kterémkoli sloupci |
| `{Pe5 pd5 pf5}H` | bílý pěšec na 5. řadě mezi dvěma černými |
| `{Pd5 pd6}HV` | zablokovaný bílý pěšec, kdekoli |
| `{Pd4 Pd5}HV` | bílý dvojpěšec těsně za sebou, kdekoli |
| `{Va7 Vb7}H` | dvě bílé věže vedle sebe na sedmé řadě |
| `{Jd6 pd7}H` | bílý jezdec před černým pěšcem na 7. řadě |
| `{Kg1 Pf2 Pg2 Ph2 _f1 _h1}H` | král za třemi pěšci bez figur vedle sebe na první řadě |
| `{Kd3 Pe2}HV {kf2}HV` | dva vzorky: každý se najde zvlášť, každý kdekoli |
| `{Pd5 pd6}HV D0 d0` | vzorek spolu s počty |

Kameny mimo závorky se neposouvají: v masce `{Kd3 Pe2}HV kg8` stojí černý král na g8.

## Posun zón

Ve složených závorkách smějí stát i počty se zónami a jejich zóny se posouvají se vzorkem.
Tím se dá říct „na kterémkoli sloupci“ nebo „na kterékoli řadě“.

| Maska | Význam |
|---|---|
| `{P3:a2-7}H` | bílý trojpěšec na kterémkoli sloupci |
| `{P2:a2-7}H` | bílý dvojpěšec na kterémkoli sloupci |
| `{P1:d2-7 P0:c2-7,e2-7}H` | izolovaný bílý pěšec na kterémkoli sloupci |
| `{P1:d2 p0:c-e3-7}HV` | volný bílý pěšec kdekoli |
| `{P0:a2-7 p0:a2-7}H` | otevřený sloupec: sloupec bez pěšců |
| `{V2:a-h2}V` | dvě bílé věže na téže řadě |
| `{V1:a1-8 P0:a2-7}H` | bílá věž na sloupci bez bílých pěšců |
| `{Kg1 P3:f-h2}H` | král na první řadě a před ním tři pěšci na 2. řadě |
| `{P+2:a-c2-7}H` | o dva pěšce víc na některých třech sousedních sloupcích |

Co se při posunu musí vejít na šachovnici, je to, co žádá kameny: kameny na polích a zóny
s počtem aspoň 1 (nebo s rozdílem `+`). Zóna, která smí být prázdná (počet od 0), jde s nimi
a u okraje se ořízne. Proto maska s izolákem najde i pěšce na sloupcích a a h, kde je sousední
sloupec jen jeden. Volného pěšce napište na jeho nejnižším poli (`d2`) s celou zónou před ním
(`c-e3-7`): při posunu nahoru se zóna nahoře ořízne.

Maska jen z počtů a zón platí po třech tazích i tehdy, když je v závorkách.

## I z druhé strany šachovnice

Se zaškrtnutím *i z druhé strany šachovnice* (je zapnuté, dokud ho nevypnete) se totéž najde
i s prohozenými barvami: bílé kameny se stanou černými, první řada osmou a bělopolný střelec
černopolným. `V2:a-h7` tak najde i dvě černé věže na druhé řadě a `{Kd3 Pe2 kf2 pe3}HV` i tutéž
past s černým králem a pěšcem. Sloupce zůstávají.

## Jak dlouho musí pozice vydržet

- Maska s **kameny na polích** platí hned, jak pozice na šachovnici vznikne.
- Maska jen z **počtů, rozdílů a zón** platí, až když vydrží **tři tahy** (šest půltahů) po
  sobě. Nepočítá se tak okamžik uprostřed výměny.

## Spojení s ostatními podmínkami

Maska se spojuje se vším ostatním v dialogu: s hráči, daty, výsledkem, tématem i se zahranými
tahy. Partie musí splnit všechno. Zúžení podle hráčů nebo let hledání zrychlí, protože se
přehraje méně partií.

## Hledání v nalezeném

Zaškrtnutí **jen v nalezených partiích** omezí nové hledání na partie, které seznam právě
ukazuje. Podmínky předchozího hledání se nedrží, jen jeho partie. Tak se dá hledat postupně:

1. Do *Materiál, vzorek* napište `P1:d2-7 P0:c2-7,e2-7` a hledejte: partie s izolovaným d-pěšcem.
2. Otevřete dialog znovu, smažte masku, zaškrtněte *jen v nalezených partiích* a do *Zahrané
   tahy* napište `d8=J`: z nalezených partií zůstanou ty, kde se pěšec na d8 proměnil v jezdce.

Druhé hledání neví, že proměněný pěšec je ten izolovaný, takže pár partií bude navíc; projít je
ručně je rychlejší než ladit přesnější dotaz.

## Na co si dát pozor

- **Podmínky oddělujte mezerou.** Starý zápis dohromady (`D01V12`) funguje dál, ale čárka za
  zónou zónu prodlužuje: `P0:c2-7,e2-7` je jedna podmínka se dvěma sloupci.
- **`d`, `b` a `c` jsou figury i sloupce.** Rozhoduje místo: po písmenu figury následuje buď
  číslo (`d1` = jedna černá dáma), nebo pole (`dd1` = černá dáma na d1).
- **Za posuny `H` a `V` udělejte mezeru.** `{Kd3}V2` se čte jako vzorek a počet věží `V2`.
- **Střelec podle barvy pole na poli nejde**: `Be4` se odmítne, pište `Se4`.
- **Zóna mimo závorky se neposouvá.** `P3:f2-7` je sloupec f; „na kterémkoli sloupci“ je
  `{P3:a2-7}H`.
- Hledá se jen v hlavních variantách, ne v odbočkách.
- Když masku nejde přečíst, program řekne, od kterého místa.

## Rychlost

Hledání podle masky přehraje každou partii, která vyhovuje ostatním podmínkám. Na databázi se
4,5 milionu partií trvalo na šestijádrovém počítači 7 až 12 sekund; vzorky s posunem jsou
o něco pomalejší než počty a zóny.
