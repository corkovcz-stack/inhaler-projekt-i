CREATE TABLE lekar (
    lekar_id INTEGER PRIMARY KEY, jmeno TEXT NOT NULL, prijmeni TEXT NOT NULL,
    email TEXT NOT NULL UNIQUE, telefon TEXT
);
CREATE TABLE pacient (
    pacient_id INTEGER PRIMARY KEY, lekar_id INTEGER NOT NULL REFERENCES lekar,
    jmeno TEXT NOT NULL, prijmeni TEXT NOT NULL, datum_narozeni TEXT NOT NULL, email TEXT UNIQUE
);
CREATE TABLE lecivo (
    lecivo_id INTEGER PRIMARY KEY, nazev TEXT NOT NULL, ucinna_latka TEXT
);
CREATE TABLE inhalator (
    inhalator_id INTEGER PRIMARY KEY, pacient_id INTEGER NOT NULL UNIQUE REFERENCES pacient,
    vyrobni_cislo TEXT NOT NULL UNIQUE, model TEXT, lecivo_id INTEGER REFERENCES lecivo,
    pocet_davek_celkem INTEGER NOT NULL DEFAULT 200 CHECK (pocet_davek_celkem > 0),
    pocet_davek_zbyva INTEGER NOT NULL DEFAULT 200 CHECK (pocet_davek_zbyva BETWEEN 0 AND pocet_davek_celkem),
    datum_prirazeni TEXT NOT NULL
);
CREATE TABLE predpis (
    predpis_id INTEGER PRIMARY KEY, pacient_id INTEGER NOT NULL REFERENCES pacient,
    lekar_id INTEGER NOT NULL REFERENCES lekar, lecivo_id INTEGER NOT NULL REFERENCES lecivo,
    davka REAL NOT NULL CHECK (davka > 0), jednotka TEXT NOT NULL,
    datum_od TEXT NOT NULL, datum_do TEXT CHECK (datum_do IS NULL OR datum_do >= datum_od)
);
CREATE TABLE predpis_cas (
    predpis_cas_id INTEGER PRIMARY KEY, predpis_id INTEGER NOT NULL REFERENCES predpis ON DELETE CASCADE,
    cas TEXT NOT NULL, UNIQUE (predpis_id, cas)
);
CREATE TABLE pouziti_inhalatoru (
    pouziti_id INTEGER PRIMARY KEY, inhalator_id INTEGER NOT NULL REFERENCES inhalator,
    lecivo_id INTEGER REFERENCES lecivo, predpis_id INTEGER REFERENCES predpis,
    id_udalosti_senzoru TEXT UNIQUE, datum_cas TEXT NOT NULL,
    velikost_davky REAL CHECK (velikost_davky IS NULL OR velikost_davky >= 0),
    jednotka TEXT, pocet_vstriku INTEGER NOT NULL DEFAULT 1 CHECK (pocet_vstriku >= 1),
    typ_davky TEXT NOT NULL DEFAULT 'nezjistena' CHECK (typ_davky IN ('merena','odhadovana','nezjistena'))
);
CREATE TABLE priznak (
    priznak_id INTEGER PRIMARY KEY, nazev TEXT NOT NULL UNIQUE, popis TEXT
);
CREATE TABLE hodnoceni (
    hodnoceni_id INTEGER PRIMARY KEY, pouziti_id INTEGER NOT NULL UNIQUE REFERENCES pouziti_inhalatoru,
    skore INTEGER CHECK (skore BETWEEN 1 AND 5), poznamka TEXT,
    datum_vyplneni TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE hodnoceni_priznak (
    hodnoceni_id INTEGER NOT NULL REFERENCES hodnoceni ON DELETE CASCADE,
    priznak_id INTEGER NOT NULL REFERENCES priznak,
    faze TEXT NOT NULL CHECK (faze IN ('pred','po')),
    PRIMARY KEY (hodnoceni_id, priznak_id, faze)
);
CREATE INDEX idx_pouziti_inhalator_cas ON pouziti_inhalatoru(inhalator_id, datum_cas);
CREATE INDEX idx_predpis_aktivni ON predpis(pacient_id, datum_od, datum_do);
CREATE TRIGGER trg_pouziti_odecet_davek AFTER INSERT ON pouziti_inhalatoru
BEGIN
    UPDATE inhalator SET pocet_davek_zbyva = MAX(0, pocet_davek_zbyva - NEW.pocet_vstriku)
    WHERE inhalator_id = NEW.inhalator_id;
END;
