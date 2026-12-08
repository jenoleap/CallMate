"""Public account gateway. Each verified owner receives one dedicated backend."""
from html import escape
import hashlib
import hmac
import os
import re
import secrets
import smtplib
from pathlib import Path
import sqlite3
import ssl
import time
from contextlib import contextmanager
from email.message import EmailMessage
from urllib.parse import urlsplit, urlencode

import httpx
from fastapi import FastAPI, HTTPException, Request
from fastapi.responses import StreamingResponse, FileResponse, HTMLResponse
from pydantic import BaseModel, Field

app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)


@contextmanager
def database():
    if os.getenv("CALLMATE_STATE_BUCKET"):
        from cloud_state import connect
        with connect("accounts.sqlite.gz") as db:
            yield db
        return
    db = sqlite3.connect(os.environ["ACCOUNT_DATABASE"], timeout=10)
    db.row_factory = sqlite3.Row
    try:
        with db:
            yield db
    finally:
        db.close()


@app.on_event("startup")
def initialize():
    if len(os.environ.get("ACCOUNT_SECRET", "")) < 32:
        raise RuntimeError("Set a strong ACCOUNT_SECRET")
    with database() as db:
        db.executescript("""
            CREATE TABLE IF NOT EXISTS owners(email TEXT PRIMARY KEY);
            CREATE TABLE IF NOT EXISTS instances(origin TEXT PRIMARY KEY, token TEXT NOT NULL UNIQUE, email TEXT UNIQUE);
            CREATE TABLE IF NOT EXISTS challenges(email TEXT PRIMARY KEY, digest TEXT, issued INTEGER, attempts INTEGER);
            CREATE TABLE IF NOT EXISTS google_users(subject TEXT PRIMARY KEY, email TEXT UNIQUE NOT NULL);
            CREATE TABLE IF NOT EXISTS google_links(proof TEXT PRIMARY KEY, subject TEXT NOT NULL, email TEXT NOT NULL, expires INTEGER NOT NULL);
            CREATE TABLE IF NOT EXISTS sessions(digest TEXT PRIMARY KEY, email TEXT NOT NULL, expires INTEGER);
            CREATE TABLE IF NOT EXISTS deletions(ticket TEXT PRIMARY KEY, origin TEXT, requested INTEGER);
            CREATE TABLE IF NOT EXISTS workspaces(id TEXT PRIMARY KEY, email TEXT NOT NULL UNIQUE,
                number TEXT NOT NULL, attempt TEXT UNIQUE, call_sid TEXT, verified INTEGER DEFAULT 0, issued INTEGER NOT NULL);
            CREATE UNIQUE INDEX IF NOT EXISTS verified_number ON workspaces(number) WHERE verified=1;
            CREATE TABLE IF NOT EXISTS validation_attempts(email TEXT, number TEXT, issued INTEGER);
            CREATE TABLE IF NOT EXISTS requests(client TEXT, issued INTEGER);
            CREATE INDEX IF NOT EXISTS requests_time ON requests(issued);
        """)


def require_enabled_account(email):
    owner = os.getenv("CALLMATE_PRIVATE_ACCOUNT", "").strip().lower()
    if owner and email != owner:
        raise HTTPException(403, "This Call Mate service is private.")


def digest(value):
    return hmac.new(os.environ["ACCOUNT_SECRET"].encode(), value.encode(), hashlib.sha256).hexdigest()


class Address(BaseModel):
    email: str = Field(max_length=254)

    def normalized(self):
        email = self.email.strip().lower()
        if not re.fullmatch(r"[^\s@<>\x00-\x1f]+@[^\s@<>\x00-\x1f]+\.[^\s@<>\x00-\x1f]+", email):
            raise HTTPException(400, "Enter a valid email address.")
        return email


class Verification(Address):
    code: str = Field(pattern=r"^[0-9]{8}$")
    link_proof: str = Field(default="", max_length=128)


def deliver(email, code):
    message = EmailMessage()
    message["From"] = os.environ["SMTP_FROM"]
    message["To"] = email
    message["Subject"] = "Your Call Mate sign-in code"
    message.set_content(f"Your Call Mate code is {code}. It expires in 10 minutes.")
    with smtplib.SMTP_SSL(os.environ["SMTP_HOST"], int(os.getenv("SMTP_PORT", "465")),
                          timeout=10, context=ssl.create_default_context()) as smtp:
        smtp.login(os.environ["SMTP_USER"], os.environ["SMTP_PASSWORD"])
        smtp.send_message(message)


@app.post("/account/code")
def request_code(body: Address, request: Request):
    email = body.normalized()
    require_enabled_account(email)
    now = int(time.time())
    code = f"{secrets.randbelow(100000000):08d}"
    client_address = request.headers.get("x-callmate-client", request.client.host) if os.getenv("TRUST_ACCOUNT_PROXY") == "1" else request.client.host
    client = digest(client_address)
    fingerprint = digest(email + ":" + code)
    with database() as db:
        db.execute("BEGIN IMMEDIATE")
        db.execute("DELETE FROM requests WHERE issued<=?", (now-3600,))
        db.execute("DELETE FROM challenges WHERE issued<=?", (now-600,))
        recent = db.execute("SELECT 1 FROM challenges WHERE email=? AND issued>?", (email, now-60)).fetchone()
        counts = db.execute("SELECT count(*), count(CASE WHEN client=? THEN 1 END) FROM requests", (client,)).fetchone()
        if recent or counts[0] >= 500 or counts[1] >= 20:
            raise HTTPException(429, "Please wait before requesting another code.")
        db.execute("INSERT INTO requests VALUES (?,?)", (client, now))
        db.execute("INSERT OR REPLACE INTO challenges VALUES (?,?,?,0)", (email, fingerprint, now))
    try:
        deliver(email, code)
    except (OSError, smtplib.SMTPException, KeyError, ValueError):
        with database() as db:
            db.execute("DELETE FROM challenges WHERE email=? AND digest=?", (email, fingerprint))
        raise HTTPException(503, "Email delivery is unavailable. Try again later.") from None
    return {"sent": True}


def issue_session(db, email, now):
    require_enabled_account(email)
    token = secrets.token_urlsafe(40)
    db.execute("INSERT OR IGNORE INTO owners VALUES (?)", (email,))
    db.execute("DELETE FROM sessions WHERE expires<=?", (now,))
    db.execute("INSERT INTO sessions VALUES (?,?,?)", (digest(token), email, now+30*86400))
    return {"token": token, "email": email}


@app.post("/account/verify")
def verify(body: Verification):
    email = body.normalized()
    require_enabled_account(email)
    now = int(time.time())
    with database() as db:
        db.execute("BEGIN IMMEDIATE")
        row = db.execute("SELECT * FROM challenges WHERE email=?", (email,)).fetchone()
        valid = row and row["issued"] > now-600 and row["attempts"] < 5 and hmac.compare_digest(row["digest"], digest(email + ":" + body.code))
        if valid:
            db.execute("DELETE FROM challenges WHERE email=?", (email,))
            if body.link_proof:
                link = db.execute("SELECT subject FROM google_links WHERE proof=? AND email=? AND expires>?",
                                  (digest(body.link_proof), email, now)).fetchone()
                if not link:
                    raise HTTPException(401, "Google sign-in expired. Start again.")
                link_google(db, link["subject"], email)
                db.execute("DELETE FROM google_links WHERE proof=?", (digest(body.link_proof),))
            result = issue_session(db, email, now)
        elif row:
            db.execute("UPDATE challenges SET attempts=attempts+1 WHERE email=?", (email,))
    if not valid:
        raise HTTPException(401, "Code invalid or expired.")
    return result


def session(db, request):
    header = request.headers.get("authorization", "")
    if header.startswith("Bearer "):
        key = digest(header[7:])
        row = db.execute("SELECT email FROM sessions WHERE digest=? AND expires>?", (key, int(time.time()))).fetchone()
        if row:
            require_enabled_account(row["email"])
            return key, row["email"]
    raise HTTPException(401, "Sign in again to continue.")


@app.post("/account/logout")
def logout(request: Request):
    with database() as db:
        key, _ = session(db, request)
        db.execute("DELETE FROM sessions WHERE digest=?", (key,))
    return {"signed_out": True}


@app.post("/account/delete")
def delete_account(request: Request):
    ticket = secrets.token_hex(16)
    with database() as db:
        db.execute("BEGIN IMMEDIATE")
        _, email = session(db, request)
        instance = db.execute("SELECT origin FROM instances WHERE email=?", (email,)).fetchone()
        if instance:
            db.execute("INSERT INTO deletions VALUES (?,?,?)", (ticket, instance["origin"], int(time.time())))
            db.execute("UPDATE instances SET email=? WHERE email=?", ("retired:"+ticket, email))
        db.execute("DELETE FROM validation_attempts WHERE email=?", (email,))
        db.execute("DELETE FROM challenges WHERE email=?", (email,))
        db.execute("DELETE FROM sessions WHERE email=?", (email,))
        db.execute("DELETE FROM google_users WHERE email=?", (email,))
        db.execute("DELETE FROM google_links WHERE email=?", (email,))
        workspace = db.execute("SELECT id FROM workspaces WHERE email=?", (email,)).fetchone()
        if workspace:
            db.execute("INSERT INTO deletions VALUES (?,?,?)", (ticket, "workspace:"+workspace["id"], int(time.time())))
            db.execute("DELETE FROM workspaces WHERE email=?", (email,))
        db.execute("DELETE FROM owners WHERE email=?", (email,))
    return {"deleted": True}


@app.api_route("/api/{path:path}", methods=["GET", "POST"])
async def route(path: str, request: Request):
    if not re.fullmatch(r"(status|live(/CA[0-9a-fA-F]{32}/(audio|notes|state|end))?|assistant|voice(/(enroll|enable|preview|delete))?|calls|jobs(/[0-9]+/cancel)?|messages(/[a-zA-Z0-9]+(/(recording|delete|note))?)?)", path):
        raise HTTPException(404)
    with database() as db:
        db.execute("BEGIN IMMEDIATE")
        _, email = session(db, request)
        instance = db.execute("SELECT * FROM instances WHERE email=?", (email,)).fetchone()
        public = os.getenv("CALLMATE_SELF_SERVICE") == "1" and instance is None
        if public:
            tenant = db.execute("SELECT * FROM workspaces WHERE email=?", (email,)).fetchone()
        if instance is None and not public:
            db.execute("UPDATE instances SET email=? WHERE origin=(SELECT origin FROM instances WHERE email IS NULL ORDER BY origin LIMIT 1)", (email,))
            instance = db.execute("SELECT * FROM instances WHERE email=?", (email,)).fetchone()
    if public:
        from onboarding import account_route
        return await account_route(path, request, tenant)
    if instance is None:
        if path == "status":
            return {"activation_pending": True, "ready_for_calls": False, "readiness_message": "Your account is ready. Your assistant number is awaiting activation."}
        raise HTTPException(409, "Your assistant number is awaiting activation.")
    body = bytearray()
    async for chunk in request.stream():
        body.extend(chunk)
        if len(body) > 9_000_000:
            raise HTTPException(413)
    client = httpx.AsyncClient(timeout=110, trust_env=False)
    try:
        upstream = await client.send(client.build_request(request.method, instance["origin"]+"/api/"+path,
                    headers={"Authorization": "Bearer "+instance["token"], "Content-Type": "application/json"},
                    content=bytes(body)), stream=True)
    except httpx.HTTPError:
        await client.aclose()
        raise HTTPException(503, "Assistant temporarily unavailable.") from None

    async def stream():
        try:
            async for chunk in upstream.aiter_bytes():
                yield chunk
        finally:
            await upstream.aclose()
            await client.aclose()
    return StreamingResponse(stream(), status_code=upstream.status_code,
                             media_type=upstream.headers.get("content-type"), headers={"Cache-Control": "no-store"})


@app.get("/account-deletion")
def deletion_page():
    return FileResponse(Path(__file__).with_name("account-deletion.html"), headers={
        "Content-Security-Policy": "default-src 'self'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'",
        "Referrer-Policy": "no-referrer",
    })


@app.get("/account-deletion.js")
def deletion_script():
    return FileResponse(Path(__file__).with_name("account-deletion.js"), media_type="text/javascript")



@app.get("/privacy", response_class=HTMLResponse)
def privacy():
    values = [os.getenv(key, "").strip() for key in ("PUBLISHER_NAME", "PRIVACY_CONTACT", "RETENTION_NOTICE")]
    if not all(values):
        raise HTTPException(503, "Publisher privacy information is awaiting configuration.")
    publisher, contact, retention = map(escape, values)
    return f"""<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Call Mate privacy policy</title>
<style>body{{max-width:42rem;margin:3rem auto;padding:0 1rem;font:1rem/1.6 system-ui;color:#193634}}</style>
<h1>Call Mate privacy policy</h1><p>{publisher} operates Call Mate.</p>
<h2>Your account and calls</h2><p>We use your email address to verify access. Our email provider delivers your sign-in codes. If you choose Google sign-in, Google shares your account identifier and email address with Call Mate to verify and link your account.
We process phone numbers, call instructions, schedules, assistant preferences, messages and transcripts to run your assistant.
The app stores its access token encrypted on your device.</p>
<h2>Voice and recordings</h2><p>Twilio connects calls and handles call recordings. Google processes conversation audio and text
for assistant responses and summaries. If you enroll a custom voice, Google receives your reference audio and spoken consent
to create the voice profile. You can remove the profile in Voice settings.</p>
<h2>Retention and deletion</h2><p>{retention}</p>
<p>Use Settings in the app or the <a href="account-deletion">account deletion page</a> to delete your account
and request removal of associated data.</p><h2>Contact</h2><p>{contact}</p></html>"""


if __name__ == "__main__":
    import getpass
    initialize()
    origin = input("Dedicated assistant HTTPS origin: ").strip().rstrip("/")
    parsed = urlsplit(origin)
    token = getpass.getpass("Dedicated assistant access token: ")
    if parsed.scheme != "https" or not parsed.hostname or parsed.username or parsed.password or parsed.path or parsed.query or parsed.fragment or len(token)<32:
        raise SystemExit("Invalid origin or token")
    with database() as db:
        db.execute("INSERT INTO instances(origin,token) VALUES (?,?)", (origin, token))



class GoogleStart(BaseModel):
    challenge: str = Field(pattern=r"^[A-Za-z0-9_-]{43}$")
    state: str = Field(pattern=r"^[A-Za-z0-9_-]{43}$")


class GoogleExchange(BaseModel):
    code: str = Field(min_length=1, max_length=2048)
    verifier: str = Field(pattern=r"^[A-Za-z0-9_-]{43}$")


def google_config():
    client = os.getenv("GOOGLE_OAUTH_CLIENT_ID")
    secret = os.getenv("GOOGLE_OAUTH_CLIENT_SECRET")
    origin = os.getenv("CALLMATE_PUBLIC_ORIGIN", "").rstrip("/")
    if not (client and secret and re.fullmatch(r"https://[A-Za-z0-9.-]+(:[0-9]+)?(/public)?", origin)):
        raise HTTPException(503, "Google sign-in is unavailable. Continue with email.")
    return client, secret, origin + "/account/google/callback"


@app.post("/account/google/start")
def google_start(body: GoogleStart):
    client, _, callback = google_config()
    query = urlencode(dict(client_id=client, redirect_uri=callback, response_type="code",
                           scope="openid email", state=body.state, code_challenge=body.challenge,
                           code_challenge_method="S256", prompt="select_account"))
    return {"url": "https://accounts.google.com/o/oauth2/v2/auth?" + query}


@app.get("/account/google/callback", response_class=HTMLResponse)
def google_callback(state: str = "", code: str = "", error: str = ""):
    if not re.fullmatch(r"[A-Za-z0-9_-]{43}", state) or len(code)>2048:
        raise HTTPException(400, "Start sign-in again in Call Mate.")
    params = {"state": state}
    if error or not code:
        params["error"] = "cancelled"
    else:
        params["code"] = code
    href = escape("lk.callmate.community://google/return?" + urlencode(params), quote=True)
    return HTMLResponse(f"""<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1"><title>Return to Call Mate</title>
<main><h1>Return to Call Mate</h1><p>Open the app to finish signing in.</p>
<a href="{href}">Open Call Mate</a></main></html>""", headers={"Cache-Control": "no-store",
        "Referrer-Policy": "no-referrer", "Content-Security-Policy": "default-src 'none'; frame-ancestors 'none'; base-uri 'none'"})


def google_identity(body):
    client, secret, redirect = google_config()
    try:
        with httpx.Client(timeout=12) as http:
            response = http.post("https://oauth2.googleapis.com/token", data={
                "client_id": client, "client_secret": secret, "redirect_uri": redirect, "code": body.code,
                "code_verifier": body.verifier, "grant_type": "authorization_code"})
            if response.status_code == 400:
                raise HTTPException(401, "Google sign-in expired. Try again.")
            response.raise_for_status()
            access_token = response.json()["access_token"]
            profile = http.get("https://openidconnect.googleapis.com/v1/userinfo",
                               headers={"Authorization": "Bearer "+access_token})
            profile.raise_for_status()
            return profile.json()
    except (httpx.HTTPError, KeyError, ValueError):
        raise HTTPException(503, "Google is unavailable. Try again or continue with email.") from None


def link_google(db, subject, email):
    db.execute("INSERT OR IGNORE INTO google_users VALUES (?,?)", (subject, email))
    if not db.execute("SELECT 1 FROM google_users WHERE subject=? AND email=?", (subject, email)).fetchone():
        raise HTTPException(409, "This email is linked to another Google identity. Continue with email.")


@app.post("/account/google/exchange")
def google_exchange(body: GoogleExchange, request: Request):
    profile = google_identity(body)
    subject = profile.get("sub")
    if not isinstance(subject, str) or not subject or profile.get("email_verified") is not True:
        raise HTTPException(401, "A verified Google email is required.")
    email = Address(email=profile["email"]).normalized()
    require_enabled_account(email)
    now = int(time.time())
    with database() as db:
        db.execute("BEGIN IMMEDIATE")
        linked = db.execute("SELECT email FROM google_users WHERE subject=?", (subject,)).fetchone()
        if linked and linked["email"] != email:
            raise HTTPException(409, "Your Google email has changed. Continue with your original email.")
        if linked or email.endswith("@gmail.com") or profile.get("hd"):
            link_google(db, subject, email)
            return issue_session(db, email, now)
    # For a third-party mailbox, establish current ownership before linking it.
    request_code(Address(email=email), request)
    proof = secrets.token_urlsafe(32)
    with database() as db:
        db.execute("DELETE FROM google_links WHERE expires<=?", (now,))
        db.execute("INSERT INTO google_links VALUES (?,?,?,?)", (digest(proof), subject, email, now+600))
    return {"email": email, "link_proof": proof}

from onboarding import router as onboarding_router
app.include_router(onboarding_router)
