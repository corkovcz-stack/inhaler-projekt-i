
-- =========================================
-- 1. VYTVORENI DATABAZE
-- =========================================

CREATE DATABASE nemocnicni_system
CHARACTER SET utf8mb4
COLLATE utf8mb4_czech_ci;

USE nemocnicni_system;


-- =========================================
-- 2. LEKAR
-- =========================================

CREATE TABLE lekar (
    lekar_id INT AUTO_INCREMENT PRIMARY KEY,
    jmeno VARCHAR(50) NOT NULL,
    prijmeni VARCHAR(50) NOT NULL,
    email VARCHAR(100) NOT NULL UNIQUE,
    telefon VARCHAR(20)
) ENGINE=InnoDB;


-- =========================================
-- 3. PACIENT
-- =========================================

CREATE TABLE pacient (
    pacient_id INT AUTO_INCREMENT PRIMARY KEY,
    lekar_id INT NOT NULL,
    jmeno VARCHAR(50) NOT NULL,
    prijmeni VARCHAR(50) NOT NULL,
    datum_narozeni DATE NOT NULL,
    email VARCHAR(100) UNIQUE,

    FOREIGN KEY (lekar_id)
        REFERENCES lekar(lekar_id)
        ON DELETE RESTRICT
        ON UPDATE CASCADE
) ENGINE=InnoDB;


-- =========================================
-- 4. INHALATOR
-- Jeden pacient = nejvyse jeden inhalator
-- =========================================

CREATE TABLE inhalator (
    inhalator_id INT AUTO_INCREMENT PRIMARY KEY,
    pacient_id INT NOT NULL UNIQUE,
    vyrobni_cislo VARCHAR(50) NOT NULL UNIQUE,
    model VARCHAR(100),
    datum_prirazeni DATE NOT NULL,

    FOREIGN KEY (pacient_id)
        REFERENCES pacient(pacient_id)
        ON DELETE RESTRICT
        ON UPDATE CASCADE
) ENGINE=InnoDB;


-- =========================================
-- 5. LECIVO
-- =========================================

CREATE TABLE lecivo (
    lecivo_id INT AUTO_INCREMENT PRIMARY KEY,
    nazev VARCHAR(100) NOT NULL,
    ucinna_latka VARCHAR(100)
) ENGINE=InnoDB;


-- =========================================
-- 6. PREDPIS
-- =========================================

CREATE TABLE predpis (
    predpis_id INT AUTO_INCREMENT PRIMARY KEY,
    pacient_id INT NOT NULL,
    lekar_id INT NOT NULL,
    lecivo_id INT NOT NULL,
    davka DECIMAL(8,2) NOT NULL,
    jednotka VARCHAR(20) NOT NULL,
    datum_od DATE NOT NULL,
    datum_do DATE,

    FOREIGN KEY (pacient_id)
        REFERENCES pacient(pacient_id),

    FOREIGN KEY (lekar_id)
        REFERENCES lekar(lekar_id),

    FOREIGN KEY (lecivo_id)
        REFERENCES lecivo(lecivo_id),

    CHECK (davka > 0),
    CHECK (datum_do IS NULL OR datum_do >= datum_od)
) ENGINE=InnoDB;


-- =========================================
-- 7. POUZITI INHALATORU
-- Automaticke zaznamy ze senzoru
-- =========================================

CREATE TABLE pouziti_inhalatoru (
    pouziti_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    inhalator_id INT NOT NULL,
    id_udalosti_senzoru VARCHAR(100) UNIQUE,
    datum_cas DATETIME(3) NOT NULL,
    velikost_davky DECIMAL(8,2),
    jednotka VARCHAR(20),
    typ_davky ENUM('merena', 'odhadovana', 'nezjistena')
        NOT NULL DEFAULT 'nezjistena',

    FOREIGN KEY (inhalator_id)
        REFERENCES inhalator(inhalator_id),

    CHECK (velikost_davky IS NULL OR velikost_davky >= 0)
) ENGINE=InnoDB;


-- =========================================
-- 8. PRIZNAK
-- Katalog priznaku
-- =========================================

CREATE TABLE priznak (
    priznak_id INT AUTO_INCREMENT PRIMARY KEY,
    nazev VARCHAR(100) NOT NULL UNIQUE,
    popis VARCHAR(255)
) ENGINE=InnoDB;


-- =========================================
-- 9. HODNOCENI PACIENTA
-- Dobrovolne vyplneni v mobilni aplikaci
-- =========================================

CREATE TABLE hodnoceni (
    hodnoceni_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    pouziti_id BIGINT NOT NULL UNIQUE,
    skore TINYINT,
    poznamka TEXT,
    datum_vyplneni DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,

    FOREIGN KEY (pouziti_id)
        REFERENCES pouziti_inhalatoru(pouziti_id),

    CHECK (skore IS NULL OR skore BETWEEN 1 AND 5)
) ENGINE=InnoDB;


-- =========================================
-- 10. SPOJOVACI TABULKA HODNOCENI A PRIZNAKU
-- =========================================

CREATE TABLE hodnoceni_priznak (
    hodnoceni_id BIGINT NOT NULL,
    priznak_id INT NOT NULL,

    PRIMARY KEY (hodnoceni_id, priznak_id),

    FOREIGN KEY (hodnoceni_id)
        REFERENCES hodnoceni(hodnoceni_id)
        ON DELETE CASCADE,

    FOREIGN KEY (priznak_id)
        REFERENCES priznak(priznak_id)
        ON DELETE RESTRICT
) ENGINE=InnoDB;


-- =========================================
-- 11. INDEXY PRO RYCHLEJSI VYHLEDAVANI
-- =========================================

CREATE INDEX idx_pacient_lekar
ON pacient(lekar_id);

CREATE INDEX idx_pouziti_inhalator_cas
ON pouziti_inhalatoru(inhalator_id, datum_cas);

CREATE INDEX idx_predpis_pacient
ON predpis(pacient_id);
