"""SQLite storage for the local demo. The main project still supports MySQL."""
import sqlite3
from pathlib import Path


class DemoCursor(sqlite3.Cursor):
    def execute(self, sql, args=()):
        return super().execute(sql.replace("%s", "?"), args)

    def executemany(self, sql, rows):
        return super().executemany(sql.replace("%s", "?"), rows)

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        self.close()


class DemoConnection(sqlite3.Connection):
    def cursor(self):
        return super().cursor(factory=DemoCursor)


def connect(path):
    conn = sqlite3.connect(path, factory=DemoConnection, check_same_thread=False)
    conn.row_factory = lambda cursor, row: dict(zip((col[0] for col in cursor.description), row))
    conn.execute("PRAGMA foreign_keys = ON")
    return conn


def initialize(path, today):
    path = Path(path)
    conn = connect(path)
    try:
        # Keep initialization atomic and safe if the demo is started twice.
        conn.execute("BEGIN IMMEDIATE")
        if conn.execute("PRAGMA user_version").fetchone()["user_version"] == 0:
            root = Path(__file__).resolve().parent.parent
            schema = (root / "db" / "demo_schema.sql").read_text(encoding="utf-8")
            seed = (root / "db" / "02_testovaci_data.sql").read_text(encoding="utf-8")
            seed = seed.replace("USE nemocnicni_system;", "").replace("'2027-04-10'", "NULL")
            seed = seed.replace("'2026-10-01'", f"'{today.isoformat()}'")
            seed = seed.replace("'2026-10-05'", f"'{today.isoformat()}'")
            seed = seed.replace("'2026-10-10'", f"'{today.isoformat()}'")
            statement = ""
            for line in (schema + "\n" + seed).splitlines(keepends=True):
                statement += line
                if sqlite3.complete_statement(statement):
                    conn.execute(statement)
                    statement = ""
            if statement.strip():
                raise RuntimeError("Incomplete SQL in demo initialization")
            conn.execute("PRAGMA user_version = 1")
        conn.commit()
    finally:
        conn.close()
