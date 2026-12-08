import io,json,os,sqlite3,tempfile,unittest
import asyncio,time
from types import SimpleNamespace as NS
from unittest.mock import AsyncMock
from contextlib import closing
from unittest.mock import patch
from urllib.parse import parse_qs
import main as m
import storage as s
import assistant_settings as a
import call_pacing as p

class PacingTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.config=patch.multiple(s,DB=os.path.join(self.tmp.name,'call.db'),SID='AC'+'1'*32,AUTH='test',AI_KEY='test',PHONE='+12025550120',PUBLIC='https://test.example',ALLOW={'+447700900123'})
        self.config.start();m.setup_storage();self.sid='CA'+'2'*32;s.insert_call(self.sid,'+447700900123')
    async def asyncTearDown(self):self.config.stop();self.tmp.cleanup()
    async def test_duration_validation(self):
        for invalid in (0,59,1801,True,'300',300.5):
            with self.assertRaises(ValueError):a.save({'max_duration_seconds':invalid})
        self.assertEqual(a.save({'max_duration_seconds':120})['max_duration_seconds'],120)
    async def test_provider_and_call_snapshot_use_saved_limit(self):
        a.save({'max_duration_seconds':120});seen=[]
        def response(req,**kw):seen.append(parse_qs(req.data.decode()));return io.BytesIO(json.dumps({'sid':'CA'+'3'*32}).encode())
        with patch('urllib.request.urlopen',side_effect=response):sid=s.create_outbound('+447700900123','Ask about the appointment')
        self.assertEqual(seen[0]['TimeLimit'],['120'])
        a.save({'max_duration_seconds':600})
        with s.connect() as c:row=c.execute('SELECT * FROM calls WHERE sid=?',(sid,)).fetchone()
        self.assertEqual(row['max_duration_seconds'],120)
        self.assertIn('Maximum 120 seconds',a.prompt(row,a.current()))
    async def test_budget_updates_and_deadline(self):
        sleeps=[];messages=[]
        async def wait(n):sleeps.append(n)
        class Session:
            async def send_client_content(self,**kw):messages.append(kw)
        await p.run(Session(),120,self.sid,sleep=wait)
        self.assertEqual(sum(sleeps),120)
        self.assertEqual(sum(bool(x['turn_complete']) for x in messages),1)
        self.assertIn('Never claim an unfinished task is complete',messages[-1]['turns'].parts[0].text)
        with s.connect() as c:row=c.execute('SELECT transcript FROM calls WHERE sid=?',(self.sid,)).fetchone()
        self.assertIn('maximum call duration reached',row['transcript'])
    async def test_reminder_does_not_force_turn_while_recipient_speaking(self):
        messages=[]
        async def wait(n):pass
        class Session:
            async def send_client_content(self,**kw):messages.append(kw)
        await p.run(Session(),60,self.sid,quiet=lambda:False,sleep=wait)
        self.assertTrue(all(not x['turn_complete'] for x in messages))
        self.assertEqual(p.checkpoints(60),[30,40])
    async def test_natural_conversation_guidance(self):
        text=a.prompt({'direction':'outbound','goal':'Check in'},a.current())
        for phrase in ('formality, pace','everyday spoken Sinhala','not a script','Never invent success','final 20 seconds'):
            self.assertIn(phrase,text if phrase!='not a script' else a.current()['personality'])
    async def test_existing_database_migration(self):
        legacy=os.path.join(self.tmp.name,'legacy.db')
        with closing(sqlite3.connect(legacy)) as c:
            c.execute("CREATE TABLE calls(sid TEXT PRIMARY KEY,number TEXT,direction TEXT,status TEXT,created_at TEXT,transcript TEXT DEFAULT '',summary TEXT DEFAULT '',goal TEXT DEFAULT '')");c.commit()
        with patch.object(s,'DB',legacy):
            m.setup_storage();s.insert_call(self.sid,'+447700900123')
            with s.connect() as c:row=c.execute('SELECT * FROM calls').fetchone()
            self.assertEqual(row['max_duration_seconds'],600);self.assertEqual(row['connected_at'],0)
    async def test_live_bridge_deadline_closes_phone_before_summary(self):
        with s.connect() as c:c.execute("UPDATE calls SET direction='outbound',max_duration_seconds=60,connected_at=? WHERE sid=?",(time.time()-59.8,self.sid))
        expires=str(int(time.time())+60);order=[];sid=self.sid
        start={'event':'start','start':{'streamSid':'MZtest','accountSid':s.SID,'callSid':sid,'customParameters':{'sid':sid,'expires':expires,'token':m.media_token(sid,expires)},'mediaFormat':{'encoding':'audio/x-mulaw','sampleRate':8000,'channels':1}}}
        class WS:
            first=True
            async def accept(self):pass
            async def close(self,**kw):order.append('phone_closed')
            async def receive_json(self):
                if self.first:self.first=False;return start
                await asyncio.Future()
            async def send_json(self,data):pass
        class Session:
            async def __aenter__(self):return self
            async def __aexit__(self,*args):pass
            async def send_client_content(self,**kw):pass
            async def receive(self):
                await asyncio.Future()
                yield None
        async def summarize(sid):order.append('summary')
        client=NS(aio=NS(live=NS(connect=lambda **kw:Session()),aclose=AsyncMock()))
        with patch.object(m.genai,'Client',return_value=client),patch.object(m,'finalize',side_effect=summarize):
            await asyncio.wait_for(m.media(WS()),1)
        self.assertEqual(order,['phone_closed','summary'])
        self.assertNotIn(sid,m.active_calls)

if __name__=='__main__':unittest.main()
