-- =========================================
-- MIGRACE 01 - rozsireni schematu (spustit po 00_schema.sql)
-- =========================================
USE nemocnicni_system;


-- 1. INHALATOR: lecivo v zasobniku a pocitadlo davek
ALTER TABLE inhalator
    ADD COLUMN lecivo_id INT NULL AFTER model,
    ADD COLUMN pocet_davek_celkem INT NOT NULL DEFAULT 200 AFTER lecivo_id,
    ADD COLUMN pocet_davek_zbyva INT NOT NULL DEFAULT 200 AFTER pocet_davek_celkem,
    ADD CONSTRAINT fk_inhalator_lecivo
        FOREIGN KEY (lecivo_id) REFERENCES lecivo(lecivo_id),
    ADD CONSTRAINT chk_inhalator_davky
        CHECK (pocet_davek_celkem > 0
               AND pocet_davek_zbyva >= 0
               AND pocet_davek_zbyva <= pocet_davek_celkem);


-- 2. PREDPIS_CAS: rozvrh uzivani (casy podani v ramci dne)
CREATE TABLE predpis_cas (
    predpis_cas_id INT AUTO_INCREMENT PRIMARY KEY,
    predpis_id INT NOT NULL,
    cas TIME NOT NULL,

    UNIQUE KEY uq_predpis_cas (predpis_id, cas),

    FOREIGN KEY (predpis_id)
        REFERENCES predpis(predpis_id)
        ON DELETE CASCADE
) ENGINE=InnoDB;


-- 3. POUZITI_INHALATORU: vazba na lecivo, predpis a pocet vstriku
ALTER TABLE pouziti_inhalatoru
    ADD COLUMN lecivo_id INT NULL AFTER inhalator_id,
    ADD COLUMN predpis_id INT NULL AFTER lecivo_id,
    ADD COLUMN pocet_vstriku INT NOT NULL DEFAULT 1 AFTER jednotka,
    ADD CONSTRAINT fk_pouziti_lecivo
        FOREIGN KEY (lecivo_id) REFERENCES lecivo(lecivo_id),
    ADD CONSTRAINT fk_pouziti_predpis
        FOREIGN KEY (predpis_id) REFERENCES predpis(predpis_id),
    ADD CONSTRAINT chk_pouziti_vstriky CHECK (pocet_vstriku >= 1);


-- 4. HODNOCENI_PRIZNAK: rozlisit priznaky pred a po pouziti
ALTER TABLE hodnoceni_priznak
    ADD INDEX idx_hp_hodnoceni (hodnoceni_id),
    DROP PRIMARY KEY,
    ADD COLUMN faze ENUM('pred', 'po') NOT NULL DEFAULT 'pred',
    ADD PRIMARY KEY (hodnoceni_id, priznak_id, faze);


-- 5. TRIGGER: automaticky odecet davek z inhalatoru
DELIMITER //

CREATE TRIGGER trg_pouziti_odecet_davek
AFTER INSERT ON pouziti_inhalatoru
FOR EACH ROW
BEGIN
    UPDATE inhalator
    SET pocet_davek_zbyva = GREATEST(0, pocet_davek_zbyva - NEW.pocet_vstriku)
    WHERE inhalator_id = NEW.inhalator_id;
END//

DELIMITER ;


-- 6. INDEXY
CREATE INDEX idx_predpis_aktivni ON predpis(pacient_id, datum_od, datum_do);
CREATE INDEX idx_pouziti_predpis ON pouziti_inhalatoru(predpis_id, datum_cas);
