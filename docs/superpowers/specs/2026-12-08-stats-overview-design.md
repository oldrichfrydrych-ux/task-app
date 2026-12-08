# Statistiky — design

8 December 2026. Olda si 8. prosince vyžádal „přehled statistik" a na nabídku, že to může celé
navrhnout Claude, odpověděl *Navrhni sám*. **Takže všechno v tomto dokumentu je návrh Clauda, ne
jeho rozhodnutí** — kromě jedné věci: řekl „můžeš jí schovat do nastavení jako statistiky", takže
dveře do obrazovky jsou jeho volba (viz Kde to žije).

V `docs/design.md` statistiky dosud nejsou. Jediná zmínka o číslech je uvnitř **Fáze 5** (focus
timer): „focus time dnes a tento týden, podle seznamu a úkolu". Tenhle návrh je o fázi dřív a
focus se vědomě nedotýká — nechává mu místo (viz Co čeká).

## Intent

Appku Olda používá od 23. listopadu každý den a **nikde se nemůže podívat zpátky**. Dnešní den
shrne pruh na obrazovce Dnes (`ui/today/DayGlance.kt`) a tím to končí: včerejšek je pryč, týden
neexistuje. Zároveň v databázi už týdny leží všechno, z čeho jde zpětný pohled postavit — každé
dokončení má svou časovou značku.

Obrazovka má odpovědět na dvě otázky, a to v té době, kdy si je člověk klade: **„jak to šlo?"** a
**„kde to drhne?"** Nic víc. Protože se schovává do nastavení, není to denní obrazovka — je to
místo, kam se jde jednou za čas podívat, a podle toho je navržená: málo panelů, každý jedna věta a
jeden obrazec.

## Goals

- **Jeden obrazec a jedna větu na panel.** Panel, který potřebuje legendu, je špatný panel.
- **Všechno z dat, která appka už má.** Žádná nová knihovna, oprávnění, ani nové pole v syncu.
- **Čte se poctivě od prvního dne.** Patnáct dnů dat nesmí vypadat jako rozbitý graf.
- **Dvě čísla, která jsou vidět vedle sebe, musí znamenat to stejné** — nebo u sebe mít, čím se
  liší. Pruh na Dnes počítá *úkoly, které na dnešek padly*; tahle obrazovka počítá *dokončení, která
  se stala*. To nejsou stejná čísla a obrazovka to musí říct.
- **Jádro zůstává připravené na Windows.** Veškerý počet je čistý Kotlin v `data/stats/`, bez
  `android.*` a bez `Context`.

## Non-goals

- **Focus time a odpracované minuty.** To jsou data, která zatím neexistují; vznikají ve Fázi 5.
  Obrazovka pro ně má připravené místo a nic víc.
- **Cíle a dlouhodobé projekty** (Fáze 7). `goalId` je v tabulce rezervovaný a nikdo ho nezapisuje.
- **Historie zachycení** („kolik úkolů jsem za den nahodil"). Úkoly nemají čas vzniku, viz
  Omezení — zpětně to nejde a návrh to nepředstírá.
- **Historie odkládání** („o kolik dnů průměrně posouvám"). Appka si nevede žádný záznam o tom, že
  úkol byl přeplánovaný; zná jenom dnešní stav. Panel *Čeká* místo toho říká pravdu o přítomnosti.
- **Grafy přes rok, měsíční srovnání, heatmapa roku.** Za dva týdny provozu by to byl prázdný
  obrazec, který slibuje něco, co neuvidí ani na jaře.
- **Export.** Záloha do souboru (Nastavení → *Back up now*) už dnes obsahuje celou databázi, takže
  kdo chce vlastní graf v Excelu, má data po ruce. Druhé dveře pro to nevznikají.
- **Vyhozené úkoly.** `deletedAt` by to umožnil spočítat, ale „kolik jsem toho zahodil" není
  informace, podle které se člověk rozhodne.

## Anti-goals

- **Skóre, známka, bodování.** TickTick dává „productivity score"; tahle appka existuje mimo jiné
  proto, že se Oldovi TickTick nelíbí. Číslo, které ho hodnotí, je přesně to, co tu být nemá.
- **Čísla, která si odporují.** Když pruh na Dnes říká 3 ze 7 a statistiky říkají za dnes 5,
  obrazovka ztratila důvěru, i kdyby obě měly pravdu. Proto má každý panel u sebe, co počítá.
- **Obrazovka, která v prvním týdnu lže.** Panel, který nemá dost dat, se neukáže prázdný ani s
  nulou — neukáže se vůbec, nebo řekne, z kolika úkolů počítá.
- **Čísla, která přepočítá sync.** Dokud dokončení v Gmailu dostane značku *času synchronizace*
  (viz Omezení), denní sloupce lžou. Tohle se opravuje jako součást práce, ne „někdy potom".
- **Nová knihovna na grafy.** `DayGlance` skládá dělený pruh z `Box`ů vážených počtem a svou
  miniaturu dne kreslí Compose `Canvas`em. Tahle obrazovka používá to stejné a nic nepřidává.

## Omezení (co data umí a co ne)

Všechno níž je ověřené v kódu 8. prosince, ne odhadnuté:

- **`completedAt` existuje** (`data/entity/TaskEntity.kt`), v epoch millis, a `markDone` je
  no-op, když úkol už v tom stavu je — takže první značka vydrží. Odtud se počítá úplně všechno,
  co je v tomhle návrhu historie.
- **Dokončení ze Googlu má špatný čas.** `data/sync/TaskSync.kt:242` zapisuje
  `completedAt = clock.millis()`, tedy *kdy se o tom telefon dozvěděl*. Úkol odškrtnutý v Gmailu v
  pondělí a synchronizovaný ve středu bude ve statistikách středa. Google přitom svůj čas posílá —
  `GoogleTask.completed` je v `data/sync/GoogleDtos.kt:35` a mapper ho ignoruje. **Tohle je oprava,
  kterou si obrazovka vynucuje** (viz Dvě opravy dat).
- **`SyncReset` přepíše značky všem.** Plný re-import udělá z celé historie jeden den. Nedá se tomu
  zabránit, dá se to jen vědět — a protože záloha v Nastavení drží celou databázi, je to další
  důvod zálohovat před resetem.
- **Čas vzniku úkolu neexistuje.** V tabulce je `updatedAt`, který se hýbe při každé úpravě, a to
  není totéž. Cokoliv o zachycování je tedy nedostupné, a každý den bez toho sloupce je den, který
  už se nedopočítá.
- **Pruh na Dnes počítá jinak.** `TaskDao.observeDoneCount` je `WHERE done = 1 AND dueDate =
  :epochDay` — hotové úkoly *toho dne*, bez ohledu na to, kdy se odškrtly. Statistiky počítají
  `completedAt` v daném dni, bez ohledu na to, na kdy úkol byl. Úkol z minulého týdne odškrtnutý
  dnes se do pruhu nepočítá a do statistik ano.
- **Historie je ke dnešku asi patnáct dnů**, z toho 31 úkolů přišlo importem z TickTicku a jejich
  `completedAt` je čas importu, ne původního splnění.
- **Délka úkolu (`durationMinutes`) je nepovinná** a zapisují ji tři cesty (řádek Length, psané „na
  45 minut", chip v quick-addu). Kolik úkolů ji reálně má, se bez sqlite3 na PC ani na telefonu
  nedá zjistit — proto je panel o minutách podmíněný, ne pevný.
- **Priorita 4 znamená „žádná"**, ne nejnižší.

## Přístupy

**A — Vlastní obrazovka s panely** *(doporučuji, a Olda už vybral i dveře)*. Jedna obrazovka pod
Nastavením, pět panelů, každý jedno číslo a jeden obrazec. Má kam růst (focus ve Fázi 5 je šestý
panel) a je to jediné místo, kde se dá dívat zpátky. Platí se za ni jednou obrazovkou a jedním
novým balíčkem v `data/stats/`.

**B — Čísla rozsypaná po appce.** Žádná nová obrazovka: pruh týdne na Dnes, počet hotových na
dlaždici seznamu, řetěz na detailu opakovaného úkolu. Levnější na pochopení, nic se nemusí hledat,
a sedí to ke klidnému vzhledu. Ale pohled zpátky nevznikne — šest malých čísel není přehled, a Olda
chtěl „přehled". Zahozeno, **ale její nejlepší kus zůstává**: pruh na Dnes už existuje jako
`DayGlance` a je to vlastně denní statistika; tohle je jeho velká verze.

**C — Jen export.** Záloha už celou databázi do souboru dává; stačilo by k ní přidat CSV a graf si
udělat na počítači. Nejlevnější ze všech a nekonečně pružné. Zahozeno jako *hlavní* cesta: na
otázku „jak to šlo" má odpovědět telefon v ruce, ne Excel za týden. Jako doplněk to má smysl a
Fáze 8 (Windows) k tomu bude mít lepší obrazovku než tabulka.

**D — Dashboard jako v TickTicku** (skóre, trendy, achievementy). Zahozeno: jde to proti anti-goalu
ve specifikaci („matching TickTick feature for feature") a proti důvodu, proč tahle appka vznikla.

## Co obrazovka ukazuje

Šest panelů pod sebou, scrollovatelně, v UI angličtině (CLAUDE.md: uživatelský text jen ve
`strings.xml`). Náčrtky jsou textové, ne hotový vzhled:

**Hlavička — období.** Tři chipy: `7 days` · `30 days` · `All`. Výchozí 7 dnů. Volba se nikam
neukládá; je to pohled, ne nastavení.

**1 · Done** — kolik a jak rozloženě.

```
  DONE                                    last 7 days
  41                 ▁ ▃ ▆ ▂ ▅ █ ▃
  tasks completed    Mo  Tu  We  Th  Fr  Sa  Su
  5.9 a day · 9 days in a row
```

Sloupce jsou dokončení po dnech z `completedAt`, jedna barva (akcent tématu), bez os a bez mřížky.
„9 days in a row" je počet dnů v řadě s aspoň jedním dokončením, ke dnešku — dnešek se do řady
počítá jen tehdy, když už dnes něco je, aby ráno řada nespadla na nulu.

**2 · On time** — jediný panel o tom, kde to drhne.

```
  ON TIME
  ███████████████████░░░░░░░
  32 on time · 9 late · typically 2 days late
  of 36 completions that had a day
```

Počítá se jen z dokončení, která měla `dueDate`: včas = den `completedAt` ≤ `dueDate`. „Typically"
je medián, ne průměr — jeden úkol odškrtnutý po třech týdnech by průměr utrhl. Poslední řádek je
tam proto, aby bylo vidět, že se čtyři dokončení bez data nepočítají.

**3 · By list** — kam to jde, stejným jazykem jako pruh na Dnes.

```
  BY LIST
  ████████████▆▆▆▆▆▆▆▅▅▅▅▃▃
  Práce 18 · Domácnost 11 · Osobní 7 · Inbox 5
```

Jeden pruh dělený barvami seznamů, pod ním jména s počty. Barvy jsou ty jeho
(`ui/theme/ListPalette.kt`, `parseHex`), žádná vlastní paleta — jinak by se grafy a seznamy
rozešly.

**4 · Waiting** — jediný panel v přítomném čase.

```
  WAITING
  7 overdue · oldest 11 days
  3 in the Inbox with no day
```

Z dnešního stavu, ne z historie: nesplněné s `dueDate < dnes`, a Inbox bez data. Tohle je číslo, po
kterém se dá rovnou něco udělat, a proto je na obrazovce, i když to není statistika v pravém slova
smyslu.

**5 · Planned time** — podmíněný panel.

```
  PLANNED TIME
  you finished 6 h 15 m of the 9 h 30 m you had planned
```

Součet `durationMinutes` dokončených úkolů proti součtu všech úkolů v období, které délku měly.
**Ukáže se jen tehdy, když délku má aspoň pět úkolů v období** — jinak je to větička o dvou úkolech,
která vypadá jako statistika. Není to odpracovaný čas; ten umí až Fáze 5 a panel to říká slovem
*planned*.

**6 · Focus** — místo, ne panel. Dokud Fáze 5 nic nezapisuje, **není vidět vůbec** (ne „0 h 0 m").
V návrhu je proto, aby bylo předem jasné, že se obrazovka kvůli němu nebude předělávat.

**Prázdný stav.** Když v období není ani jedno dokončení, celá obrazovka je jedna věta — „Nothing
completed yet in this period." — a nic jiného. Žádné nuly, žádné prázdné osy.

## Kde to žije

**Oldova volba z 8. prosince: schované v nastavení jako *Statistics*.** Řádek v
`ui/settings/SettingsScreen.kt`, který otevře vlastní obrazovku — úplně stejný vzor, jakým se tam
už otevírá editor témat (`Routes.THEME_EDITOR` v `ui/nav/AppNavHost.kt:166`), takže vzniká
`Routes.STATS` a `ui/stats/StatsScreen.kt` a v navigaci se nic nepřerovnává.

Co to **nebude**:

- **Pátá karta ve spodní liště.** Specifikace drží páté místo pro dlouhodobé plánování (Fáze 7,
  „inside Lists at first; it can become a fifth tab"). Statistiky by ho zabraly a na denní
  obrazovku nepatří.
- **Sekce uvnitř Nastavení.** Nastavení je pět sekcí pod sebou; šestá, která je místo přepínačů
  plná grafů, by ten rytmus rozbila. Řádek, který něco otevře, ne sekce.

Jedny druhé dveře by se nabízely: **ťuknutí na pruh na obrazovce Dnes**, protože ten pruh je denní
verze téhle obrazovky a přechod by to sám vysvětlil. Olda řekl „schovej to do nastavení", takže se
to nestaví — zmiňuju to jako věc, která je potom na jedno `onClick`, kdyby mu cesta přes nastavení
přišla dlouhá.

## Jak se to počítá

- **Dotazy** přibydou do `data/dao/TaskDao.kt` jako nové `@Query`. Každý respektuje pravidlo celého
  DAO: `deletedAt IS NULL`. Dokončení se čtou přes `completedAt BETWEEN :from AND :to` (millis), ne
  přes `done = 1`, aby „hotové kdysi" nespadlo do tohoto týdne.
- **Počet je čistý Kotlin** v novém balíčku `data/stats/` — `StatsRange.kt` (období na hranice v
  millis), `DayBuckets.kt` (millis → lokální dny, přes předaný `Clock`, nikdy přes
  `ZoneId.systemDefault()` uvnitř), `StatsSummary.kt` (data class, kterou obrazovka jen kreslí).
  Žádný `android.*` import, žádný `Context` — jádro musí zůstat použitelné ve Fázi 8.
- **Hodiny se předávají**, jako to dělá `TaskRepository(clock)`. Jinak nejde napsat test „co se
  stane o půlnoci" ani „co když si přepne časovou zónu" — a `LiveZoneClock` v repozitáři existuje
  právě proto, že zóna se za běhu mění.
- **Jeden `Flow` pro celou obrazovku.** `StatsRepository.observe(range)` sloučí dotazy a vrátí jeden
  `StatsSummary`; ViewModel nic nepočítá. Obrazovka se otevírá zřídka, takže se nic necachuje.
- **Kreslí se tím, co appka už má** (`DayGlance.kt`) — a dělený pruh by měl vzniknout jako
  společná komponenta `ui/components/SplitBar.kt`, kterou pak použijí oba, místo druhé kopie téhož.
- **Testy první**, jak velí CLAUDE.md: unit testy na `data/stats/` (hranice dnů, půlnoc, prázdné
  období, medián zpoždění, řada dnů s dírou, přechod letního času), teprve pak obrazovka. Compose
  testy na obrazovku ano, **ale device suite přes `am instrument`**, nikdy
  `connectedDebugAndroidTest` — to odinstaluje appku a vezme s sebou Oldovy skutečné úkoly.

## Dvě opravy dat, které to potřebuje

**1 · Čas dokončení ze Googlu** *(nutné, bez toho panel Done lže)*. `TaskSync.kt:242` nahradí
`clock.millis()` časem z `GoogleTask.completed`, když ho Google poslal, a `clock.millis()` zůstane
jako záloha, když ne. Důležité: **`completed` se nepřidává do `SyncFields` ani do shadow** — shadow
je o pěti polích, na kterých se telefon a Google shodli, a přidat do něj šesté by rozhýbalo sync u
každého hotového úkolu. Je to hodnota, kterou se vyplní sloupec při zápisu, ne pole, které se
porovnává.

**2 · Sloupec `createdAt`** *(doporučuju, ale je to k zahození)*. Dnešní obrazovka ho nepoužije ani
na jednom panelu. Důvod ho přidat je jediný: **každý den bez něj je den, který se už nedopočítá**,
a „kolik jsem toho za den nahodil" je u appky postavené na rychlém zachycení dobrá otázka. Cena je
migrace schématu 6 → 7, a to je mezi sessionami jednosměrné dveře: jak se na telefon dostane build
se schématem 7, žádný starší ho neotevře (Room downgrade odmítne) a obnova ze starší zálohy chce
migraci. Takže ano, ale vědomě — a kdyby Olda řekl ne, obrazovka z toho nemá ani škrábnutí.

## Jak velká práce to je

**Projekt, ne malá změna** — nový balíček, nová obrazovka, nový řádek v nastavení, oprava v syncu.
Dává to plán o šesti až osmi úkolech. Rozumné rozdělení na dvě části:

- **Teď:** oprava času ze Googlu, `data/stats/` s testy, obrazovka s panely 1–5, řádek v
  Nastavení. To je celý přehled, jak ho Olda chtěl.
- **Potom, jako samostatná věc:** panel **Repeats** — řádek za každý opakovaný úkol s posledními
  splněními jako tečky (`●●●○●●●  6 of 7`). Z dat to jde: instance opakování jsou spojené přes
  `rolledFromTaskId` a rytmus umí přečíst `data/recurrence/`. Ale „kolik se jich *mělo* stát" se
  musí dopočítat přehráním RRULE, a to je samo o sobě víc kódu než zbytek obrazovky. Je to
  nejcennější panel na dlouhé trati a nejhorší věc, se kterou začínat.

## Co čeká na jinou fázi

- **Focus a odpracovaný čas** — Fáze 5. Šestý panel, obrazovka se kvůli němu nepředělává.
- **Cíle a dlouhodobé projekty** — Fáze 7. Až `goalId` někdo zapisuje, přijde panel „kolik z cíle je
  za mnou".
- **Statistiky na Windows** — Fáze 8. Protože je počet v `data/stats/` čistý Kotlin, přesune se s
  jádrem a jen se překreslí na širší okno.

## Co nechávám staviteli

- Jak přesně vypadají sloupce v panelu Done (šířka, mezera, zaoblení) a jestli má pruh *On time*
  stejnou výšku jako `BarHeight = 8.dp` v `DayGlance`.
- Jestli společný dělený pruh vznikne jako nová komponenta v `ui/components/`, nebo se
  `DayGlance`ův vytáhne na místě.
- Anglická znění všech nápisů (`strings.xml`), včetně množných čísel.
- Hranici pro panel *Planned time* (navrženo pět úkolů s délkou) a kolik dnů znamená `All`, když je
  historie krátká.
- Pořadí dotazů v `StatsRepository` a jestli se `combine` vejde do jednoho, nebo se dělí.
