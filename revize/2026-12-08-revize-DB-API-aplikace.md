# Revize konzistence návrhu — DB × API × aplikace (Inhaler)

**Datum:** 8. 12. 2026 · **Revidoval:** Trnka · **Rozsah:** DB schéma (`db/00_schema.sql`, `db/01_migrace.sql`, `db/demo_schema.sql`, testovací data), backend (`backend/main.py`, `demo_db.py`, `smoke_test.py`), pacientská aplikace (`pacient/…`), simulátor (`simulator/…`), README.

Tento projekt se od ostatních liší tím, že odevzdává **funkční implementaci** — proto revize porovnává DB schéma, API, obě Android aplikace a sliby v README místo diagramů. Celkový dojem je výborný: vrstvy si vzájemně odpovídají (hodnocení s fázemi příznaků je konzistentní od tabulky přes endpoint až po obrazovku), API řeší transakce, zámky i idempotenci a smoke test pokrývá i negativní případy. Nálezy jsou proto hlavně **koncepční díry v životním cyklu systému**, které implementace zatím obchází.

---

## Přehled nálezů

| ID | Závažnost | Vrstvy | Nález |
|----|-----------|--------|-------|
| Z1 | zásadní | DB × aplikace | Výměnu inhalátoru schéma vylučuje (`UNIQUE(pacient_id)`), ale aplikace k ní vyzývá |
| Z2 | zásadní | DB × API | Lékařská strana neexistuje — předpisy a pacienti vznikají jen ručně v DB, adherence se nevyhodnocuje |
| S1 | střední | DB × API | Žádná autentizace ani její datový základ (přiznáno pro demo, ale schéma s ní nepočítá vůbec) |
| S2 | střední | API × simulátor | Idempotence přes `id_udalosti_senzoru` existuje a je otestovaná, ale simulátor ji nepoužívá |
| S3 | střední | DB × API × simulátor | Nejasná sémantika `velikost_davky` vs. `pocet_vstriku`; léčivo nemá sílu/koncentraci |
| S4 | střední | DB | Počítadlo dávek má dvě místa pravdy a trigger tiše ořezává na nulu |
| S5 | střední | demo × MySQL | Demo přepisuje seed textovou náhradou — chování dema se liší od MySQL |
| D1–D3 | drobné | viz níže | Dílčí nesrovnalosti |

---

## Zásadní nálezy

### Z1 — Výměnu inhalátoru schéma vylučuje, ale aplikace k ní vyzývá

**Rozpor:** Pacientská aplikace při nízkém stavu hlásí *„Inhalátor je prázdný – vyžádej si nový“* (`MainActivity.kt`, `NIZKY_STAV_DAVEK`). Tabulka `inhalator` má ale `pacient_id … UNIQUE` (1 pacient = nejvýše 1 inhalátor navždy), `pouziti_inhalatoru` se na ni váže s `ON DELETE RESTRICT` a žádný endpoint neumí inhalátor vyměnit ani doplnit počítadlo.

**Proč je to problém:** Nový inhalátor nelze vložit (`UNIQUE` selže), starý nelze smazat (`RESTRICT`), přepsání řádku (nové `vyrobni_cislo`, reset počítadla) by zfalšovalo historii — stará použití by ukazovala na „jiný“ fyzický kus. Nejčastější reálná událost životního cyklu (dojde náplň → nový zásobník/inhalátor) tedy v návrhu DB nemá žádnou legální cestu. Trigger umí jen odečítat; počítadlo je po vyprázdnění navždy na nule.

**Doporučení:** zrušit `UNIQUE(pacient_id)` a přidat `aktivni`/`datum_vyrazeni` (historie zařízení zůstane), endpoint `POST /pacienti/{id}/inhalator` (přiřazení nového) a promyslet, zda „výměna zásobníku“ = nový řádek, nebo reset počítadla se záznamem.

### Z2 — Lékařská strana neexistuje

**Rozpor:** Schéma je navrženo pro lékařský dohled: `lekar` (e-mail, telefon), `predpis.lekar_id`, `predpis_cas`, `pouziti_inhalatoru.predpis_id` (přiřazení k předpisu), `typ_davky` (měřená/odhadovaná/nezjištěná), hodnocení s příznaky. API ale nabízí **jen pacientskou a senzorovou stranu** — není endpoint pro založení/úpravu pacienta, předpisu ani časů podání (vznikají jen v `02_testovaci_data.sql`), a není ani žádný výstup pro lékaře: adherence (užil pacient předepsané dávky?) se z `predpis_id` nikde nevyhodnocuje, hodnocení a příznaky pacientů si lékař nemá kde zobrazit.

**Proč je to problém:** Polovina entit DB je bez rozhraní mrtvá — data do nich kromě seedů nikdy nic nezapíše ani z nich nečte. Přitom právě sledování adherence a příznaků je smyslem chytrého inhalátoru; změna předpisu dnes znamená ruční SQL.

**Doporučení:** alespoň minimální lékařské API (CRUD předpisů s časy, přehled použití vs. plán, přehled hodnocení) — nebo v dokumentaci explicitně vymezit, že lékařská strana je mimo rozsah, a z DB stáhnout, co se nepoužívá.

---

## Střední nálezy

### S1 — Chybí jakýkoli datový základ autentizace

README poctivě přiznává „API běží lokálně bez přihlášení a bez HTTPS“ a aplikace volí pacienta radioknoflíkem. V pořádku pro demo — ale ani **schéma DB** s přihlašováním nijak nepočítá (žádná tabulka účtů, rolí či tokenů, `pacient.email` je jediný náznak). U zdravotních dat by návrh DB měl autentizaci předjímat, i když ji demo neimplementuje. **Doporučení:** doplnit do návrhu (klidně jen do dokumentace schématu) entitu účtu a vazbu pacient/lékař → účet.

### S2 — Simulátor nevyužívá idempotenci, kterou API nabízí

`pouziti_inhalatoru.id_udalosti_senzoru UNIQUE`, API vrací 409 na duplicitu a `smoke_test.py` to testuje (`demo-1`). Simulátor (`sim/Api.kt`) ale `id_udalosti_senzoru` **neposílá** — při timeoutu a opětovném klepnutí vznikne druhý záznam a dvojí odečet počítadla. Reálný inhalátor by navíc ID události potřeboval kvůli off-line dávkám. **Doporučení:** generovat UUID události v simulátoru (jedna řádka) — ochrana, kterou backend už má, začne skutečně fungovat.

### S3 — Sémantika `velikost_davky` je nejasná a dubluje `pocet_vstriku`

Předpis říká „2 vstřik“ (`davka=2, jednotka='vstrik'`), použití ukládá `velikost_davky=2, jednotka='vstrik'` **a zároveň** `pocet_vstriku=2`. Není definováno, co `velikost_davky` znamená (množství účinné látky? počet vstřiků podruhé?) — `lecivo` nemá sílu/koncentraci (jen `ucinna_latka` bez množství), takže dávku v µg z ničeho nejde spočítat. Aplikace pacienta pole vůbec nezobrazuje, simulátor ho nechává vyplnit volně. **Doporučení:** buď `velikost_davky` = množství účinné látky na vstřik (pak přidat sílu do `lecivo` a počítat), nebo pole zrušit a nechat jen `pocet_vstriku`.

### S4 — Počítadlo dávek: dvě místa pravdy a tichý ořez

Stav zásobníku existuje dvakrát: `pocet_davek_zbyva` (udržuje trigger) a součet `pocet_vstriku` z historie. API hlídá přečerpání (409 „neni dost vstriku“), ale trigger při přímém zápisu do DB tiše ořízne `GREATEST(0, …)` — počítadlo se pak rozejde s historií bez jakékoli stopy. **Doporučení:** buď počítadlo počítat (pohled/dotaz ze sumy historie), nebo v triggeru při podtečení vyvolat chybu místo ořezu.

### S5 — Demo upravuje seed textovými náhradami

`demo_db.py` nahrazuje v `02_testovaci_data.sql` konkrétní řetězce dat (`'2026-10-01'` → dnešek, `'2027-04-10'` → `NULL`). Jakmile někdo seed upraví, náhrady tiše přestanou sedět; a předpis 3 je v demu bez konce platnosti, zatímco v MySQL končí 10. 4. 2027 — demo a MySQL se tedy chovají odlišně (`aktivni` filtr). **Doporučení:** generovat testovací data parametricky (jeden zdroj pravdy pro obě DB).

---

## Drobné nálezy

- **D1 — Inhalátor bez léčiva nejde použít:** `lecivo_id` je v `inhalator` NULLable („nepřiřazen“ v simulátoru), ale `POST /pouziti` pak vždy skončí 409 „Lecivo neodpovida naplni inhalatoru“ — zavádějící hláška pro stav, který má vlastní příčinu (nenaplněný inhalátor).
- **D2 — `datum_cas` bez mezí:** API přijme čas použití libovolně v minulosti i budoucnosti (simulátor posílá čas zařízení). Stačí sanity check (např. ne v budoucnosti + tolerance).
- **D3 — Provozní poznámky:** `usesCleartextTraffic="true"` a volitelné přesné budíky jsou pro demo v pořádku a README je popisuje; do dokumentace doplnit, že produkce vyžaduje HTTPS (souvisí s S1).

---

## Co je naopak konzistentní (a stojí za pochvalu)

- **Hodnocení s fázemi příznaků** je konzistentní napříč všemi vrstvami: `hodnoceni_priznak.faze ('pred','po')` ↔ `PUT …/hodnoceni` s `priznaky_pred/po` ↔ dvě sady chipů v aplikaci; skóre 1–5 odpovídá DB CHECKu; upsert přepíše hodnocení bez duplicit.
- **Transakční zápis použití**: `FOR UPDATE` zámek počítadla, kontrola duplicitní události, přiřazení k aktivnímu předpisu a odečet triggerem v jedné transakci — učebnicové.
- **Off-line připomínky**: rozvrh z `predpis_cas` se ukládá do telefonu, plánuje se vždy nejbližší dávka, přežije restart (BootReceiver) a při změně pacienta se správně zahazuje.
- **Smoke test** pokrývá šťastnou cestu i negativní případy (duplicitní událost, cizí léčivo, přečerpání zásobníku) a běží s izolovanou DB.
- **SQLite/MySQL parita** přes tenkou vrstvu (`demo_db.py`, placeholder translace, upsert varianty) — pěkně vyřešené, až na S5.
- README přesně popisuje, co demo umí, a přiznává jeho omezení.

---

## Shrnutí pro tým

Implementačně nejzdařilejší práce, jakou jsem letos viděl — o to víc doporučuji dotáhnout **návrhové** díry: **Z1** (výměna inhalátoru je nevyhnutelná událost a schéma ji dnes zakazuje) a **Z2** (rozhodněte, zda je lékařská strana v rozsahu; teď je půlka schématu bez rozhraní). S2 je oprava na pár řádků s velkým efektem, S3 chce jedno rozhodnutí o sémantice dávky. Zbytek jsou drobnosti. Pochvala za smoke test a konzistenci hodnocení napříč vrstvami.
