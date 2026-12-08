"""Private, single-use Expo launch links. The phone supplies its own retry key."""
import hashlib
import json
import os
import secrets
import sqlite3
import time
from contextlib import closing, contextmanager
from pathlib import Path
from urllib.parse import urlsplit


RUNTIME = Path(__file__).resolve().parents[1] / ".runtime" / "live-expo"


def db():
    conn = sqlite3.connect(os.getenv("CALLMATE_PAIRING_DB") or RUNTIME / "launch.sqlite3", timeout=5)
    conn.execute("CREATE TABLE IF NOT EXISTS links (digest TEXT PRIMARY KEY, issuer TEXT, expires INTEGER, device TEXT)")
    return conn


def fingerprint(value):
    return hashlib.sha256(value.encode()).hexdigest()

@contextmanager
def link_transaction():
    if os.getenv("CALLMATE_STATE_BUCKET"):
        from cloud_state import connect
        with connect("pairing.sqlite.gz") as c:
            c.execute("CREATE TABLE IF NOT EXISTS links (digest TEXT PRIMARY KEY, issuer TEXT, expires INTEGER, device TEXT)")
            yield c
    else:
        with closing(db()) as c, c:
            yield c


def issue(owner_token):
    ticket = secrets.token_urlsafe(32)
    now = int(time.time())
    with link_transaction() as c:
        c.execute("DELETE FROM links WHERE expires<=? OR device IS NULL", (now,))
        c.execute("INSERT INTO links VALUES (?,?,?,NULL)", (fingerprint(ticket), fingerprint(owner_token), now+86400))
    return ticket


def claim(ticket, device, owner_token):
    with link_transaction() as c:
        c.execute("BEGIN IMMEDIATE")
        updated = c.execute("""UPDATE links SET device=? WHERE digest=? AND issuer=? AND expires>?
                               AND (device IS NULL OR device=?)""",
                            (fingerprint(device),fingerprint(ticket),fingerprint(owner_token),int(time.time()),fingerprint(device)))
        if not updated.rowcount:
            from fastapi import HTTPException
            raise HTTPException(403, "This opening link has expired or was used on another phone.")


def write_qr(expo_url, output, claim_origin=None):
    import qrcode
    parsed = urlsplit(expo_url)
    if parsed.scheme != "exp" or not parsed.hostname or parsed.path not in ("","/") or parsed.query or parsed.fragment:
        raise ValueError("Expected an Expo LAN origin")
    data = json.loads((RUNTIME / "connection.private.json").read_text())
    origin_file = RUNTIME.parents[1] / "expo-preview" / "live-origin.json"
    config = json.dumps({"origin": data["server"], "claim": claim_origin or data["server"]})+"\n"
    if not origin_file.exists() or origin_file.read_text() != config:
        origin_file.write_text(config)
    host = urlsplit(data["server"]).netloc
    ticket = issue(data["token"])
    url = expo_url.rstrip("/")+"/--/connect/"+host+"#"+ticket
    qrcode.make(url).save(output)
    return url


if __name__ == "__main__":
    import sys
    # While upgrading a running backend, use its separate enrollment endpoint.
    sidecar = RUNTIME / "enrollment.json"
    origin = None
    if sidecar.exists():
        saved = json.loads(sidecar.read_text())
        current = json.loads((RUNTIME/"connection.private.json").read_text())
        if saved["server"] == current["server"]:
            origin = saved["claim"]
    write_qr(sys.argv[1], sys.argv[2], origin)
