import base64, hashlib, hmac, os, tempfile, unittest
from unittest.mock import patch
from urllib.parse import urlencode, parse_qs
import httpx
import main as m
import storage as s
import call_history as history

class HistoryTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.settings=patch.multiple(s,DB=os.path.join(self.tmp.name,'history.db'),TOKEN='x'*40,
            AUTH='secret',SID='AC'+'1'*32,PUBLIC='https://test.example',AI_KEY='test',PHONE='+12025550120',ALLOW={'+447700900123'})
        self.settings.start();m.setup_storage()
        self.sid='CA'+'2'*32;self.rec='RE'+'3'*32;s.insert_call(self.sid,'+447700900123')
        self.client=httpx.AsyncClient(transport=httpx.ASGITransport(app=m.app),base_url=s.PUBLIC,headers={'Authorization':'Bearer '+s.TOKEN})
    async def asyncTearDown(self):
        await self.client.aclose();self.settings.stop();self.tmp.cleanup()
    async def callback(self,**overrides):
        data=dict(AccountSid=s.SID,CallSid=self.sid,RecordingSid=self.rec,RecordingStatus='completed',RecordingDuration='42',RecordingUrl='https://attacker.invalid/audio')
        data.update(overrides)
        signed=s.PUBLIC+'/voice/recording-status'+''.join(k+str(data[k]) for k in sorted(data))
        sig=base64.b64encode(hmac.new(s.AUTH.encode(),signed.encode(),hashlib.sha1).digest()).decode()
        return await self.client.post('/voice/recording-status',content=urlencode(data),headers={'x-twilio-signature':sig})
    async def test_callback_signature_account_and_reordering(self):
        r=await self.client.post('/voice/recording-status',content='CallSid='+self.sid);self.assertEqual(r.status_code,403)
        self.assertEqual((await self.callback(AccountSid='AC'+'9'*32)).status_code,403)
        self.assertEqual((await self.callback()).status_code,200)
        await self.callback(RecordingStatus='in-progress',RecordingDuration='0')
        result=(await self.client.get('/api/messages/'+self.sid)).json()
        self.assertEqual(result['recording']['status'],'completed');self.assertEqual(result['recording']['duration'],42)
        self.assertNotIn('attacker',str(result))
    async def test_private_audio_and_provider_failure(self):
        await self.callback()
        self.assertEqual((await self.client.get('/api/messages/'+self.sid+'/recording',headers={'Authorization':'bad'})).status_code,401)
        real=httpx.AsyncClient;seen=[]
        def reply(req):seen.append(req);return httpx.Response(200,content=b'private-audio')
        with patch('httpx.AsyncClient',side_effect=lambda **kw:real(transport=httpx.MockTransport(reply),**kw)):
            r=await self.client.get('/api/messages/'+self.sid+'/recording')
        self.assertEqual(r.content,b'private-audio');self.assertEqual(r.headers['cache-control'],'no-store')
        self.assertEqual(seen[0].url.host,'api.twilio.com');self.assertIn(self.rec,str(seen[0].url))
        self.assertTrue(seen[0].headers['authorization'].startswith('Basic '))
    async def test_stream_fragments_group_and_system_is_hidden(self):
        s.append(self.sid,'Caller','Hello');s.append(self.sid,'Caller',' there.');s.append(self.sid,'Assistant','How can I help?');s.append(self.sid,'System','Voice session ended')
        data=(await self.client.get('/api/messages/'+self.sid)).json()
        self.assertEqual(len(data['conversation']),2);self.assertEqual(data['conversation'][0]['text'],'Hello there.')
        self.assertIsInstance(data['conversation'][0]['seconds'],int)
    async def test_legacy_history_and_missing_recording(self):
        with s.connect() as c:c.execute('UPDATE calls SET transcript=? WHERE sid=?',('\nCaller: Old message\nAssistant: Thank you',self.sid))
        data=history.detail(self.sid);self.assertEqual(len(data['conversation']),2);self.assertEqual(data['recording']['status'],'unavailable')
        self.assertEqual((await self.client.get('/api/messages/'+self.sid+'/recording')).status_code,404)
        self.assertEqual((await self.client.get('/api/messages/missing')).status_code,404)
    async def test_delete_cleans_local_history_and_callback_cannot_resurrect(self):
        await self.callback();s.append(self.sid,'Caller','Private message')
        self.assertEqual((await self.client.post('/api/messages/'+self.sid+'/delete',json={})).status_code,200)
        await self.callback()
        with s.connect() as c:
            self.assertEqual(c.execute('SELECT COUNT(*) FROM transcript_events').fetchone()[0],0)
            self.assertEqual(c.execute('SELECT COUNT(*) FROM recordings').fetchone()[0],0)
    async def test_outbound_recording_enabled_and_inbound_claims_once(self):
        import io,json
        def reply(request,**kw):
            data=parse_qs(request.data.decode());self.assertEqual(data['RecordingChannels'],['dual'])
            self.assertEqual(data['RecordingStatusCallback'],[s.PUBLIC+'/voice/recording-status'])
            return io.BytesIO(json.dumps({'sid':self.rec if '/Recordings' in request.full_url else 'CA'+'4'*32}).encode())
        with patch('urllib.request.urlopen',side_effect=reply) as provider:
            s.create_outbound('+447700900123','Take a message')
            history.start_inbound(self.sid);history.start_inbound(self.sid)
        self.assertEqual(provider.call_count,2)
    async def test_recording_identifier_validation(self):
        with self.assertRaises(ValueError):history.recording_url('../../secret')
        self.assertIn('recorded and transcribed',m.stream_xml(self.sid).decode())

if __name__=='__main__':unittest.main()
