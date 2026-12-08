import os,tempfile,unittest
from unittest.mock import patch
import httpx
import main as m
import storage as s
import assistant_settings as a

class AssistantTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.config=patch.multiple(s,DB=os.path.join(self.tmp.name,'settings.db'),TOKEN='x'*40)
        self.config.start();m.setup_storage()
        self.client=httpx.AsyncClient(transport=httpx.ASGITransport(app=m.app),base_url='https://test.example',headers={'Authorization':'Bearer '+s.TOKEN})
    async def asyncTearDown(self):
        await self.client.aclose();self.config.stop();self.tmp.cleanup()
    async def test_authorized_save_persists_and_partial_update_preserves_context(self):
        r=await self.client.post('/api/assistant',json={'assistant_name':'Nila','language':'Sinhala','voice':'Aoede','about_owner':'Private owner context'})
        self.assertEqual(r.status_code,200)
        await self.client.post('/api/assistant',json={'tone':'Professional'})
        m.setup_storage();profile=(await self.client.get('/api/assistant')).json()
        self.assertEqual(profile['about_owner'],'Private owner context');self.assertEqual(profile['tone'],'Professional');self.assertEqual(profile['voice'],'Aoede')
    async def test_auth_and_validation(self):
        self.assertEqual((await self.client.get('/api/assistant',headers={'Authorization':'bad'})).status_code,401)
        self.assertEqual((await self.client.post('/api/assistant',json={'voice':'fake'})).status_code,400)
        self.assertEqual((await self.client.post('/api/assistant',json={'instructions':'a'*4001})).status_code,400)
        self.assertEqual((await self.client.post('/api/assistant',json={'owner_name':123})).status_code,400)
        self.assertEqual((await self.client.post('/api/assistant',json={'unknown':'value'})).status_code,400)
    async def test_outbound_opening_is_direction_specific_and_uses_purpose(self):
        row={'direction':'outbound','goal':'Ask the garage when my car is ready'}
        text=a.prompt(row,a.current());opening=a.opening(row)
        self.assertIn(row['goal'],text);self.assertIn('You initiated this call',text)
        self.assertIn('Do not offer generic customer support',opening)
        self.assertIn(a.OUTBOUND_GREETING,text);self.assertIn(a.OUTBOUND_GREETING,opening);self.assertIn('honestly explain you are an AI assistant',text);self.assertNotIn('Ask how you can help',opening)
    async def test_inbound_opening_takes_message(self):
        row={'direction':'inbound','goal':''};self.assertIn('ask who is calling',a.opening(row))
        self.assertIn('INCOMING CALL',a.prompt(row,a.current()))
        self.assertNotIn('OUTBOUND CALL',a.prompt(row,a.current()))
    async def test_owner_preferences_are_in_prompt_with_private_context_guard(self):
        profile=a.save({'instructions':'Ask for a callback time','personality':'Thoughtful','language':'English','about_owner':'Private detail','owner_name':'Test Owner'})
        text=a.prompt({'direction':'outbound','goal':'Check in'},profile)
        for expected in ('Test Owner','English','Thoughtful','Ask for a callback time','Private detail','do not volunteer','Never request passwords'):
            self.assertIn(expected,text)

if __name__=='__main__':unittest.main()
