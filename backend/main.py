"""REST API pro inhalatorovy system (FastAPI + MySQL)."""
import os
import sqlite3
from contextlib import asynccontextmanager, contextmanager
from datetime import date, datetime, time, timedelta
from decimal import Decimal
from pathlib import Path
from typing import Optional
from zoneinfo import ZoneInfo

import pymysql
from fastapi import Depends, FastAPI, HTTPException, Query
from pydantic import BaseModel, Field
from pymysql.cursors import DictCursor

import demo_db

TZ = ZoneInfo(os.getenv("APP_TZ", "Europe/Prague"))

DB_CONFIG = dict(
    host=os.getenv("DB_HOST", "127.0.0.1"),
    port=int(os.getenv("DB_PORT", "3306")),
    user=os.getenv("DB_USER", "root"),
    password=os.getenv("DB_PASSWORD", ""),
    database=os.getenv("DB_NAME", "nemocnicni_system"),
    charset="utf8mb4",
    cursorclass=DictCursor,
    autocommit=False,
)

DB_ENGINE = os.getenv("DB_ENGINE", "mysql").lower()
if DB_ENGINE not in {"mysql", "sqlite"}:
    raise RuntimeError("DB_ENGINE must be mysql or sqlite")
DEMO_DB_PATH = Path(os.getenv("DEMO_DB_PATH", Path(__file__).with_name("demo.sqlite3")))


@asynccontextmanager
async def lifespan(_app):
    if DB_ENGINE == "sqlite":
        demo_db.initialize(DEMO_DB_PATH, now_local().date())
    yield


app = FastAPI(title="Inhalator API", version="1.1", lifespan=lifespan)


# ---------------------------------------------------------------- helpers
def get_db():
    conn = demo_db.connect(DEMO_DB_PATH) if DB_ENGINE == "sqlite" else pymysql.connect(**DB_CONFIG)
    try:
        yield conn
    finally:
        conn.close()


@contextmanager
def tx(conn):
    try:
        if DB_ENGINE == "sqlite":
            conn.execute("BEGIN IMMEDIATE")
        with conn.cursor() as cur:
            yield cur
        conn.commit()
    except Exception:
        conn.rollback()
        raise


def clean(value):
    """Prevede typy z MySQL na JSON-friendly hodnoty."""
    if isinstance(value, Decimal):
        return float(value)
    if isinstance(value, timedelta):  # TIME sloupec
        total = int(value.total_seconds())
        return f"{total // 3600:02d}:{(total % 3600) // 60:02d}"
    if isinstance(value, (datetime, date, time)):
        return value.isoformat()
    return value


def clean_row(row):
    return {k: clean(v) for k, v in row.items()} if row else row


def clean_rows(rows):
    return [clean_row(r) for r in rows]


def now_local() -> datetime:
    return datetime.now(TZ).replace(tzinfo=None)


# ---------------------------------------------------------------- schemas
class PouzitiIn(BaseModel):
    """Zaznam o pouziti - posila ho simulator (nebo skutecny inhalator)."""

    pacient_id: Optional[int] = None
    inhalator_id: Optional[int] = None
    lecivo_id: int
    velikost_davky: Decimal = Field(ge=0, max_digits=8, decimal_places=2)
    jednotka: str = Field(default="vstrik", min_length=1, max_length=20)
    pocet_vstriku: int = Field(default=1, ge=1, le=2_147_483_647)
    typ_davky: str = Field(default="merena", pattern="^(merena|odhadovana|nezjistena)$")
    datum_cas: Optional[datetime] = None  # kdyz chybi, vezme se cas serveru
    id_udalosti_senzoru: Optional[str] = Field(default=None, min_length=1, max_length=100)


class HodnoceniIn(BaseModel):
    skore: Optional[int] = Field(default=None, ge=1, le=5)
    poznamka: Optional[str] = None
    priznaky_pred: list[int] = []
    priznaky_po: list[int] = []


# ---------------------------------------------------------------- katalogy
@app.get("/health")
def health(db=Depends(get_db)):
    with db.cursor() as cur:
        cur.execute("SELECT COUNT(*) FROM pacient")
    return {"status": "ok", "database": DB_ENGINE}


@app.get("/pacienti")
def seznam_pacientu(db=Depends(get_db)):
    with db.cursor() as cur:
        cur.execute(
            "SELECT pacient_id, jmeno, prijmeni "
            "FROM pacient ORDER BY prijmeni, jmeno"
        )
        return clean_rows(cur.fetchall())


@app.get("/lecivo")
def seznam_leciv(db=Depends(get_db)):
    with db.cursor() as cur:
        cur.execute("SELECT lecivo_id, nazev, ucinna_latka FROM lecivo ORDER BY nazev")
        return clean_rows(cur.fetchall())


@app.get("/priznaky")
def seznam_priznaku(db=Depends(get_db)):
    with db.cursor() as cur:
        cur.execute("SELECT priznak_id, nazev, popis FROM priznak ORDER BY priznak_id")
        return clean_rows(cur.fetchall())


# ---------------------------------------------------------------- pacient
@app.get("/pacienti/{pacient_id}/inhalator")
def inhalator_pacienta(pacient_id: int, db=Depends(get_db)):
    """Stav inhalatoru vcetne poctu zbyvajicich davek."""
    with db.cursor() as cur:
        cur.execute(
            """
            SELECT i.inhalator_id, i.vyrobni_cislo, i.model, i.lecivo_id,
                   l.nazev AS lecivo_nazev,
                   i.pocet_davek_celkem, i.pocet_davek_zbyva,
                   ROUND(100.0 * i.pocet_davek_zbyva / i.pocet_davek_celkem) AS procent_zbyva
            FROM inhalator i
            LEFT JOIN lecivo l ON l.lecivo_id = i.lecivo_id
            WHERE i.pacient_id = %s
            """,
            (pacient_id,),
        )
        row = cur.fetchone()
    if not row:
        raise HTTPException(404, "Pacient nema prirazeny inhalator")
    return clean_row(row)


@app.get("/pacienti/{pacient_id}/predpisy")
def predpisy_pacienta(
    pacient_id: int,
    aktivni: bool = True,
    db=Depends(get_db),
):
    """Predpisy vcetne casu podani - podklad pro upozorneni v aplikaci."""
    sql = """
        SELECT p.predpis_id, p.lecivo_id, l.nazev AS lecivo_nazev,
               p.davka, p.jednotka, p.datum_od, p.datum_do
        FROM predpis p
        JOIN lecivo l ON l.lecivo_id = p.lecivo_id
        WHERE p.pacient_id = %s
    """
    params = [pacient_id]
    if aktivni:
        sql += " AND p.datum_od <= %s AND (p.datum_do IS NULL OR p.datum_do >= %s)"
        today = now_local().date()
        params += [today, today]
    with db.cursor() as cur:
        cur.execute(sql, params)
        predpisy = clean_rows(cur.fetchall())
        for p in predpisy:
            cur.execute(
                "SELECT cas FROM predpis_cas WHERE predpis_id = %s ORDER BY cas",
                (p["predpis_id"],),
            )
            p["casy"] = [str(clean(r["cas"]))[:5] for r in cur.fetchall()]
    return predpisy


@app.get("/pacienti/{pacient_id}/pouziti")
def historie_pouziti(
    pacient_id: int,
    limit: int = Query(50, ge=1, le=500),
    db=Depends(get_db),
):
    with db.cursor() as cur:
        cur.execute(
            """
            SELECT u.pouziti_id, u.datum_cas, u.velikost_davky, u.jednotka,
                   u.pocet_vstriku, u.typ_davky, u.lecivo_id, l.nazev AS lecivo_nazev,
                   h.hodnoceni_id, h.skore, h.poznamka
            FROM pouziti_inhalatoru u
            JOIN inhalator i ON i.inhalator_id = u.inhalator_id
            LEFT JOIN lecivo l ON l.lecivo_id = u.lecivo_id
            LEFT JOIN hodnoceni h ON h.pouziti_id = u.pouziti_id
            WHERE i.pacient_id = %s
            ORDER BY u.datum_cas DESC, u.pouziti_id DESC
            LIMIT %s
            """,
            (pacient_id, limit),
        )
        return clean_rows(cur.fetchall())


# ---------------------------------------------------------------- pouziti
@app.post("/pouziti", status_code=201)
def zapsat_pouziti(data: PouzitiIn, db=Depends(get_db)):
    """Zapise pouziti inhalatoru. Pocitadlo davek odecte DB trigger."""
    if data.inhalator_id is None and data.pacient_id is None:
        raise HTTPException(422, "Zadej pacient_id nebo inhalator_id")

    with tx(db) as cur:
        # Lock this counter until the insert and its trigger have finished.
        lock = " FOR UPDATE" if DB_ENGINE == "mysql" else ""
        if data.inhalator_id is not None:
            cur.execute(
                "SELECT inhalator_id, pacient_id, lecivo_id, pocet_davek_zbyva "
                "FROM inhalator WHERE inhalator_id = %s" + lock,
                (data.inhalator_id,),
            )
        else:
            cur.execute(
                "SELECT inhalator_id, pacient_id, lecivo_id, pocet_davek_zbyva "
                "FROM inhalator WHERE pacient_id = %s" + lock,
                (data.pacient_id,),
            )
        inh = cur.fetchone()
        if not inh:
            raise HTTPException(404, "Inhalator nenalezen")

        if data.pacient_id is not None and data.pacient_id != inh["pacient_id"]:
            raise HTTPException(409, "Inhalator nepatri vybranemu pacientovi")
        if data.lecivo_id != inh["lecivo_id"]:
            raise HTTPException(409, "Lecivo neodpovida naplni inhalatoru")

        if data.id_udalosti_senzoru:
            cur.execute(
                "SELECT pouziti_id FROM pouziti_inhalatoru WHERE id_udalosti_senzoru = %s",
                (data.id_udalosti_senzoru,),
            )
            if cur.fetchone():
                raise HTTPException(409, "Udalost senzoru uz byla zapsana")

        if data.pocet_vstriku > inh["pocet_davek_zbyva"]:
            raise HTTPException(409, "V inhalatoru neni dost vstriku")

        datum_cas = data.datum_cas or now_local()
        if datum_cas.tzinfo is not None:
            datum_cas = datum_cas.astimezone(TZ).replace(tzinfo=None)

        # prirazeni k aktivnimu predpisu (pokud existuje)
        cur.execute(
            """
            SELECT predpis_id FROM predpis
            WHERE pacient_id = %s AND lecivo_id = %s
              AND datum_od <= %s AND (datum_do IS NULL OR datum_do >= %s)
            ORDER BY datum_od DESC LIMIT 1
            """,
            (inh["pacient_id"], data.lecivo_id, datum_cas.date(), datum_cas.date()),
        )
        pred = cur.fetchone()

        cur.execute(
            """
            INSERT INTO pouziti_inhalatoru
                (inhalator_id, lecivo_id, predpis_id, id_udalosti_senzoru, datum_cas,
                 velikost_davky, jednotka, pocet_vstriku, typ_davky)
            VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s)
            """,
            (
                inh["inhalator_id"],
                data.lecivo_id,
                pred["predpis_id"] if pred else None,
                data.id_udalosti_senzoru,
                datum_cas.isoformat(timespec="milliseconds") if DB_ENGINE == "sqlite" else datum_cas,
                float(data.velikost_davky) if DB_ENGINE == "sqlite" else data.velikost_davky,
                data.jednotka,
                data.pocet_vstriku,
                data.typ_davky,
            ),
        )
        pouziti_id = cur.lastrowid

        cur.execute(
            "SELECT pocet_davek_zbyva, pocet_davek_celkem FROM inhalator WHERE inhalator_id = %s",
            (inh["inhalator_id"],),
        )
        stav = cur.fetchone()

    return {
        "pouziti_id": pouziti_id,
        "datum_cas": datum_cas.isoformat(),
        "predpis_id": pred["predpis_id"] if pred else None,
        "pocet_davek_zbyva": stav["pocet_davek_zbyva"],
        "pocet_davek_celkem": stav["pocet_davek_celkem"],
    }


@app.put("/pouziti/{pouziti_id}/hodnoceni")
def ulozit_hodnoceni(pouziti_id: int, data: HodnoceniIn, db=Depends(get_db)):
    """Vytvori nebo prepise hodnoceni: skore, poznamka, priznaky pred a po."""
    with tx(db) as cur:
        cur.execute(
            "SELECT 1 FROM pouziti_inhalatoru WHERE pouziti_id = %s", (pouziti_id,)
        )
        if not cur.fetchone():
            raise HTTPException(404, "Pouziti nenalezeno")

        upsert = (
            "ON CONFLICT(pouziti_id) DO UPDATE SET skore = excluded.skore, poznamka = excluded.poznamka"
            if DB_ENGINE == "sqlite"
            else "ON DUPLICATE KEY UPDATE skore = VALUES(skore), poznamka = VALUES(poznamka)"
        )
        cur.execute(
            "INSERT INTO hodnoceni (pouziti_id, skore, poznamka) VALUES (%s, %s, %s) "
            + upsert + ", datum_vyplneni = CURRENT_TIMESTAMP",
            (pouziti_id, data.skore, data.poznamka),
        )
        cur.execute(
            "SELECT hodnoceni_id FROM hodnoceni WHERE pouziti_id = %s", (pouziti_id,)
        )
        hodnoceni_id = cur.fetchone()["hodnoceni_id"]

        cur.execute("DELETE FROM hodnoceni_priznak WHERE hodnoceni_id = %s", (hodnoceni_id,))
        rows = [(hodnoceni_id, pid, "pred") for pid in set(data.priznaky_pred)]
        rows += [(hodnoceni_id, pid, "po") for pid in set(data.priznaky_po)]
        if rows:
            try:
                cur.executemany(
                    "INSERT INTO hodnoceni_priznak (hodnoceni_id, priznak_id, faze) "
                    "VALUES (%s, %s, %s)",
                    rows,
                )
            except (pymysql.err.IntegrityError, sqlite3.IntegrityError):
                raise HTTPException(422, "Neznamy priznak_id")

    return {"hodnoceni_id": hodnoceni_id}


@app.get("/pouziti/{pouziti_id}/hodnoceni")
def nacist_hodnoceni(pouziti_id: int, db=Depends(get_db)):
    with db.cursor() as cur:
        cur.execute(
            "SELECT hodnoceni_id, skore, poznamka, datum_vyplneni "
            "FROM hodnoceni WHERE pouziti_id = %s",
            (pouziti_id,),
        )
        h = cur.fetchone()
        if not h:
            raise HTTPException(404, "Hodnoceni neexistuje")
        cur.execute(
            """
            SELECT hp.priznak_id, p.nazev, hp.faze
            FROM hodnoceni_priznak hp
            JOIN priznak p ON p.priznak_id = hp.priznak_id
            WHERE hp.hodnoceni_id = %s
            """,
            (h["hodnoceni_id"],),
        )
        pr = cur.fetchall()
    h = clean_row(h)
    h["priznaky_pred"] = [r for r in pr if r["faze"] == "pred"]
    h["priznaky_po"] = [r for r in pr if r["faze"] == "po"]
    return h
