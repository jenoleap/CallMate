import os
import tempfile
import unittest
from unittest.mock import patch

from fastapi.testclient import TestClient
from fastapi import HTTPException
import accounts


class AccountTests(unittest.TestCase):
    def setUp(self):
        temp = self.enterContext(tempfile.TemporaryDirectory())
        self.enterContext(patch.dict(os.environ, ACCOUNT_DATABASE=os.path.join(temp, "accounts.db"), ACCOUNT_SECRET="a"*40))
        self.mail = self.enterContext(patch.object(accounts, "deliver"))
        self.client = self.enterContext(TestClient(accounts.app))

    def login(self, email):
        self.assertEqual(self.client.post("/account/code", json={"email":email}).status_code, 200)
        code = self.mail.call_args.args[1]
        form = {"email":email, "code":code}
        result = self.client.post("/account/verify", json=form)
        self.assertEqual(result.status_code, 200)
        self.assertEqual(self.client.post("/account/verify", json=form).status_code, 401)
        return {"Authorization":"Bearer "+result.json()["token"]}

    def test_waiting_logout_and_replay(self):
        headers = self.login("first@example.com")
        self.assertFalse(self.client.get("/api/status", headers=headers).json()["ready_for_calls"])
        self.assertEqual(self.client.get("/api/messages", headers=headers).status_code, 409)
        self.client.post("/account/logout", headers=headers)
        self.assertEqual(self.client.get("/api/messages", headers=headers).status_code, 401)

    def test_private_account_denies_other_google_users_and_existing_sessions(self):
        old = self.login("other@example.com")
        with patch.dict(os.environ, CALLMATE_PRIVATE_ACCOUNT="owner@gmail.com"):
            self.assertEqual(self.client.get("/api/status",headers=old).status_code,403)
            self.assertEqual(self.client.post("/account/code",json={"email":"other@example.com"}).status_code,403)
            for email, expected in [("other@gmail.com",403),("owner@gmail.com",200)]:
                with patch.object(accounts,"google_identity",return_value=dict(sub=email,email=email,email_verified=True)):
                    response=self.client.post("/account/google/exchange",json={"code":"ok","verifier":"A"*43})
                    self.assertEqual(response.status_code,expected)

    def test_retry_limits(self):
        email = "first@example.com"
        self.client.post("/account/code", json={"email":email})
        self.assertEqual(self.client.post("/account/code", json={"email":email}).status_code, 429)
        correct = self.mail.call_args.args[1]
        wrong = "11111111" if correct != "11111111" else "22222222"
        for code in [wrong]*5+[correct]:
            self.assertEqual(self.client.post("/account/verify", json={"email":email,"code":code}).status_code,401)

    def test_each_owner_gets_a_distinct_backend(self):
        import httpx
        clients = {email:self.login(email+"@example.com") for email in ("amy","ben")}
        with accounts.database() as db:
            db.executemany("INSERT INTO instances(origin,token) VALUES (?,?)", [
                ("https://one.example","one"),("https://two.example","two")])
        async_client = httpx.AsyncClient
        def backend(request):
            return httpx.Response(200,json={"from":request.url.host,"auth":request.headers["authorization"]})
        with patch.object(accounts.httpx,"AsyncClient",side_effect=lambda **kwargs:async_client(transport=httpx.MockTransport(backend))):
            for email,expected in [("amy","one"),("ben","two"),("amy","one")]:
                response=self.client.get("/api/messages",headers=clients[email]).json()
                self.assertEqual(response,{"from":expected+".example","auth":"Bearer "+expected})

    def test_deletion_revokes_every_session_and_retires_instance(self):
        email = "first@example.com"
        first = self.login(email)
        second = self.login(email)
        with accounts.database() as db:
            db.execute("INSERT INTO instances VALUES (?,?,?)",("https://one.example","token",email))
        self.assertEqual(self.client.get("/account-deletion").status_code,200)
        self.assertEqual(self.client.post("/account/delete",headers=first).status_code,200)
        for headers in (first, second):
            self.assertEqual(self.client.get("/api/status",headers=headers).status_code,401)
        fresh = self.login(email)
        self.assertTrue(self.client.get("/api/status",headers=fresh).json()["activation_pending"])
        with accounts.database() as db:
            self.assertEqual(db.execute("SELECT origin FROM deletions").fetchone()[0],"https://one.example")

    def test_google_flow_uses_registered_callback_and_pkce(self):
        from urllib.parse import parse_qs, urlsplit
        import httpx
        config = dict(GOOGLE_OAUTH_CLIENT_ID="test-client", GOOGLE_OAUTH_CLIENT_SECRET="private",
                      CALLMATE_PUBLIC_ORIGIN="https://gateway.example")
        self.enterContext(patch.dict(os.environ, config))
        challenge, state = "A"*43, "B"*43
        uri = self.client.post("/account/google/start", json=dict(challenge=challenge,state=state)).json()["url"]
        params = parse_qs(urlsplit(uri).query)
        self.assertEqual(params["code_challenge"], [challenge])
        self.assertEqual(params["code_challenge_method"], ["S256"])
        self.assertEqual(params["state"], [state])
        self.assertEqual(params["redirect_uri"], ["https://gateway.example/account/google/callback"])
        self.assertNotIn("private", uri)
        callback = self.client.get("/account/google/callback", params=dict(state=state,code="test-code"))
        self.assertIn("lk.callmate.community://google/return?", callback.text)
        self.assertEqual(callback.headers["cache-control"], "no-store")
        self.login("owner@gmail.com")
        def provider(request):
            if request.url.host == "oauth2.googleapis.com":
                form = parse_qs(request.content.decode())
                self.assertEqual(form["code_verifier"], ["C"*43])
                self.assertEqual(form["redirect_uri"],params["redirect_uri"])
                return httpx.Response(200,json={"access_token":"provider-token"})
            self.assertEqual(request.url.host, "openidconnect.googleapis.com")
            self.assertEqual(request.headers["authorization"], "Bearer provider-token")
            return httpx.Response(200,json=dict(sub="123",email="Owner@gmail.com",email_verified=True))
        transport = httpx.MockTransport(provider)
        factory = httpx.Client
        with patch.object(accounts.httpx,"Client",side_effect=lambda **kw:factory(transport=transport,**kw)):
            result = self.client.post("/account/google/exchange",json=dict(code="test-code",verifier="C"*43))
        self.assertEqual(result.json()["email"], "owner@gmail.com")
        headers = {"Authorization":"Bearer "+result.json()["token"]}
        self.assertEqual(self.client.get("/api/status",headers=headers).status_code,200)
        with accounts.database() as db:
            self.assertEqual(db.execute("select count(*) from owners").fetchone()[0],1)
        self.client.post("/account/delete",headers=headers)
        with accounts.database() as db:
            self.assertEqual(db.execute("select count(*) from google_users").fetchone()[0],0)

    def test_google_requires_current_control_of_external_mail(self):
        profile = dict(sub="external",email="user@example.com",email_verified=True)
        exchange = dict(code="oauth-code",verifier="A"*43)
        with patch.object(accounts,"google_identity",return_value=profile):
            response = self.client.post("/account/google/exchange",json=exchange).json()
            self.assertNotIn("token",response)
            code = self.mail.call_args.args[1]
            form = dict(email=profile["email"],code=code,link_proof=response["link_proof"])
            self.assertIn("token",self.client.post("/account/verify",json=form).json())
            self.assertIn("token",self.client.post("/account/google/exchange",json=exchange).json())
            self.assertEqual(self.mail.call_count,1)
        with patch.object(accounts,"google_identity",return_value=dict(profile,email_verified=False)):
            self.assertEqual(self.client.post("/account/google/exchange",json=exchange).status_code,401)

    def test_google_unavailable_or_cancelled_preserves_email_login(self):
        with patch.dict(os.environ, GOOGLE_OAUTH_CLIENT_ID=""):
            result=self.client.post("/account/google/start",json=dict(challenge="A"*43,state="B"*43))
            self.assertEqual(result.status_code,503)
        callback=self.client.get("/account/google/callback", params=dict(state="B"*43,error="access_denied"))
        self.assertIn("error=cancelled",callback.text)
        self.login("user@example.com")

    def test_google_rejects_reused_code_and_conflicting_identity(self):
        import httpx
        body = {"verifier":"A"*43,"code":"spent-code"}
        config = dict(GOOGLE_OAUTH_CLIENT_ID="client",GOOGLE_OAUTH_CLIENT_SECRET="private",
                      CALLMATE_PUBLIC_ORIGIN="https://gateway.example")
        factory = httpx.Client
        with patch.dict(os.environ,config), patch.object(accounts.httpx,"Client",side_effect=lambda **kw:
                factory(transport=httpx.MockTransport(lambda request:httpx.Response(400)),**kw)):
            self.assertEqual(self.client.post("/account/google/exchange",json=body).status_code,401)
        profile=dict(email="owner@gmail.com",email_verified=True,sub="first")
        with patch.object(accounts,"google_identity",return_value=profile):
            self.assertEqual(self.client.post("/account/google/exchange",json=body).status_code,200)
        with patch.object(accounts,"google_identity",return_value=dict(profile,sub="second")):
            self.assertEqual(self.client.post("/account/google/exchange",json=body).status_code,409)
