import base64
import hashlib
import hmac
import io
import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import AsyncMock, patch
from urllib.parse import parse_qs, urlsplit

from fastapi import FastAPI
from fastapi.testclient import TestClient
import httpx

import accounts
import main
import storage as s


class FirstCall(unittest.TestCase):
    def test_two_new_accounts_with_separate_caller_ids_and_history(self):
        directory = self.enterContext(tempfile.TemporaryDirectory())
        origin = "https://gateway.example/public"
        self.enterContext(patch.dict(os.environ, ACCOUNT_DATABASE=str(Path(directory)/"accounts.db"),
            ACCOUNT_SECRET="a"*32,CALLMATE_SELF_SERVICE="1",CALLMATE_PUBLIC_ORIGIN=origin))
        for key,value in dict(TOKEN="x"*40, SID="AC"+"1"*32, AUTH="private", PUBLIC="https://gateway.example",
                              PHONE="+12025550111", AI_KEY="private", ALLOW={"*"}).items():
            self.enterContext(patch.object(s,key,value))
        accounts.initialize()
        host=FastAPI()
        host.mount("/public",accounts.app)
        c=self.enterContext(TestClient(host))
        self.enterContext(patch.object(main.readiness,"check",AsyncMock(return_value={"ready_for_calls":True})))
        first_sid="CA"+"b"*32
        for i in [1,2]:
            email=f"test{i}@gmail.com"
            with patch.object(accounts,"google_identity",return_value={"email":email,"email_verified":True,"sub":str(i)}):
                r=c.post("/public/account/google/exchange",json={"code":"ok","verifier":"x"*43})
            headers={"Authorization":"Bearer "+r.json()["token"]}
            number=f"+1202555010{i}"
            api="/public/api/"
            self.assertTrue(c.get(api+"status",headers=headers).json()["caller_id_required"])
            self.assertEqual(c.post(api+"calls",headers=headers,json={}).status_code,409)
            validation_sid="CA"+str(i)*32
            result=httpx.Response(201,request=httpx.Request("POST",origin),json=dict(
                account_sid=s.SID,phone_number=number,call_sid=validation_sid,validation_code="012345"))
            with patch("onboarding.httpx.post",return_value=result) as provider:
                r=c.post("/public/account/caller-id",headers=headers,json={"number":number})
            self.assertEqual(r.json(),{"code":"012345"})
            callback=provider.call_args.kwargs["data"]["StatusCallback"]
            fields=dict(AccountSid=s.SID,To=number,CallSid=validation_sid,VerificationStatus="success")
            url=urlsplit(callback).path
            signature=base64.b64encode(hmac.new(s.AUTH.encode(),(callback+"".join(k+fields[k] for k in sorted(fields))).encode(),hashlib.sha1).digest()).decode()
            self.assertEqual(c.post(url,data=fields).status_code,403)
            self.assertEqual(c.post(url,data=fields,headers={"X-Twilio-Signature":signature}).status_code,204)
            self.assertEqual(c.get(api+"status",headers=headers).json()["provider_number"],number)
            if i==1:
                with patch("urllib.request.urlopen",return_value=io.BytesIO(json.dumps({"sid":first_sid}).encode())) as dial:
                    r=c.post(api+"calls",headers=headers,json={"number":"+12025550199","goal":"Ask about hours"})
                self.assertEqual(r.json(),{"sid":first_sid})
                form=parse_qs(dial.call_args.args[0].data.decode())
                self.assertEqual(form["From"],[number])
                self.assertIn("/public/t/",form["Url"][0])
                callback=form["Url"][0]
                fields=dict(AccountSid=s.SID,CallSid=first_sid,Direction="outbound-api",To="+12025550199")
                signature=base64.b64encode(hmac.new(s.AUTH.encode(),(callback+"".join(k+fields[k] for k in sorted(fields))).encode(),hashlib.sha1).digest()).decode()
                r=c.post(callback,data=fields,headers={"X-Twilio-Signature":signature})
                self.assertEqual(r.status_code,200,r.text)
                self.assertIn("/public/t/",r.text)
                detail=api+"messages/"+first_sid
                self.assertEqual(c.post(detail+"/note",headers=headers,json={"note":"Return Friday"}).status_code,200)
                self.assertEqual(c.get(detail,headers=headers).json()["personal_note"],"Return Friday")
                import time
                import scheduled_calls
                due=int(time.time())+3600
                with patch.dict(os.environ,CALLMATE_TASK_QUEUE="private",APP_ACCESS_TOKEN="x"*40),patch.object(scheduled_calls,"enqueue") as enqueue:
                    scheduled=c.post(api+"jobs",headers=headers,json={"number":number,"goal":"Call back","run_at":due})
                    self.assertEqual(scheduled.status_code,201,scheduled.text)
                    job=scheduled.json()["id"]
                    enqueue.assert_called_once_with(job,due)
                    callback=callback.split("/voice?")[0]+f"/scheduled/{job}/{due}"
                    self.assertEqual(c.post(callback,headers={"X-Callmate-Task":scheduled_calls.signature(job,due)}).status_code,403)
                    import hashlib as hashes
                    key=urlsplit(callback).path.split("/")[3]
                    sig=hmac.new(b"x"*40,f"scheduled-call:{key}:{job}:{due}".encode(),hashes.sha256).hexdigest()
                    with patch("storage.time.time",return_value=due+1),patch.object(s,"create_outbound",return_value=first_sid) as dial:
                        for _ in range(2):
                            self.assertEqual(c.post(callback,headers={"X-Callmate-Task":sig}).status_code,200)
                        dial.assert_called_once()
            else:
                self.assertEqual(c.get(api+"messages",headers=headers).json(),{"messages":[]})
                self.assertEqual(c.get(api+"live/"+first_sid+"/state",headers=headers).status_code,404)
                self.assertEqual(c.post(api+"messages/"+first_sid+"/note",headers=headers,json={"note":"Private"}).status_code,404)
