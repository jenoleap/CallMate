"""First-call onboarding for the public account gateway."""
import os
import re
import secrets
import time
from urllib.parse import parse_qs

import httpx
from fastapi import APIRouter, HTTPException, Request, WebSocket
from fastapi.responses import Response
from pydantic import BaseModel, Field

router = APIRouter()


def origin():
    value = os.environ.get("CALLMATE_PUBLIC_ORIGIN", "").rstrip("/")
    if not re.fullmatch(r"https://[A-Za-z0-9.-]+(:[0-9]+)?(/public)?", value):
        raise HTTPException(503, "Calling service temporarily unavailable.")
    return value


class CallerNumber(BaseModel):
    number: str = Field(pattern=r"^\+[1-9][0-9]{7,14}$")


@router.post("/account/caller-id")
def start(body: CallerNumber, request: Request):
    import accounts
    import storage as s
    if os.getenv("CALLMATE_SELF_SERVICE") != "1":
        raise HTTPException(404)
    now = int(time.time())
    attempt = secrets.token_urlsafe(24)
    callback = origin() + "/validation/" + attempt
    with accounts.database() as db:
        db.execute("BEGIN IMMEDIATE")
        _, email = accounts.session(db, request)
        if db.execute("SELECT 1 FROM workspaces WHERE verified AND (number=? OR email=?)",
                      (body.number, email)).fetchone():
            raise HTTPException(409, "This number or account already has a verified caller ID.")
        db.execute("DELETE FROM validation_attempts WHERE issued<=?", (now-86400,))
        counts = db.execute("""SELECT count(*), count(CASE WHEN email=? OR number=? THEN 1 END),
            max(CASE WHEN email=? OR number=? THEN issued END) FROM validation_attempts""",
            (email, body.number, email, body.number)).fetchone()
        if counts[0] >= 100 or counts[1] >= 5 or (counts[2] or 0) > now-90:
            raise HTTPException(429, "Please wait before requesting another verification call.")
        db.execute("INSERT INTO validation_attempts VALUES (?,?,?)", (email, body.number, now))
        db.execute("""INSERT INTO workspaces(id,email,number,attempt,issued) VALUES (?,?,?,?,?)
            ON CONFLICT(email) DO UPDATE SET number=excluded.number, attempt=excluded.attempt,
            call_sid=NULL, issued=excluded.issued""", (secrets.token_hex(16),email,body.number,attempt,now))
    try:
        result = httpx.post(f"https://api.twilio.com/2010-04-01/Accounts/{s.SID}/OutgoingCallerIds.json",
                            auth=(s.SID,s.AUTH), timeout=15, data={"PhoneNumber":body.number,
                            "CallDelay":"10","StatusCallback":callback,"StatusCallbackMethod":"POST"})
        result.raise_for_status()
        data = result.json()
        if (data["phone_number"] != body.number or data["account_sid"] != s.SID or
                not re.fullmatch(r"CA[0-9a-fA-F]{32}",data["call_sid"]) or
                not re.fullmatch(r"[0-9]{6}",data["validation_code"])):
            raise ValueError()
    except (httpx.HTTPError, ValueError, KeyError, TypeError):
        raise HTTPException(502, "The provider could not start verification for this number.") from None
    with accounts.database() as db:
        db.execute("UPDATE workspaces SET call_sid=? WHERE attempt=?", (data["call_sid"],attempt))
    return {"code":data["validation_code"]}


def tenant_context(row):
    return {"id":row["id"], "number":row["number"], "origin":origin()}


@router.post("/validation/{attempt}")
async def validation(attempt: str, request: Request):
    import accounts
    import main
    import storage as s
    form = parse_qs((await main.limited_body(request,16384)).decode(),keep_blank_values=True)
    path = "/validation/"+attempt
    if not s.valid_signature(path,form,request.headers.get("x-twilio-signature",""),base=origin()) or form.get("AccountSid") != [s.SID]:
        raise HTTPException(403)
    with accounts.database() as db:
        db.execute("BEGIN IMMEDIATE")
        row = db.execute("SELECT * FROM workspaces WHERE attempt=? AND issued>?",(attempt,time.time()-900)).fetchone()
        if not row:
            return Response(status_code=204)
        if form.get("CallSid") != [row["call_sid"]] or form.get("To") != [row["number"]]:
            raise HTTPException(409)
        if form.get("VerificationStatus") == ["success"] and not db.execute(
                "SELECT 1 FROM workspaces WHERE verified AND number=?", (row["number"],)).fetchone():
            context = s.workspace.set(tenant_context(row))
            try:
                main.setup_storage()
            finally:
                s.workspace.reset(context)
            db.execute("UPDATE workspaces SET verified=1 WHERE id=?",(row["id"],))
        db.execute("UPDATE workspaces SET attempt=NULL WHERE id=?",(row["id"],))
    return Response(status_code=204)


class WorkspaceResponse(Response):
    def __init__(self, row, path, internal=False):
        super().__init__()
        self.tenant = tenant_context(row)
        self.route = path
        self.internal = internal

    async def __call__(self, scope, receive, send):
        import main
        import storage as s
        scope = dict(scope, path=self.route, raw_path=self.route.encode(), root_path="")
        if self.internal:
            headers = [(k,v) for k,v in scope["headers"] if k.lower()!=b"authorization"]
            scope["headers"] = headers + [(b"authorization",("Bearer "+s.TOKEN).encode())]
        token = s.workspace.set(self.tenant)
        try:
            await main.app(scope,receive,send)
        finally:
            s.workspace.reset(token)


async def account_route(path, request, row):
    if row is None or not row["verified"]:
        if path == "status":
            return {"caller_id_required":True, "ready_for_calls":False,
                    "verification_pending":bool(row and row["attempt"] and row["issued"]>time.time()-900)}
        raise HTTPException(409, "Verify your caller ID before placing a call.")
    if path == "jobs" and request.method == "POST" and not os.getenv("CALLMATE_TASK_QUEUE"):
        raise HTTPException(409, "Scheduled calling is unavailable for this account.")
    return WorkspaceResponse(row, "/api/"+path, internal=True)


def callback_workspace(key):
    import accounts
    with accounts.database() as db:
        return db.execute("SELECT * FROM workspaces WHERE id=? AND verified=1",(key,)).fetchone()


@router.post("/t/{key}/scheduled/{job_id}/{due}")
async def scheduled(key: str, job_id: int, due: int):
    import accounts
    row = callback_workspace(key)
    if row is None:
        return {"retired": True}
    accounts.require_enabled_account(row["email"])
    # The inner handler verifies an HMAC bound to this workspace, job and due time.
    return WorkspaceResponse(row, f"/scheduled/{job_id}/{due}")


@router.api_route("/t/{key}/{path:path}",methods=["GET","POST"])
async def provider(key: str, path: str):
    if not re.fullmatch(r"voice(/(status|recording-status|menu/[0-9]+))?|audio/goodbye-si\.wav",path):
        raise HTTPException(404)
    row = callback_workspace(key)
    if row is None:
        raise HTTPException(404)
    return WorkspaceResponse(row,"/"+path)


@router.websocket("/t/{key}/media")
async def media(key: str, ws: WebSocket):
    row = callback_workspace(key)
    if row is None:
        await ws.close(code=4404)
        return
    await WorkspaceResponse(row,"/media")(ws.scope,ws.receive,ws.send)
