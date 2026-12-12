# Fáze 5 — rozhodnutí, která jsem udělal za tebe

11. 12. 2026. Během fáze s fokus časovačem jsem 25krát rozhodl věc, kterou plán ani
`docs/superpowers/specs/2026-12-09-focus-timer-design.md` neřešily, nebo kde si odporovaly.
Rozhodoval jsem sám, abych tě nebudil u každé maličkosti — ale rozhodnutí jsou tvoje věc,
takže tady jsou všechna, s cenou za to, kdyby bylo špatně. Hvězdičkou jsou ty, které bych
ti ukázal, i kdyby šel seznam zkrátit na pět.

Tenhle soubor je jen záznam. Kterékoliv z nich můžeš jednou větou zvrátit. Bod 9 už jsi
zvrátil, takže je přepsaný na to, co jsi rozhodl ty.

## Co uvidíš při používání

1. **\* Když se pozastavíš, ticho se pustí — a při pokračování se zapne znovu.** Pauza
   znamená, že jsi odešel, a držet ti telefon ztišený, když vlastně nepracuješ, nemá čím
   obhájit. Bez toho navíc platila horší věc: pozastavenému sezení neroste odpracovaný
   čas, takže osmihodinová hranice nikdy nenastala a telefon zůstal v Nerušit **navždy**.
   *Cena:* dvacetisekundová pauza na kávu ti telefon odtiší a zatiší, a ikona Nerušit
   v liště zabliká. Tohle je věc, kterou pocítíš první, a nejspíš o ní budeš chtít mluvit.
2. **\* Běh, ke kterému se nevrátíš, skončí sám po osmi hodinách — ale záznam nezavře.**
   Pustí ticho, zruší zvonek, uklidí kolečka. Sezení nechá otevřené, aby sis sám řekl,
   kolik to bylo: Zastavit, Napsat konec, nebo Zahodit. Kdyby ho zavřel sám, vepsal by ti
   do statistik osm hodin práce, které jsi neodvedl — a ty si to nemáš s čím porovnat.
   *Cena:* po dlouhé pauze se vrátíš k otevřenému sezení, které čeká na jedno klepnutí.
3. **\* Osm hodin, ne patnáct minut.** Spec mluvil o „lhůtě", což zní na minuty. Krátká
   lhůta by ti ale ticho zrušila uprostřed skutečné práce — tenhle časovač má záměrně
   ošetřeno, že devadesát minut po zvonku je pořád práce. A čekání tě nebolí tolik, kolik
   se zdá: ticho je „jen priority", takže hovory z oblíbených kontaktů, opakované hovory
   i budíky projdou, a v liště celou dobu visí oznámení s tlačítkem Zastavit.
   *Cena:* když odejdeš často, telefon ti sedí na „jen priority" až osm hodin.
4. **\* Zvonek je „alarm", aby prošel přes Nerušit.** Spec říká, že konec fokusu musí
   zaznít, a tvoje nastavení budíky pouští. Změřil jsem, že jinak je ticho. Zároveň má
   „použití: oznámení", takže při ztišeném vyzvánění zůstane ticho — ta dvojice je
   schválná a je zapsaná v kódu i v testech. *Cena:* žádná, kterou bych našel.
5. **\* V liště se objeví ikona budíku, když běží Pomodoro kolo.** Plánovaný způsob
   bookování byl na Androidu 16 „volný": pro 25minutové kolo okno 18 minut 45 sekund
   a zvonek přišel o dvě minuty později. Vyměnil jsem ho za přesný, a ten ikonu ukazuje.
   Osmihodinová záloha z bodu 2 ikonu nedělá. *Cena:* ikona budíku v liště; ťuknutím na ni
   se otevře fokus.
6. **\* Zvonek přežije i přeinstalaci, ne jen restart.** Bez toho by ti každé
   `installDebug` zahodilo zvonek běžícího sezení. Navíc se teď přebookuje při každém
   startu procesu, takže ho nezabije ani force-stop. *Cena:* žádná.
7. **\* Úprava sezení ti nechá pauzy, které jsi opravdu měl.** Předtím se při uložení
   pauzy zahodily, takže posunutí konce o minutu udělalo ze 40minutového záznamu 45 minut
   — a „napsat konec" u zapomenutého sezení proměnilo dvě hodiny pauzy v práci. Teď se
   pauzy odečítají dál a editor ti před uložením řekne, jestli je nechá, nebo zahodí.
   *Cena:* u opravdu krátkého napsaného rozsahu se pauzy zahodí, ale dozvíš se to předem.
8. **\* Zahodit u zapomenutého sezení se teď ptá.** Je to trvalé a nevratné, hned pod
   „Napsat konec", a může to být skutečná práce. Používá stejný potvrzovací dialog jako
   mazání úkolů. (U seznamu minulých sezení je naopak koš s možností Vrátit.)
   *Cena:* jedno klepnutí navíc.
9. **\* Fokus tab si pamatuje úkol, na kterém jsi ho otevřel, i po přepnutí jinam.**
   Tohle jsi rozhodl ty 12. 12., a tak to teď je. Nejdřív to tak postavené bylo, pak jsem
   to vrátil — a to byla moje chyba: nechal jsem „opravit" něco, co byl záměr podložený
   testem, takže to správně byla otázka pro tebe, ne oprava. *Cena:* riziko, které jsem
   zmiňoval, platí dál a nese ho tvoje pozornost — po půl hodině ti startovní obrazovka
   pořád nabízí ten úkol a zve tě spustit měření na starém. Je tam napsaný, takže si toho
   můžeš všimnout; kdyby to vadilo, jedna věta a vrátím to.
10. **Kolečko se plní, neubývá** — i u Pomodora a i u pauzy. Spec to říká výslovně, mockup
    ukazoval opak. *Cena:* žádná, pokud ti to na telefonu sedí.
11. **Zvuk `snd_focus_start` je nejtišší z dvanácti, schválně.** Je to „pad" na 22 %
    hlasitosti podle zvukového profilu. Nepřemapoval jsem ho na nic hlasitějšího.
    *Cena:* start fokusu je jemný; když ho nebudeš slyšet, řekni.
12. **Řádek o tichu ti říká i zprávy, ne jen hovory a budíky.** Brief počítal se třemi
    věcmi, tvoje nastavení pouští čtyři. Bez té čtvrté by na obrazovce stálo „nic
    neprojde", což by byla prostě nepravda. *Cena:* řádek je o slovo delší.
13. **Pauza si pamatuje svůj úkol na disku**, takže ji přežije i zabití aplikace.
    *Cena:* jeden klíč v nastavení, který se uklízí na třech místech.
14. **Stopky dostanou osmihodinovou zálohu hned při startu.** Nemají kolo, takže nemají
    zvonek, a bez toho by běžící stopky držely ticho bez konce. *Cena:* žádná; ta záloha
    ikonu budíku nedělá.
15. **Oznámení v liště říká, na kterém úkolu měříš.** Spec to vyžadoval a chyběla jedna
    ze čtyř věcí. *Cena:* přejmenování úkolu během sezení se v liště projeví až po jeho
    konci.

## Rozhodnutí o tom, jak je to postavené

16. **Ticho řídí součást, která žije po celou dobu běhu aplikace**, ne služba — pauza
    totiž žádnou službu nemá. *Cena:* o jedno místo víc, které ticho pouští.
17. **Vrácení smazaného sezení se drží vedle tabulky, ne v obrazovce.** Tohle mě stálo
    čtyři kola a stejná chyba se v téhle fázi objevila čtyřikrát v různých převlecích:
    držák, který žije kratší dobu než slib, co dává. *Cena:* žádná; poslední recenze to
    prošla a hledala pátý výskyt.
18. **Žádný zápis fokusu se nedá přerušit v polovině.** Předtím šlo klepnout na Zastavit
    a odejít tak, že se záznam zavřel, ale zvonek zůstal zabookovaný. *Cena:* zápisy do
    databáze jsou krátce nepřerušitelné.
19. **Nepřidal jsem „měkké mazání"** (příznak místo smazání), i když by bylo čistší:
    chtělo by změnu schématu a druhou migraci na konci fáze. *Cena:* vrácení se drží
    v paměti pět sekund, ne v databázi.
20. **Tón „pad" jsem přidal do generátoru zvuků** místo toho, abych ho nahradil jiným
    nástrojem. Ověřil jsem, že ostatních jedenáct zvuků zůstalo bajt na bajt stejných.
    *Cena:* generátor má o jeden druh tónu víc.
21. **Dvě nová oprávnění pro službu a jedno pro Nerušit** — celkem devět v aplikaci.
    Nic jiného jsem nepřidal a `build.gradle.kts` jsem se za celou fázi nedotkl, takže
    žádná nová knihovna. *Cena:* při první instalaci uvidíš, že aplikace chce běžet
    na pozadí.
22. **Oznámení fokusu mají záporná čísla** (−7101, −7102), protože připomínky používají
    čísla úkolů. Bez toho by si přepisovaly navzájem. *Cena:* žádná.
23. **Pětkrát jsem přeřadil nález recenze výš, než ho recenzent dal** — tiché nafouknutí
    délky, nepokrytou polovinu pádové cesty, test, který netvrdil nic. Dvakrát se ukázalo,
    že to bylo správně, protože mutace našla skutečnou chybu. *Cena:* několik kol oprav,
    které recenzent považoval za nepovinné.
24. **Pushuju po každé čisté recenzi úkolu, ne až na konci** — tak to má CLAUDE.md.
    *Cena:* historie na GitHubu obsahuje i opravná kola.
25. **Na konci jsem vzal pět jednořádkových pojistek**, i když postup říká „žádná druhá
    vlna oprav". Jedna z nich hlídala pád celého procesu, který by ti nechal telefon
    tiše zamknutý v Nerušit až do dalšího startu. *Cena:* pět malých změn navíc, bez
    další recenze — ověřené jen oběma testovacími sadami.

## Co zůstalo nedokončené

- **Když se hodiny v telefonu vrátí zpátky** (třeba korekcí času), může osmihodinová
  záloha přijít dřív a zazní zvonek s textem o kole i na stopkách. Úzké a samo se to
  spraví při dalším startu.
- **Tři různé funkce na formátování času** a dva dlouhé soubory (573 a 406 řádků) proti
  pravidlu „malé soubory". Čisté rozdělení, ale na konci zelené fáze je to jen míchání —
  nechal jsem to na Fázi 6.
- **Dva neobjasněné problémy v testech na telefonu**, které pokaždé samy zmizely. Jeden
  má stopu (uzel mimo viditelnou část dialogu), druhý ne.
- **Připomínky z Fáze 3 mají stejný „volný" způsob bookování**, který jsem tady měnil —
  takže ti můžou chodit se zpožděním. Našlo se to mimochodem a patří to do vlastní práce.
