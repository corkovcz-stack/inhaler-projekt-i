-- =========================================
-- TESTOVACI DATA
-- =========================================
USE nemocnicni_system;

INSERT INTO lekar (jmeno, prijmeni, email, telefon) VALUES
    ('Jana', 'Novakova', 'jana.novakova@nemocnice.test', '+420600111222'),
    ('Petr', 'Svoboda', 'petr.svoboda@nemocnice.test', '+420600333444');

INSERT INTO lecivo (nazev, ucinna_latka) VALUES
    ('Ventolin', 'salbutamol'),
    ('Seretide', 'salmeterol + flutikason'),
    ('Symbicort', 'budesonid + formoterol');

INSERT INTO pacient (lekar_id, jmeno, prijmeni, datum_narozeni, email) VALUES
    (1, 'Martin', 'Dvorak', '1985-03-14', 'martin.dvorak@test.cz'),
    (1, 'Eva', 'Kralova', '1992-07-02', 'eva.kralova@test.cz'),
    (2, 'Tomas', 'Prochazka', '1978-11-23', 'tomas.prochazka@test.cz');

INSERT INTO inhalator (pacient_id, vyrobni_cislo, model, lecivo_id, pocet_davek_celkem, pocet_davek_zbyva, datum_prirazeni) VALUES
    (1, 'INH-0001', 'SmartInhaler X1', 1, 200, 200, '2026-10-01'),
    (2, 'INH-0002', 'SmartInhaler X1', 2, 120, 120, '2026-10-05'),
    (3, 'INH-0003', 'SmartInhaler X2', 3, 160, 160, '2026-10-10');

INSERT INTO predpis (pacient_id, lekar_id, lecivo_id, davka, jednotka, datum_od, datum_do) VALUES
    (1, 1, 1, 2, 'vstrik', '2026-10-01', NULL),
    (2, 1, 2, 1, 'vstrik', '2026-10-05', NULL),
    (3, 2, 3, 2, 'vstrik', '2026-10-10', '2027-04-10');

INSERT INTO predpis_cas (predpis_id, cas) VALUES
    (1, '08:00:00'), (1, '20:00:00'),
    (2, '07:30:00'), (2, '19:30:00'),
    (3, '08:00:00'), (3, '12:00:00'), (3, '20:00:00');

INSERT INTO priznak (nazev, popis) VALUES
    ('Kasel', 'Suchy nebo produktivni kasel'),
    ('Dusnost', 'Pocit nedostatku vzduchu'),
    ('Piskoty', 'Piskani pri vydechu'),
    ('Tlak na hrudi', 'Pocit sevreni nebo tlaku na hrudi'),
    ('Unava', 'Neobvykla unava'),
    ('Bez potizi', 'Zadne priznaky');
