# Přehled změn

Všechny podstatné změny v OpenChessDB, od nejnovějších. [English](CHANGELOG.md)

## 2.0.2 – 2026-12-31

- Záložka hlavní databáze uvádí nejsilnější hráče tahu příjmením s iniciálou.
- Záložky vedle šachovnice – notaci, strom zahájení, knihu, hlavní databázi, tablebase – jde
  jednotlivě osamostatnit do vlastního panelu, takže je vidět notace i strom současně: pravým
  tlačítkem na záložku, „Ve vlastním panelu“. Panely se řadí zprava.
- Záložka tablebáze koncovek je zobrazená stále; u pozice, kterou tabulky neznají, to napíše.
- Pořadí záložek vedle šachovnice jde měnit tažením myší, stejně jako u záložek partií.
- Opraveno: panel s notací a stromem nešel zúžit pod šířku hlavičky partie nad ním.
- Služba lekcí je umí držet v PostgreSQL (profil `database`; schéma přes Flyway, jOOQ): běžící
  lekce jsou po novém startu služby zpět a jejich účastníci se vrátí sami.
  `DATABASE=1 dist/deploy-cloud.sh` to na serveru nastaví. Sestavení služby teď potřebuje Docker.
- Služba lekcí dovolí z jedné internetové adresy jen omezený počet lekcí (10) a spojení (100)
  naráz, aby si ji nikdo nezabral pro sebe.

## 2.0.1 – 2026-12-30

- Němčina: program mluví německy (*Nastavení → Jazyk*), s německými písmeny figur v notaci;
  německy je i stránka lekce v prohlížeči a web.

- Lekce: z partie vidí ostatní jen tahy a varianty, na kterých trenér už byl – co teprve
  přijde, zůstává u trenéra –, pokud není v záložce Lekce zaškrtnuto *Žáci vidí celou partii*.

- Lekce: okno s odkazem na lekci, která začala, ukazuje odkaz i jako QR kód, který si telefon
  přečte z obrazovky, a má tlačítko, které kód zkopíruje jako obrázek; tlačítko *QR kód*
  v záložce Lekce okno ukáže znovu.

- Lekce: zpráva v chatu a přihlášení žáka jsou slyšet; *Nastavení → Zvuky* má pro zvuky lekce
  vlastní přepínač.

- Služba lekcí zapisuje log kromě konzole i do souboru: soubor na den, zabalený, uchovaný
  30 dní (kde a jak to změnit, říká `openchessdb-cloud/README.md`).

- Kibic ukazuje tolik variant, kolik jeho motor ukazoval naposledy: počet se pamatuje pro
  každý motor zvlášť.

- `.zip` pro Windows a `.tar.gz` pro Linux jsou teď opravdu přenosné: nastavení, log, stažené
  partie i motory zůstávají ve složce `data` ve složce programu, nic se nezapisuje do registru,
  do `AppData` ani do domovské složky
  a cesty do složky programu platí i na jiném disku nebo počítači. První spuštění převezme
  nastavení, které program na počítači měl; bez souboru `portable` ve své složce ukládá program
  vše tam, kam dosud. Jednou se zeptá, zda má databáze otevřené odjinud z počítače i hlavní databázi, partie stažené ze zdrojů a stažené motory zkopírovat
  nebo přesunout do své složky.

- *Nedávné* vedle *Otevřít* nabízí deset naposledy otevřených databází; klik některou znovu otevře.

## 2.0.0 – 2026-12-29

- Předěly mezi partií a seznamem partií a mezi šachovnicí a notací zůstávají tam, kam je dáte:
  při příštím spuštění programu i v každé nové partii – šachovnice už neskočí zpět na výchozí
  velikost. Pamatuje se i předěl nad kibicem, jako výška jednoho kibice.

- *Kopírovat → Kopírovat pozici jako FEN* a *Kopírovat šachovnici jako obrázek* dají pozici
  na šachovnici do schránky, pro vložení do mailu nebo chatu; obrázek je šachovnice tak, jak
  je vidět, se šipkami a z té strany, ze které se na ni díváte.

- Lekce na sdílené šachovnici: *Lekce → Zahájit lekci* udělá z partie vpředu partii lekce a dá
  kód a odkaz pro ostatní, v malém okně s tlačítkem, které odkaz zkopíruje. Co trenér v partii dělá – tahy, varianty, komentáře, šipky, pohyb
  v notaci – vidí každý, kdo se připojil: v OpenChessDB kódem (*Lekce → Připojit se k lekci*),
  kde se partie otevře ve vlastní záložce, nebo v prohlížeči odkazem, bez instalace. Kdo
  sleduje v OpenChessDB, může si partii projít sám a zkoušet tahy; tlačítko ho vrátí
  k trenérovi. Kdo sleduje, může se přihlásit; trenér dá slovo kliknutím na jméno a tahy toho, kdo
  ho má – v OpenChessDB nebo v prohlížeči, tažením figury či dvěma kliky – se hrají na trenérově šachovnici pro
  všechny, dokud mu trenér slovo nevezme. Tlačítkem *Najdi tah* se trenér zeptá všech najednou:
  každý odpoví tahem na své šachovnici a jen trenér vidí, kdo co zahrál. Trenér také může lekci
  zamknout, aby se nikdo další nepřipojil, a někoho z ní vyřadit. Záložka vedle notace má účastníky lekce a jejich chat a tlačítko, které otevře
  video lekce v prohlížeči: místnost Jitsi Meet, nebo – má-li služba lekcí LiveKit server –
  vlastní video, které mají účastníci v prohlížeči přímo vedle šachovnice. Lekce běží přes vlastní malou službu (nový
  modul `openchessdb-cloud`, aplikace ve Spring Bootu); co se jí posílá, je popsáno v README.
  Trenér může mít v záložkách připraveno více partií a pokračovat jinou (*Ukázat tuto partii
  v lekci*, v nabídce lekcí i na záložce); štítek dole v okně a značka na záložce partie říkají,
  že lekce běží. Zvednutá ruka
  a zprávy v chatu, které přišly, když se trenér dívá jinam, jsou vidět na záložce Lekce
  a ve štítku. Žák, kterému vypadne spojení, se vrátí sám, i do lekce mezitím
  zamčené; rychlé procházení partie už trenérovi lekci neukončí a příliš velká partie se
  ohlásí, místo aby lekce uvázla.
  Stránka lekce v prohlížeči ukazuje celou partii s variantami a komentáři; žák si ji může
  proklikat, zkoušet na šachovnici vlastní tahy a tlačítkem *Zpět k lekci* se vrátit k tomu,
  co ukazuje trenér. Nad notací je hlavička partie (kdo hraje, kde a kdy)
  a *Stáhnout PGN* uloží partii tak, jak ji má trenér, s variantami a komentáři. V multiboardu jde lekce s trenérem ze šachovnice na
  šachovnici: žáci vidí tu, na kterou trenér klikne.

- Multiboard: tlačítko Hodnocení přidá ke každé šachovnici sloupec, který ukazuje, kdo stojí
  lépe. Jeden váš motor obchází šachovnice a na každé zůstane krátkou chvíli (půl sekundy až
  pět, podle volby pod ▾, kde se vybírá i motor); šachovnice, kde přišel tah, má přednost,
  a dokud se nic nehýbe, hodnocení se prohlubují. Skóre a hloubka jsou v nápovědě sloupce.
  Funguje pro živě sledované vysílání i pro jakékoli partie vedle sebe.

- Import nejstaršího formátu ChessBase (`.cbf`): načtou se i partie, které byly dál odmítány.
  ChessBase počítal tahy kolem pěšce, který právě postoupil o dvě pole, dvěma způsoby, starším
  a novějším, a program teď zná oba: všech 12 839 partií jednoho čísla The Week in Chess vyjde
  tah za tahem stejně jako v jeho PGN.

## 1.9.7 – 2026-12-28

- Vlastní šachový font se načte do paměti: jeho soubor už nezůstává otevřený, takže ho na
  Windows jde za běhu programu přesunout nebo smazat.

- Vlastní šachový font se kontroluje důkladněji: font, který místa pro figury má, ale nic na
  nich nekreslí (nebo všude stejný znak), se odmítne, a starší šachový font s figurami na
  písmenech se pozná a program poradí hledat jeho verzi Unicode.

- Hlavní databáze: co má pro pozici, se pamatuje po celý běh programu a pro všechny otevřené
  partie, takže pozice, která už byla vidět, přijde hned; a pozice o tah dál se dopočítá z té
  předchozí místo od začátku, což u velké databáze výrazně zrychlí krokování partií. Jakákoli
  změna databáze zapamatované výsledky vysype.

- Partie, která se přehrává sama, umí tahy říkat: „Říkat tahy“ v nabídce rychlostí. Tlačítko
  Zvuky teď otevírá okno se zvuky šachovnice a s hlasem pro tahy. Mluví
  hlas systému (macOS `say`, řeč Windows, na Linuxu speech-dispatcher nebo espeak) v jazyce
  programu, pokud pro něj systém hlas má, jinak anglicky; v okně se dá vybrat z hlasů
  systému a vyzkoušet je. Další tah počká, až hlas domluví.

- Pravé tlačítko na záložce databáze má i „Smazat databázi z disku…“; nejdřív se zeptá,
  stejně jako tlačítko v pásu. Hlavní databázi smazat nejde.

- Po kliknutí do počtu variant kibice přestaly šipky procházet partii. Počet se teď nastavuje
  jen jeho šipkami a klávesnici si nikdy nevezme, a kliknutí do notace vrátí klávesnici partii.

- Přehrávání partie: kde se partie větví, šipka doprava (i tlačítko) se zeptá, kterou
  variantou pokračovat; automatické přehrávání jde vždy hlavní variantou. Předvybraná je hlavní varianta; šipky nahoru a dolů
  nebo myš vyberou jinou, Enter nebo šipka doprava pokračuje, Escape to vzdá.

- Dohrání motory: volba „Zapisovat hodnocení motoru po každém tahu“ dá ke každému tahu motorů
  komentář jako `+0.35/20` (hodnocení z pohledu bílého a hloubka).

- S vlastním šachovým fontem se tahy ve stromu zahájení, v knihách, v hlavní databázi
  a v liniích motorů sázely celé tím fontem, takže písmena a číslice vyšly malé (nebo vůbec).
  Teď se z něj berou jen figurky; ostatní zůstává v běžném písmu.

- Import nejstaršího formátu ChessBase (`.cbf`): u velké databáze byla odmítnuta zhruba každá
  pětadvacátá partie („the position has no move number“, „illegal move“, „a move that is
  none“). Tahy se počítaly špatně, když stál pěšec na a5 (u černého na a4) hned po dvojkroku
  jiného pěšce. Takové partie se teď načtou.

- Hlavní databáze: pravým tlačítkem na záložku databáze se z ní udělá hlavní a její záložka
  dostane vlastní barvu. Záložka „Hlavní databáze“ vedle stromu zahájení, která je tam vždy
  a dokud hlavní databáze není vybraná, nabízí ji nastavit, pak ukazuje, co její partie
  hrály v pozici na šachovnici: každý tah s četností, úspěšností, průměrným Elem dvaceti
  nejsilnějších, kdo ho hráli, a jmény nejsilnějších. Poklepání tah zahraje. Databáze se pamatuje a po otevření je
  hlavní znovu. Šipka doprava zahraje tah tam vybraný jako ve stromu zahájení a okno importu
  má volbu „Importovat do hlavní databáze“.

- Sloučit partie: pravé tlačítko na partie označené v seznamu → Sloučit partie z nich udělá
  jednu, jak se vede repertoár. Kde partie jdou stejně, jsou jedna linie, kde se rozejdou,
  pokračuje každá jako varianta a hlavní je tah, který hrálo nejvíc z nich. Jejich komentáře,
  symboly a varianty se přenesou a poslední tah každé říká, která partie to byla. Výsledek je
  nová, zatím neuložená partie; samotné partie zůstanou, jak jsou.

- Jeden dialog pro všechno kolem písma: Nastavení → Písmo má velikost písma, figurky v tazích
  i šachový font; samostatná tlačítka zmizela.
- Vlastní šachový font: Nastavení → Písmo vezme soubor fontu (.ttf, .otf), který má
  šachové figury tam, kde je má Unicode, pro figurky v notaci a – na přání – pro figury na
  šachovnici. V seznamu jich může být víc a dá se mezi nimi přepínat. Žádný font se do aplikace
  nepřidává; „Výchozí“ v seznamu vrátí to, co je její součástí.

## 1.9.6 – 2026-12-25

- V pásu karet je jedno tlačítko Hledat: jeho dialog se ptá i na pozici, takže samostatné
  tlačítko Pozice zmizelo. Na samotnou pozici se dá dál zeptat klávesou Ctrl+F a ze seznamu.

- Dohrání pozice motory: Analýza → Dohrát motory se zeptá na motor za bílého a za černého a na
  počet sekund na tah nebo pevnou hloubku; motory pak střídavě táhnou od pozice na šachovnici a
  jejich tahy se zapisují do partie, až do matu nebo remízy podle pravidel – nebo do stisku Stop,
  který to kdykoli ukončí. Na přání hrají jen do rozhodující výhody: dokud oba nevidí výhodu
  zadaného počtu pěšců (třeba 5,00) pro tutéž stranu, nebo mat.

- Samočinné přehrávání partie: tlačítko ▶ pod šachovnicí, Přehrát v pásu karet nebo klávesa P
  ho spustí a zastaví; nabídka vedle tlačítka nastaví rychlost (0,5 až 10 s na tah) a to, zda má
  následovat další partie: ta pod ní v seznamu, v multiboardu ta na vedlejší šachovnici. Jakýkoli krok uživatele v partii přehrávání zastaví.

- Automatický komentář od tahu: dialog se ptá, od kterého čísla tahu má motor partii procházet,
  aby se zahájení neprocházelo znovu.
- Automatický komentář více partií: pravé tlačítko na partie označené v seznamu → Automatický
  komentář… nechá motor okomentovat jednu po druhé a každou s poznámkami uloží.

- Vyčistit partie: odstraní z partií časy hodin, hodnocení motoru, komentáře se šipkami, varianty,
  symboly a nadbytečné hlavičky, podle toho, co se zaškrtne – z celé databáze (Údržba → Vyčistit
  partie), z partií označených v seznamu (pravé tlačítko → Vyčistit partie…) nebo z partie
  v editoru (pravé tlačítko na tah v notaci → Vyčistit partii…; tohle jde vrátit a partie se tím
  neukládá). Tahy zůstanou, jak jsou.

## 1.9.5 – 2026-12-23

- Hledání hráče: co napíšete, musí být začátkem slova jména, i když je to jediné slovo -
  `Navar` najde Navaru i Navarathama, už ne Kanavarise. `*` zastupuje libovolná písmena slova
  a `?` jedno (`*ova` najde slovo kdekoli ve jméně, `Kor*no?` najde Kortschnoje) a slovo
  v uvozovkách musí být celým slovem jména (`"Navara"` nenajde Navarathama). Hvězdičky, otazníky
  a uvozovky fungují i u turnaje a místa; jediné obyčejné slovo se tam dál hledá kdekoli.
- Poklepání na partii v seznamu i Enter tam otevřou partii místo té, která je vpředu; s Ctrl
  nebo klikem kolečkem myši dostane vlastní záložku. Je-li vybráno víc partií, Enter dá dál každé vlastní záložku.
- Nabídka pravého tlačítka v seznamu partií má *Další partie* (F10) a *Předchozí partie*
  (Ctrl+F10, na Macu ⌘F10), aby se klávesy daly najít.
- Smazané partie zůstávají v seznamu přeškrtnuté, dokud se databáze nezhutní. Co se dělá s celým
  seznamem nebo s výběrem (export, tisk, kopírování, profil hráče, hledání v nalezeném), je
  vynechává, počet partií nad seznamem je nepočítá a F10 je přeskakuje.
- *Údržba → Smazat databázi* smaže databázi, která je vpředu, z disku; předtím se zeptá.
- Záložka *Tablebase* ukazuje i pozice s osmi kameny, ve kterých se bílý a černý pěšec na sloupci
  navzájem blokují (tabulky op1 z Lichess), s počtem tahů do příštího braní nebo proměny (DTC)
  tam, kde není počet tahů do matu.
- Profil hráče: oblíbená varianta končí tahem hráče, ne odpovědí soupeřů - bílými už
  `1. e4 e6 2. d4 d5` není samostatnou variantou.

- Zvuky šachovnice: tah, braní a mat jsou slyšet při zahrání tahu a při krokování partií;
  skoky v partii jsou tiché. V multiboardu sledovaného vysílání jsou slyšet tahy, které
  přicházejí, na všech jeho šachovnicích. *Nastavení → Zvuky* je vypne. Zvuky si program vyrábí sám, žádné
  nahrávky nepoužívá. Na Linuxu potřebují zvukový systém ALSA, který balíček `.deb`
  doporučuje, ale nevyžaduje.

## 1.9.4 – 2026-12-22

- *Import* načte i databáze v nejstarším formátu ChessBase, tedy z ChessBase a Fritze pro DOS:
  vyber soubor `.cbf` (vedle něj musí být soubor `.cbi`). Partie se převezmou s variantami,
  komentáři, hodnocením tahů a výchozí pozicí; kolo a komentátor zapsaní ve jménech se z nich
  vyjmou. Partie, u které nejde přečíst jen poslední tah, se převezme bez něj s poznámkou
  v komentáři. Partii, kterou nejde přečíst, popíše zpráva o importu jako u ostatních formátů ChessBase.
- Balíčky programu i knihovny jsou nově pod `cz.openchessdb` a artefakt Maven knihovny je
  `cz.openchessdb:openchessdb-core`. Nastavení se při prvním spuštění převezme. Na Macu se s tím
  změnil identifikátor aplikace (`cz.openchessdb`).

## 1.9.3 – 2026-12-21

- **Vlastní knihy zahájení vedle stromu zahájení.** Pravé kliknutí na záložky vedle šachovnice
  (*Notace*, *Strom zahájení*) nabízí *Přidat knihu zahájení…*: kniha Polyglot (`.bin`) nebo
  ChessBase (`.ctg`) dostane vlastní záložku s tahy, které má pro pozici na šachovnici. Kniha se
  čte z disku, bez internetu; knihy se pamatují a pravým kliknutím na záložku knihy se odebere.
- **Strom zahájení sleduje partii.** Když je vidět strom nebo kniha, je mezi jejich tahy označený
  ten, kterým partie pokračuje. Na konci varianty šipka doprava zahraje tah označený ve stromu –
  první, nebo ten, na který jste klikli.
- Importuje se partie z databáze ChessBase v novějším formátu, jejíž výchozí pozice má před číslem
  tahu jedno slovo navíc (jedna partie z Mega Database 2027 byla odmítnuta s hláškou
  *unknown word 0000 in the start position*).

## 1.9.2 – 2026-12-21

- **Importují se databáze z ChessBase '27 v novějším formátu (`.2cbh`).** Jejich hlavičkové záznamy
  mají 208 bajtů, ne 192 jako u dříve zapsaných databází; většina partií takové databáze (Mega
  Database 2027) byla odmítnuta s hláškou *the record of the moves is damaged* nebo *the moves are
  outside their file* a miliony partií se počítaly jako texty. Délka se teď čte ze souboru.

## 1.9.1 – 2026-12-20

- **Hledání podle materiálu umí víc** – řádek se v *Hledat partie* jmenuje *Materiál, vzorek*
  a návod s příklady je v [SEARCH.cs.md](SEARCH.cs.md). Dosavadní masky platí beze změny.
  - rozdíl: `V+1 m+1` je bílý o věž víc a černý o lehkou figuru víc – převaha kvality, ať je na
    šachovnici cokoli dalšího; `D+1 v+2` dáma proti dvěma věžím; `P+0` stejně pěšců;
  - nová písmena: `M` lehká figura (střelec nebo jezdec), `K` král, `A` jakýkoli kámen;
  - `O` říká, že každá strana má jednoho střelce a ti stojí na polích různé barvy;
  - zóny: za dvojtečkou pole, na kterých se figury počítají – `V2:a-h7` dvě věže na sedmé řadě,
    `p3:f2-7` trojpěšec na sloupci f, `P1:d2-7 P0:c2-7,e2-7` izolovaný d-pěšec;
  - kameny na polích: `Kd3 Pe2 kf2 pe3`, s `_e4` pro pole, na kterém nic nestojí; ve složených
    závorkách s `H`, `V` nebo obojím se celý vzorek najde posunutý po řadách, po sloupcích nebo
    kdekoli: `{Kd3 Pe2 kf2 pe3}HV`. Takový vzorek platí hned, jak na šachovnici vznikne; počty
    a zóny, když vydrží tři tahy, jako dosud;
  - v závorkách se posouvají i zóny: `{P3:a2-7}H` je trojpěšec na kterémkoli sloupci,
    `{P1:d2-7 P0:c2-7,e2-7}H` izolovaný pěšec na kterémkoli sloupci, `{P1:d2 p0:c-e3-7}HV`
    volný pěšec kdekoli.
- **Hledání v nalezeném**: zaškrtnutí *jen v nalezených partiích* v *Hledat partie* omezí nové
  hledání na partie, které seznam právě ukazuje – nejdřív izolovaní pěšci, potom mezi nimi proměna.
- Hledání podle materiálu, zahraných tahů a témat je až o třetinu rychlejší: partie se
  přehrává bez vypisování všech tahů, které byly v každé pozici možné.

## 1.9.0 – 2026-12-19

- **Databáze ChessBase v novějším formátu** (`.2cbh`, ChessBase 17 a novější) se importují:
  vyberte soubor `.2cbh` – soubory `.2cbg`, `.2cba` a `.2lid` leží vedle něj – nebo archiv
  `.cbv`, který takovou databázi obsahuje. Partie se převezmou s údaji, variantami, textovými
  komentáři a symboly tahů, s výchozími pozicemi i Chess960. Když některé partie nejdou přečíst,
  zpráva o importu řekne, co o prvních z nich říkají soubory, stejně jako u klasického formátu.
  Taková databáze může být i zdrojem partií z webu: adresa jejího souboru `.2cbh` nebo ZIP,
  který ji obsahuje.

## 1.8.6 – 2026-12-18

- **Zadávání podobných pozic**: šachovnice, na které se zadává pozice – pro hledání i pro novou
  partii z pozice – má čtyři nové pomůcky. *Poslední pozice* vrátí pozici, která se odsud vzala
  naposledy, a dalšími kliknutími dvě před ní. *Otočit barvy* dá stejnou pozici z druhé strany,
  *Zrcadlit křídla* prohodí královské a dámské křídlo a čtyři šipky posunou všechny kameny
  o sloupec nebo řadu; kámen vytlačený za okraj zmizí a posunem zpět
  se vrátí.
- **Hledání jména s iniciálou**: z více slov napsaných ke jménu musí teď každé být začátkem
  některého slova jména. `sobek r` najde Sobka Rostislava a už ne Sobka Martina kvůli r uvnitř
  jména Martin. Jedno slovo se dál hledá kdekoli ve jméně.

## 1.8.5 – 2026-12-17

- **Hledání podle materiálu na šachovnici**: *Hledat partie* má nový řádek *Materiál*. Píše se do
  něj maska, která u figury říká, kolik jich strana má nejméně a nejvíce: `D01V12B11C11J00P05` je
  žádná nebo jedna dáma, jedna nebo dvě věže, bělopolný a černopolný střelec, žádný jezdec
  a nejvýš pět pěšců. Písmena jsou `D V S J P`, `B` je bělopolný střelec a `C` černopolný; velká
  písmena jsou bílé figury a malá černé (`D1 d0v2` je dáma proti dvěma věžím). Jedna číslice je
  přesný počet a figur, které maska nejmenuje, může být libovolně. Materiál se počítá, když
  vydrží na šachovnici tři tahy, a se zaškrtnutým *i z druhé strany šachovnice* se najde
  i s prohozenými barvami. Dá se spojit se zahranými tahy i s tématem. Témata zůstala, jak byla.
- **Víc v zahraných tazích**:
  - v hranatých závorkách je to, co může stát na jejich místě – `D[h5g4]` je dáma na h5 nebo na
    g4, `[VD]d8`, `K[gh][12]`, a s čárkami celé tahy: `[Dh5,Jg5,O-O]`;
  - proměna se dá napsat s pěšcem a kdekoli na řadě: `P?8=J`, `?8=[JSV]`;
  - `ep` za braním pěšcem najde braní mimochodem: `exd6ep`, nebo `P?x??ep` pro jakékoli;
  - `++` najde dvojšach: `Jf6++`, nebo `???++` kterýmkoli tahem;
  - sloupec nebo řada, ze které figura jde, se najde tam, kde je partie píše: `Jbd7` už nenajde
    tah jediného jezdce, který partie zapisuje `Jd7` – `Jd7` najde oba.
- **Nové téma, odtažný šach**: tah, po kterém dává šach jiná figura než ta, která táhla.
  „Podproměna“ se v tématech jmenuje „slabá proměna“.
- Pole *Zahrané tahy* a *Materiál* mají tooltip s krátkým návodem a příklady, který zůstane,
  dokud je nad polem myš.
- Hledání podle zahraných tahů se po změně jazyka aplikace už nečte špatně.

## 1.8.4 – 2026-12-17

- **Databáze ChessBase nad dva gigabajty**: import z databáze ChessBase, jejíž soubor s tahy
  (`.cbg`) je větší než 2 GB, přestal číst partie tam, kde ten soubor překročí 2 GB – všechny
  další partie vynechal jako „illegal move“. Záznam takové partie nemá místo na to, kde její
  tahy jsou; to je v souboru `.cbj`, který se teď čte vždy, když to záznam neříká. Soubor
  `.cbj` nechte vedle souboru `.cbh`: bez něj se ty partie najít nedají a zpráva o importu to
  teď řekne. Soubor `.cbj`, který je zamčený nebo nejde přečíst, už nebrání partiím, které ho
  nepotřebují.
- Zpráva o importu, který vynechal partie z ChessBase, ukazuje i to, co o prvních z nich říká
  soubor `.cbj`.

## 1.8.3 – 2026-12-16

- **Databáze ChessBase, kterou nejde přečíst, řekne proč**: když import z databáze ChessBase
  vynechá partie, protože je nejde přečíst, je teď ve zprávě o importu vedle logu i to, co
  o prvních z nich říkají soubory – velikosti, záznamy a bajty, žádná jména hráčů. K prošetření
  tak stačí poslat ten jeden soubor. Okno s výsledkem importu soubor jmenuje.
- **Hledání podle zahraných tahů a podle témat** (první verze): *Hledat partie* má dva nové
  řádky. Do *Zahraných tahů* se píší tahy po sobě tak, jak jsou v partii – `Sxh7+ Kxh7 Jg5+` –
  a najdou se partie, v jejichž hlavní variantě byly zahrány, kteroukoli stranou; najdou se
  i stejné tahy z druhé strany šachovnice (`Sxh2+ Kxh2 Jg4+`), pokud se zaškrtávátko pod tahy
  nevypne – pak jen tahy tak, jak jsou napsané. `?` je libovolná figura, sloupec
  nebo řada (`?xh7`, `Vd?`), `*` libovolný tah (`Sxh7+ * Jg5+`); `x` bere, `+` dává šach a `#`
  matuje, tah bez `+` může šach dávat i nedávat. Figury se píší českými písmeny, písmena z PGN
  platí také. *Téma* nabízí izolovaného d-pěšce, visící pěšce na sloupcích c a d, různobarevné
  střelce ve střední hře – každá struktura musí na šachovnici vydržet deset tahů –, věžovou, čtyřvěžovou,
  dámskou, střelcovou a jezdcovou koncovku (po jedné věži, dvou věžích, dámě, střelci nebo jezdci,
  králové a pěšci, aspoň tři tahy), stejně tak koncovku různobarevných střelců, střelce proti jezdci, dvojici střelců proti střelci
  s jezdcem nebo dvěma jezdcům, dvě lehké figury proti věži, věž proti lehké figuře, věž s lehkou figurou proti věži bez pěšců, dámu proti lehkým figurám nebo proti dvěma věžím a pěšcovou koncovku, jakýkoli mat, mat na
  poslední řadě a dušený mat, které byly v partii zahrány, pat, dvojšach, podproměnu, a oběti – dámy, věže, kvality, střelce
  nebo jezdce: figura odevzdaná za méně stranou, která pak partii vyhraje. Obojí se kombinuje se všemi ostatními
  podmínkami dialogu a nalezená
  partie se otevře tam, kde tahy nebo struktura začínají. Takové hledání přehraje každou partii,
  na všech procesorech počítače, za dialogem, který ukazuje průběh a dá se zrušit: asi dvě stě
  tisíc partií tu trvá sekundu.
  Hledanou pozici jde potom změnit nebo zrušit bez nového hledání; partie uložená s jinými tahy
  je v seznamu, dokud hledanému vyhovuje, a partie přidaná později se v něm ukáže také. Vedlejší varianty se neprohledávají. V knihovně:
  `ChessDatabase.findPattern`, `GamePattern` a `GameFilter.among`.
- **Tablebáze na disku a další volby motoru**: nastavení motoru (*Analýza → Motory → Změnit*)
  má nově složku se Syzygy tablebázemi v tomto počítači – více složek, třeba jednu s tabulkami
  WDL a druhou s DTZ, vyberete najednou – a motor ji při startu dostane jako `SyzygyPath`.
  *Tablebáze bez pravidla 50 tahů* je pro studie a korespondenční šach, kde se výhra, ze které
  by pravidlo udělalo remízu, počítá jako výhra (`Syzygy50MoveRule`). Do *Dalších voleb* patří
  cokoli dalšího, co motor umí, jedna volba na řádek jako `Název = hodnota`; celý příkaz
  `setoption` protokolu UCI se vezme tak, jak je. Všechno se motoru pošle všude, kde se používá:
  jako kibic, při automatickém komentování i v profilu hráče. Co motor při startu odpoví – kolik
  souborů tablebází našel, nebo že volbu nezná – je v nápovědě nad jeho názvem u kibice a v logu.
  Kdo nic z toho nepotřebuje, nechá pole prázdná.

## 1.8.2 – 2026-12-15

- **Otevřené partie se vrátí tak, jak jste je opustili**: při příštím spuštění je každá znovu
  otevřená partie – ve své záložce i mezi šachovnicemi multiboardu – na tahu, na kterém byla,
  i ve variantě, a šachovnice je otočená jako předtím. Dosud začínala každá na prvním tahu.
  Totéž platí při změně jazyka nebo velikosti písma.
- **Vysílání z Lichess v multiboardu**: *Databáze → Vysílání* ukáže turnaje, které Lichess vysílá,
  s jejich koly, v dialogu, který jde zvětšit; kolo se vybere tam, nebo adresou z prohlížeče (kola, některé jeho partie, nebo
  turnaje – pak se vezme právě hrané kolo). Partie kola se otevřou vedle sebe v multiboardu
  pojmenovaném podle kola – šestnáct šachovnic, kolo s více partiemi dostane další multiboardy,
  nejvýš osm – a každá šachovnice se posouvá s partií:
  na posledním tahu se ukáže nový, kdo se v partii vrátil, zůstane, kde je, a partie, do které
  se psalo, se už nemění. Taková šachovnice má pod sebou tlačítko *Zpět k vysílání*: na poslední
  tah, bez toho, co se na ní hrálo nebo psalo, a dál se posouvá s partií. *Uložit partie kola do …* v nabídce záložky zkopíruje všechny partie
  kola do databáze, která je vpředu. Partie kola otevřená ve vlastní
  záložce zůstává i v multiboardu a sleduje se na obou místech. Záložka sledovaného kola – nebo
  takové partie – má červenou tečku. Na kolo, které ještě
  nezačalo, se čeká – když o ně požádáte znovu, nabídne se čekání ukončit – a kolo se sleduje,
  dokud je Lichess neoznačí za dohrané, protože partie do něj může přibýt později. Prázdná
  kapitola, kterou má kolo na Lichess, než přijdou jeho partie, není partie: nedostane šachovnici a neukládá se.
  Partie vysílání a jiné partie se nemíchají: multiboard kola
  bere jen partie toho kola a ty do jiného multiboardu nejdou. Kolo se sleduje, dokud je jeho multiboard
  otevřený a hraje se; ztracené spojení se naváže znovu. Lichess dává kolo číst jen s přístupovým tokenem účtu
  (oprávnění `study:read`): program se na něj zeptá napoprvé, změní se v *Nastavení → Token
  Lichess*, uchovává se v nastavení na tomto počítači a posílá se jen na Lichess.
- **Nová partie nikdy nepřepíše otevřenou partii**: *Nová partie* (Ctrl+N; standardní, Chess960
č  nebo z pozice) dosud dávala novou partii do záložky, která je vpředu, po dotazu na neuložené
  změny partie v ní. Nově partie zůstane, jak je, a nová dostane vlastní záložku; je-li vpředu
  multiboard, stane se další šachovnicí toho multiboardu, dokud v něm je místo. Ustoupí jen
  prázdná nová partie, na které se nic neudělalo. *Nová partie v nové záložce* z nabídky
  tlačítka zmizela: taková je teď každá.

- **Okno přes celou obrazovku je takové i po dalším startu** (macOS): zelené tlačítko dá okno
  přes celou obrazovku, což pro Javu není maximalizace, takže se program vracel jako běžné
  okno o velikosti obrazovky. Nově se vrátí přes celou obrazovku a po opuštění toho režimu má
  okno velikost, jakou mělo předtím. Systém pustí okno do toho režimu, až když je vidět;
  ukáže se proto ve velikosti obrazovky, aby přechod byl jen malý krok.
- **Okno přesahující okraj obrazovky se vrátí tam, kde bylo**: okno se při startu posouvalo celé
  na obrazovku, takže okno ponechané zčásti mimo ni, nebo níž, než může být okno vysoké jako
  obrazovka, se vrátilo jinam. Nově se vrátí tam, kde bylo, pokud je vidět dost jeho záhlaví;
  jen okno větší než obrazovka se na ni zmenší. A kde systém okno ukáže jinde, než bylo
  umístěno, vrátí se na své místo.
- **Poloha okna se pamatuje průběžně**: dosud se zapisovala jen při ukončení programu zavřením
  okna nebo příkazem *Ukončit*. Program zastavený zvenku – tlačítkem Stop ve vývojovém
  prostředí, signálem – se vrátil tam, kde byl předminule.

## 1.8.1 – 2026-12-14

- **Více vybraných partií se otevře každá ve své záložce**: když bylo v seznamu vybráno víc
  partií, nabídka dávala jen multiboard. Nově tam *Otevřít v nových záložkách* a také Ctrl+Enter
  otevřou každou vybranou partii ve vlastní záložce a první z nich dají dopředu. Partie, která je
  už otevřená, si svou záložku nechá; jeden příkaz otevře nejvýš 16 nových záložek a řekne, kolik
  partií vynechal.
- **Partie se přidávají do otevřeného multiboardu**: dokud je nějaký multiboard otevřený, má
  nabídka seznamu partií položku *Přidat do multiboardu* s otevřenými multiboardy – vybrané
  partie, jedna nebo několik, dostanou šachovnici v tom, který vyberete, vedle těch, které už
  tam jsou; první z nich dostane fokus. Partie, která je už otevřená, se stejně jako dřív
  neotevře podruhé a multiboard pojme 16 partií. Totéž nabízí nabídka záložky partie (pravé
  tlačítko) a totéž udělá přetažení záložky partie na záložku multiboardu: partie přejde ze své
  záložky mezi šachovnice multiboardu tak, jak je, s neuloženými změnami i s tím, co jde vzít
  zpět.
- **Záložky jde přeuspořádat**: záložku partie nebo multiboardu přetáhněte na jinou záložku a
  zaujme její místo; puštěná za poslední záložkou se stane poslední. Cestou je záložka vidět:
  její obrys jde za ukazatelem, čárka označuje místo, kam by dopadla, a záložka multiboardu,
  který by partii vzal dovnitř, je orámovaná. V tomhle pořadí se partie
  vrátí i po příštím spuštění. (Prostředek záložky multiboardu dál bere partii dovnitř; její
  okraje jsou místa mezi záložkami.)
- **Zavírání více záložek**: nabídka záložky (pravé tlačítko) má *Zavřít všechny záložky*,
  *Zavřít všechny nalevo* a *Zavřít všechny napravo*. Každá partie s neuloženými změnami se na
  ně zeptá; když u některé zůstanete, zůstanou otevřené i ostatní.
- **Záložky partií se spojují do multiboardu**: nabídka záložky partie (pravé tlačítko) má
  *Nový multiboard s* – s jinou partií, která má vlastní záložku, nebo se všemi. Partie přejdou
  vedle sebe tak, jak jsou, a multiboard zaujme místo záložky, na kterou jste klepl.
- **Multiboard má název**: *Přejmenovat…* v nabídce jeho záložky (pravé tlačítko) ho nazve podle
  vás, „Sicilská (4)“ místo „Multiboard (4)“; prázdný název to vrátí. Bez názvu je druhý
  multiboard „Multiboard 2“, třetí „Multiboard 3“. Pod těmi názvy multiboardy nabízí nabídka
  seznamu.
- **Otevřené partie jsou po spuštění zase otevřené**: program si pamatuje uložené partie, které
  byly otevřené při ukončení – každou v její záložce, nebo vedle sebe v multiboardu pod názvem,
  který dostal – a která z nich byla vpředu, a s databázemi je znovu otevře. Partie, která měla
  vlastní okno, se vrátí do záložky; každá partie je na začátku. Partie, které nebyly nikdy
  uložené, se neuchovávají, a partie, která už není – její databáze není otevřená, nebo nejde
  přečíst –, se přejde.
- **Enter a poklepání v seznamu otevírají v nové záložce**: obojí otevře partii ve vlastní
  záložce – Enter několik vybraných partií každou ve své – místo aby nahradilo partii vpředu,
  a seznam si nechá fokus: šipky a Enter pokračují k další partii. *Otevřít* v nabídce seznamu
  dál dává partii na místo té, která je vpředu, a jmenuje se teď *Otevřít v aktuální záložce*.
- **Co je už otevřené, se znovu nenabízí**: partie je otevřená jen na jednom místě – v záložce,
  v okně nebo v multiboardu. U takové partie jsou teď *Otevřít v nové záložce*, *Otevřít jako
  multiboard* a *Přidat do multiboardu* v nabídce seznamu zašedlé, s nápovědou proč; dříve jen
  přenesly partii dopředu. Enter a poklepání to dělají dál.
- **Zhutnění, po kterém je databáze větší, řekne proč**: pozice naposledy přidaných partií se
  drží v paměti, dokud jich není dost pro index na disku; zhutnění ten index zapíše celý, takže
  při málo smazaných partiích může databáze vyjít o něco větší. Čísla v hlášce byla správně, ale
  vypadala prohozeně; nově hláška řekne, co se stalo.
- **Iniciály v názvech záložek**: záložka i okno partie jmenují hráče s prvním písmenem křestního
  jména, „Karpov,A – Kasparov,G“, stejně jako pod šachovnicemi multiboardu – aby šli rozeznat
  dva hráči stejného příjmení.

## 1.8.0 – 2026-12-14

- **Nulové tahy**: partie může mít tah, ve kterém strana vynechá, psaný `--`. Takové tahy jsou
  v partiích s výhodou (bílý táhne dvakrát), zastupují tahy, které v zápisu chybějí, a v
  komentářích ukazují hrozbu. Dosud u nich linie končila – v Mega Database 2027 to zkrátilo
  2 123 partií, víc než polovinu z nich v hlavní linii – a partie z PGN s nulovým tahem v hlavní
  linii se neimportovala vůbec. Nově se čtou z PGN i z databází ChessBase, ukládají, zobrazují,
  tisknou a zapisují do PGN, v hlavní linii i ve variantách; pozici po nulovém tahu najde
  hledání pozic. *Nulový tah* na kartě *Komentování* (Ctrl+U) ho zadá. Vynechat nemůže jen
  strana v šachu. Automatický komentář nulový tah nehodnotí.
  Dříve importované partie je potřeba importovat znovu, aby se jim chybějící tahy vrátily.
  Databáze s nulovými tahy není pro starší verze OpenChessDB: takovou partii ohlásí jako
  poškozenou a index pozic databáze, která nějakou má, nesestaví.
- Pro ty, kdo používají `openchessdb-core`: nové jsou `GameMove.isNull()`, `Move.NULL`,
  `San.NULL`, `Board.canPass()` a `GameCodec.NULL_MOVE`. U nulového tahu jsou `GameMove.from()`
  a `to()` null a `San.parse()` pro „--“ vrací `Move.NULL` místo -1. Zase zmizelo, protože už
  není co počítat, to, co 1.7.1 přidala pro linie zkrácené u nulového tahu:
  `ImportResult.nullMoves()` (i v konstruktoru záznamu), `ImportResult.NOTE_TAG` a `NULL_MOVE`,
  `CbhDatabase.Progress.withNullMoves()` a `GameCodec.Prepared.cutAtNullMove()`.

## 1.7.1 – 2026-12-14

- **Okno je tam, kde bylo**: program si pamatuje polohu a velikost hlavního okna i to, zda bylo
  maximalizované, a příště se tak spustí. Pokud obrazovka, na které okno bylo, už připojená
  není, otevře se jako dosud uprostřed hlavní obrazovky.
- **Import jmenuje partie, které zkrátil**: linie, která končí tahem, který nejde zahrát, se v
  tom místě uřízne, a výsledek importu nově říká, ve kterých partiích – číslo partie v
  databázi, hráče, tah a zda šlo o nulový tah (pas, který OpenChessDB nemá), nebo o nelegální
  tah; u databáze ChessBase i číslo partie v ní. Prvních deset je v okně, ostatní – nejvýše
  100 000 – v souboru vedle logu, jehož umístění okno uvede; v tom souboru je i důvod u
  neimportovaných partií, nejvýše u 10 000 a ne jen u prvních dvaceti. V logu je nově i počet
  zkrácených partií, který tam chyběl. Nulový tah se pozná ve všech zápisech (`--`, `Z0`,
  `0000`, `@@@@`, `<>`, `null`, `pass`).
- V multiboardu mají jména pod šachovnicemi i první písmeno křestního jména, například
  „Sobek,M“: mezi několika partiemi se totéž příjmení snadno objeví dvakrát.

## 1.7.0 – 2026-12-14

- **Více partií najednou**: každá partie má nad šachovnicí vlastní záložku s vlastní
  šachovnicí, notací, stromem zahájení a kibici. **+** vedle záložek nebo Ctrl+T začne novou
  partii v nové záložce, Ctrl+W záložku zavře; Ctrl+poklepání, Ctrl+Enter nebo *Otevřít v nové
  záložce* v nabídce seznamu partií otevře partii vedle těch, které už otevřené jsou. Partie,
  která je už otevřená, se neotevře podruhé: její záložka přijde dopředu.
- **Partie ve vlastním okně**: záložku partie vytáhněte myší ven ze záložek, nebo zvolte v její
  nabídce *Otevřít ve vlastním okně*; zavřením okna se partie vrátí mezi záložky. Okno má
  vlastní pás karet s tím, co se dělá s partií – záložky *Partie*, *Komentování* a *Analýza*.
  Pás karet a klávesy hlavního okna platí pro partii v záložce, která je tam vpředu; je-li
  vidět víc partií, příkazy platí pro tu, která nemá hráče zašedlé.
- **Multiboard**: vyberte v seznamu několik partií a v jeho nabídce zvolte *Otevřít jako
  multiboard* – otevřou se vedle sebe v jedné záložce, každá na své šachovnici, nejvýše 16.
  Jedna partie má fokus, což ukazuje rámeček kolem její šachovnice: její notace je vedle
  šachovnic, platí pro ni klávesy i pás karet a přemýšlejí o ní kibicové, které mají partie
  záložky společné. Klepnutím na jinou šachovnici dostane fokus ta partie. Dvě tlačítka pod
  šachovnicí přesunou její partii do vlastní záložky tak, jak je, a odeberou ji z multiboardu.
- **Motory počítají jen u partií, které jsou vidět**: kibicové partie, jejíž záložka je
  schovaná za jinou, se pozastaví a po návratu na záložku se samy rozběhnou.
- Databáze zůstávají otevřené jednou: mazání partií, zavření a zhutnění databáze i odstranění
  kopií se promítnou do všech partií, které jsou z ní otevřené, a na neuložené změny se program
  ptá partii po partii.

## 1.6.4 – 2026-12-12

- **Import řekne, co vynechal**: po importu databáze ChessBase výsledek uvádí záznamy, které
  byly ve zdroji smazané, a texty, které nejsou partie – obojí se vynechávalo vždy, ale beze
  slova, takže čísla neseděla. Partie, které nešlo přečíst, se počítají podle důvodu
  („12× start position: more than eight pawns“) a první z nich jsou jako dosud vypsané
  jako příklady.
- **Průběh při indexování pozic**: po velkém importu ukazuje pruh, kolik procent indexování je
  hotovo, místo aby jen běhal sem a tam.
- **Partie z pozice jsou v seznamu označené**: partie, která začíná z vlastní pozice – fragment,
  studie – má v posledním sloupci **P**, vedle C pro komentáře a V pro varianty.

- **Klávesy pro další a předchozí partii**: Ctrl+↓ a Ctrl+↑ (také F10 a Ctrl+F10) otevřou
  partii, která je v seznamu pod a nad partií na šachovnici, ať je fokus kdekoli, a Enter otevře
  partii vybranou v seznamu. Spolu se šipkami pro tahy a varianty tak jde seznam partií přehrát
  bez myši.

## 1.6.3 – 2026-12-12

- **Turnaje na chess-results.com jako zdroj partií**: v *Databáze → Zdroje* zvolte
  *Chess-Results* a zadejte adresu stránky turnaje, nebo jeho číslo. Partie, které pořadatelé
  zveřejnili, se stahují kolo po kole a příští stažení se ptá jen na kola, u kterých se změnil
  počet partií. Funguje to pro jakýkoli turnaj nebo ligu na tomto webu, třeba pro slovenské ligy.
- **Figurky v notaci**: *Nastavení → Figurky v notaci* píše figury v tazích figurkami
  (♘f3, ♕xd8+) místo písmen: v notaci, ve stromu zahájení, v řádcích kibiců a při tisku. Kreslí
  se písmem DejaVu Sans, které je součástí aplikace, takže vypadají na každém systému stejně.
  Partie se ukládají a exportují s písmeny jako dosud, stejně jako komentáře, které píše motor.
- **Licence v každém balíčku**: `LICENSE`, `THIRD-PARTY.md` a úplné texty licencí knihoven jsou
  nově vedle souborů jar v zabalené aplikaci a v `META-INF` uvnitř nich. `THIRD-PARTY.md` uvádí
  přesné revize, podle kterých vznikl čtenář souborů ChessBase, s copyrightem tabulek tahů,
  sestavení Java runtime a místo, kde je jeho zdrojový kód.

## 1.6.2 – 2026-12-08

- **Šipky a barevná pole** na šachovnici: tažením pravým tlačítkem myši nakreslíte šipku,
  kliknutím označíte pole; Ctrl, Shift a Alt volí červenou, zelenou a modrou. Nakreslením téhož
  znovu se značka odstraní. Ukládají se s tahem jako `[%cal …]` a `[%csl …]` v jeho komentáři,
  stejně jako v ChessBase, na Lichess a Chess.com, takže se zobrazí i šipky z partií odtamtud a
  ty nakreslené zde odejdou s exportem. *Smazat komentáře* odstraní i je.
- **Zdroje, které se stahují samy**: v *Databáze → Zdroje* lze u každého zdroje nastavit, že se
  má stahovat při každém spuštění programu, jednou denně nebo jednou týdně. Nové partie přibývají
  na pozadí, zdroj po zdroji, bez otevření záložky; otevřená databáze je dostane do svého
  seznamu. Když stažení přineslo partie, řekne to stavový řádek. Dokud to u zdroje nenastavíte,
  nic se samo nestahuje.

## 1.6.1 – 2026-12-07

- **Starší ročníky soutěží svazu** na chess.cz: jakmile ve výběru soutěží zvolíte ligu
  (Extraliga, 1. liga, 2. liga, ligy mládeže), pole *Ročník* nabídne všechny roky, kdy se hrála.
  Dosud šel ročník volit jen u krajů.
- **Spustitelný jar** je od tohoto vydání součástí každého vydání: `OpenChessDB-….jar`, aplikace
  s knihovnami v jednom souboru, pro každý systém s Javou 25 nebo novější
  (`java -jar OpenChessDB-….jar`). Sestavuje ho `dist/jar.sh`.

## 1.6.0 – 2026-12-06

- **Záložka Analýza** v pásu karet obsahuje vše, co se dělá s motory: kibice a seznam motorů
  (ze záložky *Domů*), automatický komentář a profil hráče (ze záložky *Komentování*). Na záložce
  *Domů* zůstalo jedno tlačítko, které kibice spouští a zastavuje, a když žádný není, otevře ho.
- **Dvojníci**: *Údržba → Dvojníci* hledá partie, které jsou v databázi víckrát: stejní hráči
  (podle příjmení a iniciály, bez diakritiky, takže „Novák, Jan“ je „Novak,J“), stejné tahy,
  stejný výsledek a data, která si neodporují. Na přání se za kopii považuje i partie, která
  končí dřív a je začátkem jiné. Kopie lze ukázat v seznamu nebo smazat; z každé partie zůstane
  ta kopie, která říká nejvíc – nejdelší, s komentáři, s výsledkem, s více údaji – a partie
  s komentáři nebo s výsledkem se nikdy nesmaže kvůli partii bez nich.
- **Smazané partie lze vrátit**: *Údržba → Smazané partie* vypíše smazané partie databáze a
  *Obnovit smazané* v nabídce pravého tlačítka nad seznamem vrátí vybrané pod jejich původními
  čísly. Smazaná partie byla vždy jen označená; teď lze označení zrušit.
- **Zhutnění**: *Údržba → Zhutnit* zapíše databázi znovu bez smazaných partií. Ty jsou pak pryč
  natrvalo – program upozorní, že to nejde vrátit – a místo po nich se uvolní, stejně jako místo
  po dřívějších verzích upravených partií. Partie se přečíslují. Nová databáze nahradí starou,
  až když je celá.
- **Záložka Údržba** v pásu karet obsahuje všechny tři: Dvojníci, Smazané partie, Zhutnit.
- **Co automatický komentář zapíše, si zvolíte**: značky tahů a značky hodnocení pozice,
  komentáře slovy, hodnocení motoru číslem za každým tahem („+0.35“, z pohledu bílého) a varianty
  motoru – nikde, u chyb a nepřesností, nebo u každého tahu, který by motor zahrál jinak. Volba
  se pamatuje. Dříve se vždy zapsaly značky, slova a varianty u chyb.
- **Co zapíše export do PGN**, také: dialog pro uložení se ptá, zda mají s tahy jít komentáře a
  značky a zda varianty – tedy holá partie, partie jen s komentáři, jen s variantami, nebo vše.
- Mazání mnoha partií najednou je mnohem rychlejší.
- Při velkém písmu nešel zvolit ročník při výběru soutěže z chess.cz jako zdroje: pole bylo
  vytlačené z dialogu. Kraj a ročník teď zůstávají v jednom řádku.

## 1.5.1 – 2026-12-05

- **Varianta kibice jde do partie dvojklikem**: její tahy se přidají od tahu na šachovnici –
  na konci varianty jako pokračování, jinde jako varianta. Šachovnice zůstane, kde je, a Ctrl+Z
  variantu zase odebere.
- **Stáhnout Stockfish**: tlačítko v *Motor → Motory* stáhne nejnovější Stockfish pro váš
  počítač z projektu Stockfish na GitHubu, ověří stažený soubor podle kontrolního součtu, který
  je tam uveden, a přidá motor do seznamu – není třeba ho hledat, rozbalovat a ukazovat na něj.
- Dialog zdrojů říká, kde jsou partie na počítači uložené: databáze zdroje vybraného v seznamu,
  s cestou, kterou lze označit a zkopírovat.

## 1.5.0 – 2026-12-05

- **Profil hráče**: *Komentování → Profil hráče*, nebo nabídka pravého tlačítka nad seznamem
  partií, sestaví zprávu o hráči z partií otevřené databáze – ze všech, nebo z těch v seznamu,
  za obě barvy, nebo za jednu. Ukáže výsledky podle barvy, roku a síly soupeře, přibližný výkon,
  délku partií, nejčastější soupeře a varianty zahájení, které hráč volí, s jejich názvy a
  úspěšností. Na přání se motor podívá na poslední partie a zpráva přidá časté chyby: přesnost,
  chyby podle fáze partie a podle stavu pozice, nevyhrané vyhrané pozice, druhy chyb, slabé tahy
  opakované ve stejné pozici s lepším tahem a zahájení, která stojí nejvíc. Počet partií ve
  zprávě je odkaz, který ty partie vypíše; zprávu lze uložit jako HTML nebo vytisknout.
- **Značky hodnocení pozice** při komentování: tlačítko *Pozice* na záložce *Komentování* a
  nabídka pravého tlačítka v notaci nabízejí `=`, `∞`, `+=`, `=+`, `±`, `∓`, `+-` a `-+` pro
  pozici po tahu, vedle značek pro tah samotný.
- **Zpět a znovu** pro upravovanou partii: Ctrl+Z a Ctrl+Y, nebo dvě šipky pod šachovnicí, vrátí
  a zopakují jakoukoli změnu – zadaný tah, komentář nebo značku, povýšenou nebo smazanou
  variantu, automatický komentář, údaje o partii. Vrátit lze i uloženou partii.
- Názvy zahájení pocházejí z tabulky projektu Lichess (volné dílo, viz THIRD-PARTY.md).
  V češtině mají hlavní zahájení a jejich nejznámější varianty české názvy („Sicilská obrana,
  Najdorfova varianta“); český název může říkat méně než anglický a vzácné zahájení si nechává
  anglický název.
- **Kopírování partie ze šachovnice**: tlačítko *Kopírovat* se nově ptá, co kopírovat – partii
  na šachovnici tak, jak je, uloženou i neuloženou, s právě přidanými komentáři, nebo partie
  vybrané v seznamu. Ctrl+C mimo seznam a nabídka pravého tlačítka v notaci kopírují také partii
  na šachovnici.
- Motor se po skončení práce řádně ukončí: ten, který na požádání neskončí, je ukončen, ten,
  který pracuje dál, je zabit, a s ním i vše, co spustil – motor za spouštěcím skriptem mohl
  po analýze dál zatěžovat procesor.

## 1.4.1 – 2026-12-05

- **The Week in Chess** jako zdroj partií: *Databáze → Zdroje → Přidat* ho nabízí vedle Lichess,
  Chess.com a chess.cz. Partie týdenních čísel se stahují do vlastní databáze – posledních deset
  čísel, nebo všechna od čísla, které zadáte (web je má od čísla 920) – a příští stažení přinese
  jen čísla, která vyšla mezitím.

- **Soubor na webu** jako zdroj partií: zadejte adresu souboru PGN, databáze ChessBase (`.cbh`,
  její ostatní soubory se vezmou z téhož místa), archivu ChessBase (`.cbv`) nebo souboru ZIP
  s čímkoli z toho, název a kódování textů, které nejsou v UTF-8 (západoevropské nebo české).
  Pozdější stažení čte soubor, jen když server řekne, že se změnil, a přidá jen partie, které
  v databázi ještě nejsou.

## 1.4.0 – 2026-12-04

- **Automatický komentář**: *Komentování → Automatický komentář* nechá motor projít každý tah
  partie a zapíše, co našel, do notace v jazyce aplikace: `?!`, `?` a `??` u tahů, které něco
  pouštějí, s větou o tom, co ztrácejí („Ztrácí kvalitu po 29.Jd4.“, „Propásnutý mat 3. tahem.“,
  „Pouští výhru z rukou, pozice je vyrovnaná.“), a lepší tah s jeho variantou; `!` u jediných tahů a
  obětí; a na konci poznámku, jak přesně která strana hrála. Volíte motor, čas na tah a čí tahy
  komentovat.
- **Smazat komentáře**: *Komentování → Smazat komentáře* (ve skupině *Text*) odstraní z partie
  všechny komentáře a značky, a když si to přejete, i varianty.
- **Seznam partií ve vlastním okně**: vytáhněte záložku databáze ze záložek, nebo na ni klikněte
  pravým tlačítkem a zvolte *Otevřít ve vlastním okně*, a její seznam partií se stane samostatným
  oknem – abyste viděli dvě databáze najednou, nebo dali seznam na druhou obrazovku. Šachovnice
  zůstává ta v hlavním okně: partie otevřená ze seznamu se ukáže tam. Zavřením okna se seznam
  vrátí mezi záložky.
- **Velikost písma**: *Nastavení → Velikost písma* nabízí pět velikostí písma, od malého po
  jedenapůlkrát větší než běžné; seznamy, tlačítka a mezery rostou s ním.
- **Kolečko myši**: otáčením kolečka nad šachovnicí se partie přehrává – k sobě o tah vpřed
  po hlavní variantě, od sebe o tah zpět.

## 1.3.0 – 2026-12-04

- **Import databází ChessBase**: *Import* nově přijme i databázi v klasickém formátu ChessBase –
  její soubor `.cbh`, nebo archiv `.cbv`, do kterého byla zabalena – a načte její partie s údaji,
  variantami, textovými komentáři a značkami tahů. *Kódování* v dialogu importu říká, jak číst
  jména a komentáře, které nejsou v UTF-8 (windows-1250 pro české databáze). Zatím se nečte:
  novější formát `.2cbh`, archivy s heslem (`.cbz`), barevné šipky a pole, časy na hodinách a
  hodnocení motorů a texty mezi partiemi; partie, kterou nelze přečíst, se ohlásí a vynechá.
- **Tablebáze koncovek**: jakmile na šachovnici zbude nejvýš sedm kamenů a nikdo nemůže rošovat,
  objeví se vedle notace a stromu zahájení záložka *Tablebáze*. Ukazuje z tablebáze Syzygy na
  Lichess každý tah, který lze zahrát, kdo po něm při nejlepší hře vyhraje (včetně pravidla
  padesáti tahů), počet tahů do matu, kde ho tabulky znají, a DTZ. Dvojklikem tah zahrajete.
  Stejně jako strom zahájení se ptá Lichess, jen když je záložka vidět.
- **Aktualizace**: jednou denně se OpenChessDB při spuštění zeptá GitHubu na poslední vydání a
  ve stavovém řádku řekne, že je k dispozici novější verze; kliknutí otevře její stránku. Nic se
  samo nestahuje ani neinstaluje. *Nastavení → Aktualizace* se podívá hned a má přepínač pro
  kontrolu při spuštění.
- **Stavění pozice**: kliknutí pravým tlačítkem na pole tam postaví vybranou figuru v opačné
  barvě, takže obě strany lze postavit bez návratu k paletě. (Dříve figuru odstranilo; k tomu
  klikněte na figuru, když je sama vybraná, odtáhněte ji ze šachovnice, nebo použijte *Guma*.)

## 1.2.1 – 2026-12-04

- **Strom zahájení**: druhá záložka vedle notace ukazuje pro pozici na šachovnici tahy, které
  hráli mistři, jejich výsledky a nejznámější partie, z průzkumníka zahájení Lichess. Dvojklik
  zahraje tah nebo otevře partii. Průzkumník se ptá, jen když je záložka vidět. Partie vybrané
  mezi nejznámějšími se kopírují pomocí Ctrl+C nebo se z nabídky pravého tlačítka vloží do
  otevřené databáze.
- Projekt má web, v angličtině a češtině (`docs/`, zobrazuje ho GitHub Pages).

## 1.2.0 – 2026-12-04

- **Zdroje**: partie hráče na Lichess nebo Chess.com se stahují do vlastní databáze
  (*Databáze → Zdroje*). Stahování běží na pozadí, lze ho zastavit a naváže tam, kde skončilo;
  příští stáhne jen nové partie. Partie jiných šachových variant než Chess960 se vynechají.
- Zdrojem jsou i soutěže družstev Šachového svazu ČR: zvolte ligu nebo krajskou soutěž
  libovolného ročníku z www.chess.cz, nebo vložte adresu její stránky. Soubory PGN k ní
  připojené se čtou znovu, jen když se změní, a partie, která je ve více souborech, se vezme
  jednou.
- **Kopírovat do databáze** v nabídce pravého tlačítka nad seznamem partií zkopíruje vybrané
  partie rovnou do jiné otevřené databáze.
- Tlačítka *Import PGN* a *Export PGN* se nově jmenují *Import* a *Export*, aby bylo místo.
- **Sledovat desku**: políčko nad seznamem partií. Dokud je zaškrtnuté, seznam ukazuje partie
  s pozicí na hlavní šachovnici a mění se s každým tahem, který tam zahrajete nebo přehrajete.
- Vydání mají kontrolní součty (`SHA256SUMS`) podepsané klíčem v `KEYS` a každý balíček
  potvrzení, že ho GitHub sestavil z tohoto repozitáře; viz *Checking a download* v README.

## 1.1.1 – 2026-12-03

### Přidáno
- **Chess960 (Fischerovy šachy).** Partie Chess960 se importují z PGN – poznají se podle značky
  `Variant` nebo podle práv na rošádu, která běžný šach nemá –, ukládají, přehrávají, hledají
  podle pozice a zase exportují. *Nová partie* nově otevře malou nabídku: běžná partie, partie
  Chess960 z jedné z 960 výchozích pozic (podle čísla nebo náhodně vylosované), nebo partie
  z libovolné pozice postavené na šachovnici. Rošádu zahrajete tahem krále na věž nebo na pole,
  kde skončí. Motorům se řekne, že jde o Chess960; motor, který variantu nezná, to oznámí, místo
  aby analyzoval nesmysly. V seznamu partií ukazuje sloupec ECO u těchto partií *960* a dialog
  hledání umí ukázat jen je. Databáze běžných partií se čtou a zapisují přesně jako dosud.
  (Knihovna: `Chess960`, `Board.fromFen(fen, chess960)`, `Board.isChess960()`, `isCastling(move)`,
  `GameFilter.chess960()`, `GameInfo.chess960()`; výchozí pozice Chess960 se ukládá s právy
  na rošádu podle sloupců věží a rošáda v ní je tah krále na věž.)
- **Nová partie z pozice.** *Nová partie → Partie z pozice…* začne partii z pozice postavené
  v editoru pozice.

## 1.1.0 – 2026-12-03

### Změněno
- **Nový název: OpenChessDB.** Aplikace se jmenovala Tabiya; to jméno už nese jiný šachový
  program. Formát databáze a přípona `.tby` se nemění, takže stávající databáze se otevřou jako
  dosud, a nastavení (jazyk, vzhled, motory, otevřené databáze) se při prvním spuštění převezme.
  Log je nově ve složce pojmenované podle nového názvu a linuxový balíček se jmenuje
  `openchessdb` – starý balíček `tabiya` odstraňte ručně.
  (Knihovna: artefakt Maven je nově `cz.technecium:openchessdb-core` a balíčky jsou pod
  `cz.technecium.openchessdb`.)

## 1.0.5 – 2026-12-03

### Přidáno
- **Tisk.** *Databáze → Tisk* (Ctrl+P) a *Tisk…* v nabídce pravého tlačítka nad seznamem partií
  vytisknou partii na šachovnici nebo partie vybrané v seznamu – bez výběru všechny vypsané.
  Stránky jsou sázené jako šachová kniha: dva sloupce, hráči a turnaj jako nadpis, hlavní
  varianta tučně, varianty v závorkách, komentáře kurzívou, v notaci zvoleného jazyka. Náhled
  ukáže stránky, než půjdou na tiskárnu; každá partie může začínat na nové stránce a text může
  být zarovnaný do bloku, nebo jen vlevo, v jedné ze tří velikostí písma. Žádná knihovna
  nepřibyla: tiskne tiskový dialog systému, a kde to systém nabízí, uloží i do PDF.
- **Diagramy.** *Komentování → Diagram* (také v nabídce pravého tlačítka nad tahem) si vyžádá
  diagram pozice po tomto tahu při tisku partie; notace ho ukazuje jako *[diagram]*. Ukládá se
  stejně jako v ChessBase, jako `[#]` v komentáři, takže přežije export do PGN a import. Tiskový
  dialog navíc umí dát diagram po každých několika tazích.

## 1.0.4 – 2026-12-03

### Opraveno
- Pozastavený kibic začal znovu analyzovat, jakmile se ukázal jiný tah.
- Zavření kibice, jehož motor se teprve spouštěl, nechalo motor běžet na pozadí.
- Po přetažení sloupců seznamu partií do jiného pořadí řadilo kliknutí na záhlaví podle
  špatného sloupce.
- Databázi dosaženou přes odkaz, nebo zapsanou jinou velikostí písmen, šlo otevřít v druhé
  záložce vedle sebe samé.
- *Údaje o partii* nahradily neobvyklý výsledek (cokoli jiného než `1-0`, `0-1`, `1/2-1/2`, `*`)
  znakem `*`.
- Přidání programu, který není šachový motor, mohlo okno zmrazit až na 15 sekund.
- Drobnosti: v kibici mohl probliknout řádek předchozí pozice, motor, který hned skončil, se
  hlásil jako „zastavený“ místo „nepodařilo se spustit“, nabídka pravého tlačítka nad seznamem
  partií si nechávala barvy předchozího vzhledu a popisek uloženého stavu psal číslo partie
  s oddělovačem tisíců.

## 1.0.3 – 2026-12-02

### Přidáno
- **Uloženo, nebo ne?** Záhlaví partie ukazuje, zda je partie v editoru uložená: šedě prázdná
  nová partie, červeně partie, která nebyla nikdy uložena nebo má neuložené změny, zeleně
  s databází a číslem partie, jakmile je uložená.
- **Dialog hledání partií.** *Hledání → Partie* (Ctrl+G) a tlačítko *Filtr…* pod seznamem partií
  otevřou dialog se všemi podmínkami hledání na jednom místě: bílý a černý (i bez ohledu
  na barvy), turnaj, místo, rozsah dat, rozsah Elo (oba hráči, aspoň jeden, nebo průměr), kolo,
  rozsah ECO, počet tahů, výsledky, partie s komentáři nebo variantami a pozice. Pole hráče pod
  seznamem zůstává jako rychlý filtr a výsledek dál zužuje.
  (Knihovna: `GameFilter` získal `site`, `dates`, `elo`, `rounds`, `moves`, `results`,
  `commented`, `withVariations`, `ignoreColours` a `and`; příkazová řádka `--site`, `--date`,
  `--elo`, `--round` a `--moves`.)
- **Sloupec Kolo.** Seznam partií ukazuje kolo a řadí podle něj: nejdřív podle kola a pak podle
  čísla za tečkou (1.1, 1.2, 2.1, 2.2, … 10.1). Databáze z dřívějších verzí fungují beze změny.
  (Knihovna: `SortBy.ROUND`; hlavička drží podkolo ve dvou svých rezervovaných bajtech.)
- **Mazání ze seznamu partií.** *Smazat* nově maže partie vybrané v seznamu – klidně několik
  najednou – také klávesou Delete a z nabídky pravého tlačítka.

### Opraveno
- Po smazání partie nedělalo *Smazat* nic, dokud se neotevřela jiná partie: mazalo vždy jen
  partii na šachovnici.

### Změněno
- **Partie si při úpravě tahů nechává své číslo.** Dosud uložení partie, jejíž hlavní varianta
  se změnila, partii smazalo a přidalo ji znovu na konec databáze. (Knihovna:
  `ChessDatabase.replaceGame` nově vždy vrací id, které dostala.)

## 1.0.2 – 2026-12-02

### Přidáno
- **Export do PGN.** *Databáze → Export PGN* a nabídka pravého tlačítka nad seznamem partií
  zapíšou vybrané partie – bez výběru všechny vypsané – do souboru PGN.
- **Nové šachové figury.** Šachovnice nově ukazuje klasickou sadu figur Colina M. L. Burnetta.
  Figury jsou součástí aplikace, takže vypadají na každém systému stejně.
- **Česká notace.** V českém rozhraní se tahy píšou s K, D, V, S, J (Jf3, Dxd8+) v notaci
  i v kibicích. Partie se dál ukládají a exportují v anglické notaci PGN.
- **Kliknutím na komentář ho upravíte.** Kliknutí na komentář v notaci ho otevře k úpravě a
  přejde na jeho tah.
- **Soubor s logem.** OpenChessDB zapisuje log toho, co dělá: spuštění, otevřené a zavřené
  databáze, importy a exporty, motory a každou chybu. *Nastavení → Log* otevře složku se soubory
  logu, aby je šlo přiložit k hlášení problému.
- **Nečekané chyby se ohlásí.** Když se stane něco, co aplikace nečekala, řekne to dialog a
  uvede soubor s logem, místo aby chyba prošla bez povšimnutí.

### Opraveno
- Balíček `.deb` nešel nainstalovat na systémech, kde má zvuková knihovna ALSA jiný název
  balíčku než na počítači, kde se sestavoval. OpenChessDB nevydává žádný zvuk, takže ji balíček
  už nevyžaduje.

### Změněno
- README vysvětluje, který soubor stáhnout pro který systém, a odkazuje přímo na poslední vydání.

## 1.0.1 – 2026-12-02

### Přidáno
- **Tmavý režim.** *Nastavení → Tmavý režim* přepne vzhled na místě; partie, otevřené databáze
  a běžící kibicové zůstanou, jak jsou. Při prvním spuštění se OpenChessDB řídí vzhledem
  nastaveným v macOS nebo Windows.

### Změněno
- Jazyk, tmavý režim a *O aplikaci* se přesunuly ze záložky Domů v pásu karet na vlastní záložku
  *Nastavení* – do okna běžné šířky se už nevešly.

## 1.0.0 – 2026-12-02

První vydání.

- **Formát databáze** `.tby` pro miliony partií: hledání podle přesné pozice (včetně strany
  na tahu, práv na rošádu a braní mimochodem), podle hráče, barvy, turnaje, roku, výsledku a
  kódu ECO; komentáře a varianty; import z PGN.
- **Aplikace pro počítač** pro Windows, macOS a Linux:
  - více databází otevřených v záložkách, partie se mezi nimi kopírují pomocí Ctrl+C / Ctrl+V;
  - partie se přehrávají šipkami, zadávají a upravují na šachovnici, s variantami, komentáři a
    značkami tahů;
  - hledání pozice ze šachovnice nebo z pozice postavené v dialogu;
  - hledání hráče, které nedbá na pořadí slov, velikost písmen a diakritiku;
  - kibicové: jeden nebo více motorů UCI analyzuje pozici na šachovnici, se správou motorů;
  - anglické a české rozhraní.
- **Balíčky** s vlastním Java runtime, sestavované přes GitHub Actions.
