import os,tempfile,threading,unittest
from pathlib import Path
from unittest.mock import patch
from http.server import ThreadingHTTPServer
import httpx
import local_setup as setup

class FormTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.env=Path(self.tmp.name)/'settings.env';self.env.write_text('GEMINI_API_KEY=\n')
        self.server=ThreadingHTTPServer(('127.0.0.1',0),setup.Handler)
        self.base=f'http://127.0.0.1:{self.server.server_port}'
        self.hosts=patch.object(setup,'HOSTS',{f'127.0.0.1:{self.server.server_port}'})
        self.envpatch=patch.dict(os.environ,{'CALLMATE_ENV_FILE':str(self.env)})
        self.old_key=setup.s.AI_KEY
        self.hosts.start();self.envpatch.start()
        self.thread=threading.Thread(target=self.server.serve_forever,daemon=True);self.thread.start()
        self.client=httpx.Client(base_url=self.base,timeout=5)
    def tearDown(self):
        self.client.close();self.server.shutdown();self.server.server_close();self.thread.join()
        setup.s.AI_KEY=self.old_key;self.hosts.stop();self.envpatch.stop();self.tmp.cleanup()
    def test_form_has_no_hidden_secret_and_cookie_is_protected(self):
        response=self.client.get('/')
        self.assertNotIn('name="nonce"',response.text)
        self.assertIn('HttpOnly',response.headers['set-cookie'])
        self.assertIn('SameSite=Strict',response.headers['set-cookie'])
        self.assertEqual(response.headers['referrer-policy'],'same-origin')
    def test_successful_same_origin_submission_saves_without_exposing_key(self):
        self.client.get('/')
        key='test-key-'+'a'*32
        with patch.object(setup,'validate_key',return_value=True):
            response=self.client.post('/gemini',headers={'Origin':self.base,'Sec-Fetch-Site':'same-origin'},data={'key':key})
        self.assertEqual(response.status_code,200)
        self.assertIn('verified and saved',response.text)
        self.assertNotIn(key,response.text)
        self.assertIn(key,self.env.read_text())
    def test_cross_origin_and_cross_site_are_rejected(self):
        self.client.get('/')
        with patch.object(setup,'validate_key') as validate:
            r=self.client.post('/gemini',headers={'Origin':'https://evil.example'},data={'key':'x'*39})
            self.assertEqual(r.status_code,403)
            r=self.client.post('/gemini',headers={'Origin':self.base,'Sec-Fetch-Site':'cross-site'},data={'key':'x'*39})
            self.assertEqual(r.status_code,403);validate.assert_not_called()
    def test_expired_session_recovers_with_a_fresh_form(self):
        with patch.object(setup,'validate_key') as validate:
            response=self.client.post('/gemini',headers={'Origin':self.base,'Cookie':'callmate_setup_session=expired'},data={'key':'x'*39})
            self.assertEqual(response.status_code,409);validate.assert_not_called()
        self.assertIn('page is refreshed',response.text)
        self.assertIn('Validate &amp; save key',response.text)
        self.assertIn('callmate_setup_session',response.headers['set-cookie'])
    def test_provider_rejection_does_not_persist_key(self):
        self.client.get('/')
        with patch.object(setup,'validate_key',return_value=False):
            response=self.client.post('/gemini',headers={'Origin':self.base},data={'key':'invalid-'+'a'*32})
        self.assertEqual(response.status_code,400)
        self.assertEqual(self.env.read_text(),'GEMINI_API_KEY=\n')

if __name__=='__main__':unittest.main()
