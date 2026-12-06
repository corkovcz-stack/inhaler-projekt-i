"""HTTP smoke test of both Android clients' workflow against an isolated demo database."""
import json
import os
import socket
import tempfile
import threading
import time
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

import uvicorn


def run_smoke():
    with tempfile.TemporaryDirectory() as test_dir:
        os.environ["DB_ENGINE"] = "sqlite"
        os.environ["DEMO_DB_PATH"] = str(Path(test_dir) / "smoke.sqlite3")
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            base = f"http://127.0.0.1:{sock.getsockname()[1]}"
            server = uvicorn.Server(uvicorn.Config("main:app", log_level="warning"))
            thread = threading.Thread(target=server.run, kwargs={"sockets": [sock]}, daemon=True)
            thread.start()
            try:
                def api(path, method="GET", body=None, expect=200):
                    req = Request(base + path, method=method,
                                  data=json.dumps(body).encode() if body is not None else None,
                                  headers={"Content-Type": "application/json"})
                    try:
                        with urlopen(req, timeout=3) as resp:
                            status, value = resp.status, json.load(resp)
                    except HTTPError as exc:
                        status, value = exc.code, json.load(exc)
                    assert status == expect, (method, path, status, value)
                    return value

                for _ in range(100):
                    if server.started:
                        break
                    if not thread.is_alive():
                        raise RuntimeError("API did not start")
                    time.sleep(0.05)
                assert server.started
                assert api("/health") == {"status": "ok", "database": "sqlite"}
                patient = api("/pacienti")[0]["pacient_id"]
                prefix = f"/pacienti/{patient}"
                initial = api(prefix + "/inhalator")
                assert api(prefix + "/predpisy")[0]["casy"]
                assert initial["lecivo_id"] in {row["lecivo_id"] for row in api("/lecivo")}
                use = {"pacient_id": patient, "lecivo_id": initial["lecivo_id"],
                       "velikost_davky": 2, "pocet_vstriku": 2, "id_udalosti_senzoru": "demo-1"}
                created = api("/pouziti", "POST", use, 201)
                assert created["predpis_id"]
                assert api(prefix + "/inhalator")["pocet_davek_zbyva"] == initial["pocet_davek_zbyva"] - 2
                log = api(prefix + "/pouziti")
                assert log[0]["pouziti_id"] == created["pouziti_id"]
                assert "T" in log[0]["datum_cas"]
                rating = f"/pouziti/{created['pouziti_id']}/hodnoceni"
                api(rating, expect=404)
                symptom = api("/priznaky")[0]["priznak_id"]
                payload = {"skore": 4, "poznamka": "Demo", "priznaky_pred": [symptom], "priznaky_po": [symptom]}
                api(rating, "PUT", payload)
                api(rating, "PUT", {**payload, "skore": 5, "priznaky_po": []})
                result = api(rating)
                assert result["skore"] == 5 and not result["priznaky_po"]
                assert result["priznaky_pred"][0]["priznak_id"] == symptom
                api("/pouziti", "POST", use, 409)
                api("/pouziti", "POST", {**use, "lecivo_id": 999}, 409)
                api("/pouziti", "POST", {**use, "id_udalosti_senzoru": "demo-2", "pocet_vstriku": 201}, 409)
                assert len(api(prefix + "/pouziti")) == 1
                assert api(prefix + "/inhalator")["pocet_davek_zbyva"] == initial["pocet_davek_zbyva"] - 2
                print("OK: simulator -> API -> database -> patient history and rating")
            finally:
                server.should_exit = True
                thread.join(timeout=10)


if __name__ == "__main__":
    run_smoke()
