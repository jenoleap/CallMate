"""Loopback-only key entry page. This port is never sent through the public tunnel."""
import asyncio, html, json, os, secrets, threading
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from http.cookies import SimpleCookie
from pathlib import Path
from urllib.parse import parse_qs
from dotenv import set_key
import httpx
import readiness
import storage as s

NONCE=secrets.token_urlsafe(32)
PORT=8766
HOSTS={f'127.0.0.1:{PORT}',f'localhost:{PORT}'}

def page(message=''):
    return f'''<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>CallMate · Finish setup</title>
    <style>body{{margin:0;background:#f6f8f7;color:#1c3433;font:16px system-ui}}main{{max-width:520px;margin:8vh auto;padding:28px}}.brand{{font-size:24px;font-weight:650;color:#176d62}}h1{{font-size:36px;letter-spacing:-1.5px}}p{{line-height:1.6;color:#71827e}}section{{background:white;border-radius:24px;padding:26px;margin:22px 0}}label{{display:block;margin:20px 0 8px}}input{{box-sizing:border-box;width:100%;font:inherit;padding:15px;border:1px solid #dce6e0;border-radius:14px}}button,a.button{{display:block;text-align:center;text-decoration:none;width:100%;box-sizing:border-box;background:#176d62;color:white;border:0;padding:16px;font:600 16px system-ui;border-radius:15px;margin-top:16px;cursor:pointer}}.note{{padding:14px;background:#e1f1e8;border-radius:14px;color:#176d62}}</style>
    <main><div class="brand">callmate</div><h1>One key. Then you're ready.</h1><p>Your Twilio trial number is connected. Add your Gemini key here on this PC. It stays on your server.</p>
    {('<p class="note">'+html.escape(message)+'</p>') if message else ''}
    <section><form method="post" action="/gemini"><label for="key">Gemini API key</label><input id="key" type="password" name="key" autocomplete="off" required placeholder="Paste your Gemini API key"><button>Validate &amp; save key</button></form><p>This checks access to Gemini 3.8 Live. No call is placed.</p></section>
    <section><h2>Connect your Android app</h2><p>Download your private connection file, move it to your phone, then open CallMate → Settings → Import connection file.</p><a class="button" href="/connection.json">Download connection file</a><p>Keep this file private. It gives access to your assistant.</p></section>
    <p>Trial number: {html.escape(s.PHONE)}<br>Keep this PC and the CallMate launcher running while testing. The temporary address changes on restart.</p></main>'''.encode()

class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args):pass
    def send(self,body,code=200,kind='text/html'):
        self.send_response(code);self.send_header('Content-Type',kind+'; charset=utf-8');self.send_header('Content-Length',str(len(body)));self.send_header('Cache-Control','no-store');self.send_header('X-Content-Type-Options','nosniff');self.send_header('Referrer-Policy','same-origin')
        self.send_header('Content-Security-Policy',"default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'")
        if self.permitted() and code!=403:
            # An HttpOnly cookie is not rewritten by HTML sanitizers or visible to page scripts.
            self.send_header('Set-Cookie',f'callmate_setup_session={NONCE}; HttpOnly; SameSite=Strict; Path=/; Max-Age=3600')
        self.end_headers();self.wfile.write(body)
    def permitted(self):return self.client_address[0]=='127.0.0.1' and self.headers.get('Host') in HOSTS
    def blocked(self,reason):
        # Only routing metadata, never cookies, request bodies or keys.
        print('LocalSetup blocked: '+reason+'; origin='+str(self.headers.get('Origin'))+'; fetch-site='+str(self.headers.get('Sec-Fetch-Site')),flush=True)
        self.send(page('This browser could not verify the local setup request. Refresh this page, or open http://127.0.0.1:8766 in Chrome and try again.'),403)
    def do_GET(self):
        if not self.permitted():return self.send(b'Forbidden',403)
        if self.path=='/connection.json':return self.send(json.dumps({'server':s.PUBLIC,'token':s.TOKEN}).encode(),kind='application/json')
        self.send(page())
    def do_POST(self):
        if not self.permitted() or self.path!='/gemini':return self.blocked('local-host-or-path')
        try:size=int(self.headers.get('Content-Length','0'))
        except ValueError:return self.send(b'Bad request',400)
        if not 0<size<4096:return self.send(b'Bad request',400)
        # Consume the bounded form before returning an expired-session response;
        # unread POST bytes can cause a Windows TCP reset instead of the HTML reply.
        form=parse_qs(self.rfile.read(size).decode())
        if self.headers.get('Origin') not in {f'http://{host}' for host in HOSTS}:return self.blocked('origin')
        if self.headers.get('Sec-Fetch-Site')=='cross-site':return self.blocked('cross-site')
        cookie=SimpleCookie()
        try:cookie.load(self.headers.get('Cookie',''))
        except Exception:return self.send(page('Your setup session expired. This page is refreshed; paste your key and save again.'),409)
        session=cookie.get('callmate_setup_session')
        if session is None or not secrets.compare_digest(session.value,NONCE):
            return self.send(page('Your setup session expired. This page is refreshed; paste your key and save again.'),409)
        key=form.get('key',[''])[0].strip()
        if not 20<=len(key)<=1024:
            return self.send(page('Please paste the complete Gemini API key, then save again.'),400)
        try:
            if not validate_key(key):return self.send(page('That key could not access Gemini 3.8 Live. Check the key, project access and billing.'),400)
            path=Path(os.environ['CALLMATE_ENV_FILE'])
            set_key(str(path),'GEMINI_API_KEY',key)
            s.AI_KEY=key
            readiness.invalidate()
            self.send(page('Gemini key verified and saved. Your assistant is ready for its first test.'))
        except Exception:self.send(page('Could not validate the key. Please try again.'),502)

def validate_key(key):
    response=httpx.get('https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-live',headers={'x-goog-api-key':key},timeout=12)
    return response.is_success

def start():
    server=ThreadingHTTPServer(('127.0.0.1',PORT),Handler)
    threading.Thread(target=server.serve_forever,daemon=True).start()
    return server
