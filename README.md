# Inhaler (Projekt I)

Projekt tvoří dvě aplikace pro Android: simulátor inhalátoru a pacientská aplikace **Můj inhalátor**. Obě komunikují se stejným rozhraním FastAPI. Po záznamu použití v simulátoru databáze odečte příslušný počet vstřiků. Pacientská aplikace po obnovení načte aktuální stav zásobníku a historii použití.

## Spuštění na Windows

Pro spuštění demonstrace je potřeba Python a Android Studio. Databáze SQLite se vytvoří automaticky, takže MySQL není nutné instalovat.

1. V root složce `inhaler` otevřete PowerShell a spusťte:

   ```powershell
   powershell -NoProfile -File .\Spustit-demo.ps1
   ```

   Při prvním spuštění skript nainstaluje závislosti a vytvoří databázi s testovacími daty. Okno se serverem nechte otevřené. Dostupnost serveru lze ověřit na [`/health`](http://127.0.0.1:8000/health), jednotlivé požadavky si lze vyzkoušet v [dokumentaci API](http://127.0.0.1:8000/docs).

2. V Android Studiu otevřete složky `simulator` a `pacient` jako dva samostatné projekty a spusťte je v emulátoru. V obou aplikacích ponechte adresu `http://10.0.2.2:8000`. Při testování na telefonu připojeném přes ADB spusťte na počítači `adb reverse tcp:8000 tcp:8000` a v aplikacích nastavte `http://127.0.0.1:8000`.
3. V simulátoru načtěte seznam pacientů, vyberte jednoho z nich a zaznamenejte dva vstřiky. V aplikaci **Můj inhalátor** vyberte stejného pacienta a v **Přehledu** klepněte na **Obnovit**. Počet zbývajících vstřiků se sníží o dva. V **Historii** přibude záznam, ke kterému lze přidat hodnocení.

Demonstrační režim je určený pouze pro testovací data. API běží lokálně bez přihlášení a bez HTTPS.

## Připomínky

Pacientská aplikace ukládá časy z předpisů do telefonu a plánuje připomínky i bez připojení k serveru. Po změně předpisu načtete nový rozvrh tlačítkem **Obnovit** v **Přehledu**. Pro zobrazení připomínek musí mít aplikace povolené notifikace. Bez povolení přesných budíků se mohou zobrazit později.

## Integrační test bez emulátoru

Po instalaci závislostí spusťte v root složce:

```powershell
.\.venv\Scripts\python.exe -B backend\smoke_test.py
```

Test ověřuje zápis použití, odečet vstřiků, načtení historie a uložení hodnocení. Spouští vlastní server s dočasnou databází a nemění data v běžném demu.

## Spuštění s MySQL

1. Na MySQL serveru, kde ještě není databáze `nemocnicni_system`, spusťte postupně `db/00_schema.sql`, `db/01_migrace.sql` a `db/02_testovaci_data.sql`.
2. V PowerShellu nastavte proměnnou prostředí `DB_ENGINE` na `mysql`. Připojení k databázi určují `DB_HOST`, `DB_PORT`, `DB_USER` a `DB_PASSWORD`. Pokud používáte jiný název než `nemocnicni_system`, nastavte také `DB_NAME`.
3. Z root složky spusťte server ručně. Pokud už máte nainstalované závislosti, stačí poslední příkaz:

   ```powershell
   python -m venv .venv
   .\.venv\Scripts\python.exe -m pip install -r backend\requirements.txt
   .\.venv\Scripts\python.exe -B -m uvicorn main:app --app-dir backend --host 127.0.0.1 --port 8000
   ```


# API, Propojení a Testing - Ondřej Čori
# Frontend a Logika - Vojta Šmejkal
# Databáze - David Tkáč