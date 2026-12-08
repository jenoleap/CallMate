import asyncio, base64, io, json, os, tempfile, time, unittest, wave
from types import SimpleNamespace as NS
from unittest.mock import patch, AsyncMock
import httpx
import main as m
import storage as s
import voices as v

def wav(seconds=10,rate=24000):
    out=io.BytesIO()
    with wave.open(out,'wb') as f:
        f.setnchannels(1);f.setsampwidth(2);f.setframerate(rate);f.writeframes(b'\x00\x00'*rate*seconds)
    return out.getvalue()

class Tests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.tmp=tempfile.TemporaryDirectory();s.DB=os.path.join(self.tmp.name,'test.sqlite3')
        s.TOKEN='x'*40;s.AUTH='secret';s.SID='AC'+'1'*32;s.PUBLIC='https://test.example';s.ALLOW={'+447700900123'}
        m.setup_storage()
        self.client=httpx.AsyncClient(transport=httpx.ASGITransport(app=m.app),base_url='https://test.example',headers={'Authorization':'Bearer '+s.TOKEN})
    async def asyncTearDown(self):
        await self.client.aclose();self.tmp.cleanup()
    async def test_access_and_voice_gate(self):
        r=await self.client.get('/api/status',headers={'Authorization':'invalid'})
        self.assertEqual(r.status_code,401)
        r=await self.client.post('/api/voice/enable',json={'enabled':True})
        self.assertEqual(r.status_code,400)
    async def test_not_ready_does_not_submit_a_call(self):
        with patch.object(m.readiness,'check',new=AsyncMock(return_value={'ready_for_calls':False,'readiness_message':'Add Gemini key'})),patch.object(s,'create_outbound') as dial:
            r=await self.client.post('/api/calls',json={'number':'+447700900123','goal':'Test call'})
        self.assertEqual(r.status_code,503)
        dial.assert_not_called()
    async def test_local_key_entry_is_not_public(self):
        r=await self.client.get('/connection.json')
        self.assertEqual(r.status_code,404)
        r=await self.client.post('/api/voice/enroll',json={'adult_owner_consent':False})
        self.assertEqual(r.status_code,400)
    async def test_wav_validation(self):
        v.validate_wav(wav())
        with self.assertRaises(ValueError):v.validate_wav(wav(2))
        with self.assertRaises(ValueError):v.validate_wav(wav(rate=16000))
        with self.assertRaises(ValueError):v.validate_wav(b'not audio')
    async def test_voice_enrollment_payload_and_explicit_enable(self):
        calls=[]
        real=httpx.AsyncClient
        def reply(request):
            calls.append(json.loads(request.content))
            return httpx.Response(200,json={'id':'voice_test123'})
        with patch.object(v.httpx,'AsyncClient',side_effect=lambda **kw: real(transport=httpx.MockTransport(reply),**kw)):
            result=await v.enroll(wav(),wav(5))
        self.assertEqual(result['voice_id'],'voice_test123');self.assertFalse(result['enabled'])
        self.assertTrue(calls[0]['store']);self.assertEqual(calls[0]['voice']['type'],'replicated')
        self.assertIn('consent_audio',calls[0]['voice']['replicated'])
        r=await self.client.post('/api/voice/enable',json={'enabled':True})
        self.assertTrue(r.json()['enabled'])
    async def test_tts_uses_verified_voice_and_decodes_wav(self):
        payloads=[];real=httpx.AsyncClient
        def reply(request):
            payloads.append(json.loads(request.content))
            return httpx.Response(200,json={'steps':[{'type':'model_output','content':[{'type':'audio','data':base64.b64encode(wav(1)).decode()}]}]})
        with patch.object(v.httpx,'AsyncClient',side_effect=lambda **kw:real(transport=httpx.MockTransport(reply),**kw)):
            pcm,rate,raw=await v.synthesize('Hello','voice_abc')
        self.assertEqual(rate,24000);self.assertEqual(len(pcm),48000)
        self.assertEqual(payloads[0]['generation_config']['speech_config'][0]['voice'],'voice_abc')
    async def test_stream_token_and_xml_parameters(self):
        sid='CA'+'2'*32;s.insert_call(sid,'+447700900123')
        xml=m.stream_xml(sid)
        self.assertIn(b'<Parameter',xml);self.assertNotIn(b'/media?',xml)
        expires=str(int(time.time())+60)
        start={'customParameters':{'sid':sid,'expires':expires,'token':m.media_token(sid,expires)},'callSid':sid,'accountSid':s.SID,'mediaFormat':{'encoding':'audio/x-mulaw','sampleRate':8000,'channels':1}}
        self.assertIsNotNone(m.valid_start(start))
        start['callSid']='CA'+'3'*32;self.assertIsNone(m.valid_start(start))
        start['callSid']=sid;start['customParameters']['expires']='0';self.assertIsNone(m.valid_start(start))
    async def test_signed_incoming_webhook(self):
        s.AI_KEY='test-key'
        import urllib.parse, hashlib, hmac
        p={'CallSid':'CA'+'3'*32,'AccountSid':s.SID,'From':'+447700900123'}
        message=s.PUBLIC+'/voice'+''.join(k+p[k] for k in sorted(p))
        sig=base64.b64encode(hmac.new(s.AUTH.encode(),message.encode(),hashlib.sha1).digest()).decode()
        r=await self.client.post('/voice',content=urllib.parse.urlencode(p),headers={'X-Twilio-Signature':sig})
        self.assertEqual(r.status_code,200);self.assertIn('<Stream',r.text)
        r=await self.client.post('/voice',content=urllib.parse.urlencode(p))
        self.assertEqual(r.status_code,403)
    async def test_android_scheduling_compatibility(self):
        with patch.object(m.readiness,'check',new=AsyncMock(return_value={'ready_for_calls':True})):
            r=await self.client.post('/api/jobs',json={'number':'+447700900123','goal':'Ask about hours','run_at':int(time.time())+600})
        self.assertEqual(r.status_code,201)
        job=r.json()['id']
        r=await self.client.post(f'/api/jobs/{job}/cancel',json={})
        self.assertEqual(r.status_code,200)
        self.assertEqual((await self.client.get('/api/jobs')).json()['jobs'][0]['status'],'cancelled')
    async def test_call_allowlist_error_explains_the_actual_problem(self):
        with patch.object(m.readiness,'check',new=AsyncMock(return_value={'ready_for_calls':True})):
            response=await self.client.post('/api/calls',json={'number':'+447700900124','goal':'Test the assistant'})
        self.assertEqual(response.status_code,400)
        self.assertIn('allowlist',response.json()['error'])
        self.assertNotIn('check number, purpose',response.json()['error'])
    async def test_outbound_menu_continuation(self):
        import hashlib, hmac
        from xml.etree.ElementTree import fromstring
        sid='CA'+'7'*32
        s.insert_call(sid,'+447700900123','outbound')
        form={'CallSid':sid,'AccountSid':s.SID}
        with s.connect() as c:
            c.execute('UPDATE calls SET connected_at=? WHERE sid=?',(time.time(),sid))
            c.executemany('INSERT INTO menu_steps VALUES(?,?,?)',[(sid,0,'2'),(sid,1,'3')])
        for step,expected in ((0,'2'),(1,'3'),(2,None)):
            path='/voice/menu/'+str(step)
            unsigned=await self.client.post(path,data=form)
            self.assertEqual(unsigned.status_code,403)
            signed=s.PUBLIC+path+''.join(k+form[k] for k in sorted(form))
            signature=base64.b64encode(hmac.new(s.AUTH.encode(),signed.encode(),hashlib.sha1).digest()).decode()
            res=await self.client.post(path,data=form,headers={'X-Twilio-Signature':signature})
            self.assertEqual(res.status_code,200)
            root=fromstring(res.content)
            if expected:
                self.assertEqual([v.tag for v in root],['Play','Connect','Redirect'])
                self.assertEqual(root[0].get('digits'),expected)
                self.assertEqual(root.find(".//Parameter[@name='sid']").get('value'),sid)
                self.assertEqual(root[2].text,s.PUBLIC+'/voice/menu/'+str(step+1))
            else:
                self.assertEqual(root[0].tag,'Hangup')

    async def test_native_and_own_voice_media_paths(self):
        for own in (False,True):
            sid='CA'+('4' if own else '5')*32;s.insert_call(sid,'+447700900123')
            with s.connect() as c:c.execute('UPDATE voice_config SET voice_id=?,enabled=? WHERE id=1',('voice_test',int(own)))
            ready=asyncio.Event();sent=[];received=[]
            expires=str(int(time.time())+60)
            start={'event':'start','start':{'streamSid':'MZ123','accountSid':s.SID,'callSid':sid,'customParameters':{'sid':sid,'expires':expires,'token':m.media_token(sid,expires)},'mediaFormat':{'encoding':'audio/x-mulaw','sampleRate':8000,'channels':1}}}
            class FakeWS:
                n=0
                async def accept(self):pass
                async def close(self,**kw):ready.set()
                async def receive_json(self):
                    self.n+=1
                    if self.n==1:return start
                    if self.n==2:return {'event':'media','media':{'payload':base64.b64encode(b'\xff'*160).decode()}}
                    await asyncio.wait_for(ready.wait(),3);return {'event':'stop'}
                async def send_json(self,data):
                    sent.append(data)
                    if data['event']=='media':ready.set()
            class Session:
                async def __aenter__(self):return self
                async def __aexit__(self,*args):pass
                async def send_client_content(self,**kw):pass
                async def send_realtime_input(self,**kw):received.append(kw)
                async def receive(self):
                    yield NS(server_content=NS(interrupted=False,input_transcription=NS(text='Caller message'),output_transcription=NS(text='Hello'),model_turn=NS(parts=[NS(inline_data=NS(data=b'\x01\x00'*2400))]),turn_complete=True))
                    await asyncio.Future()
            from assistant_settings import save
            save({'voice':'Puck','language':'Sinhala','instructions':'Confirm the callback time'})
            configurations=[]
            def live_connect(**kw):configurations.append(kw);return Session()
            client=NS(aio=NS(live=NS(connect=live_connect),aclose=AsyncMock()))
            with patch.object(m.call_history,'start_inbound'),patch.object(m.genai,'Client',return_value=client),patch.object(v,'synthesize',new=AsyncMock(return_value=(b'\x20\x00'*2400,24000,b''))) as tts,patch.object(s,'ai',return_value='Test summary'):
                await asyncio.wait_for(m.media(FakeWS()),4)
            self.assertTrue(received);self.assertTrue(sent)
            self.assertEqual(configurations[0]['config']['speech_config']['voice_config']['prebuilt_voice_config']['voice_name'],'Puck')
            self.assertIn('Confirm the callback time',configurations[0]['config']['system_instruction'])
            self.assertEqual(tts.await_count,1 if own else 0)
            expected=m.pcm16_to_mulaw_b64((b'\x20\x00' if own else b'\x01\x00')*2400,source_rate=24000)
            media=[frame for frame in sent if frame['event']=='media']
            self.assertEqual(media[0]['media']['payload'],expected)
            self.assertNotIn(sid,m.active_calls)

if __name__=='__main__':unittest.main()
