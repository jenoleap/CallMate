"""Gemini voice enrollment and synthesis. No raw voice clips are kept locally."""
import asyncio, base64, io, json, os, re, wave
import httpx
import storage as s

LIVE_MODEL=os.getenv('GEMINI_LIVE_MODEL', 'gemini-3.8-live')
TTS_MODEL='gemini-3.8-flash-tts'
CONSENT='I am the owner of this voice and I consent to Google using this voice to create a synthetic voice model.'
MAX_WAV=3_000_000

def init():
    with s.connect() as c:
        c.execute('CREATE TABLE IF NOT EXISTS voice_config(id INTEGER PRIMARY KEY CHECK(id=1), voice_id TEXT, enabled INTEGER DEFAULT 0)')
        c.execute('INSERT OR IGNORE INTO voice_config(id,voice_id,enabled) VALUES(1,?,0)',('',))

def current():
    with s.connect() as c:
        row=c.execute('SELECT voice_id,enabled FROM voice_config WHERE id=1').fetchone()
    return {'voice_id':row['voice_id'],'enabled':bool(row['enabled']),'live_model':LIVE_MODEL,'tts_model':TTS_MODEL}

def validate_wav(raw,reference=True):
    if len(raw)>MAX_WAV:
        raise ValueError('Each WAV must be at most 3 MB')
    try:
        with wave.open(io.BytesIO(raw),'rb') as f:
            duration=f.getnframes()/f.getframerate()
            if f.getnchannels()!=1 or f.getsampwidth()!=2 or f.getframerate()!=24000 or f.getcomptype()!='NONE':
                raise ValueError('Use mono PCM 16-bit 24000 Hz WAV')
            if not (10<=duration<=30 if reference else 3<=duration<=30):
                raise ValueError('Reference: 10–30 seconds. Consent: 3–30 seconds.')
            if len(f.readframes(f.getnframes()))!=f.getnframes()*2:
                raise ValueError('Truncated WAV audio')
    except (wave.Error,EOFError,ZeroDivisionError):
        raise ValueError('Invalid WAV audio') from None

async def enroll(reference,consent):
    validate_wav(reference);validate_wav(consent,False)
    body={'store':True,'voice':{'model':TTS_MODEL,'type':'replicated','display_name':'CallMate owner',
          'replicated':{'source_audio':{'mime_type':'audio/wav','data':base64.b64encode(reference).decode()},
                        'consent_audio':{'mime_type':'audio/wav','data':base64.b64encode(consent).decode()}}}}
    async with httpx.AsyncClient(timeout=90) as client:
        r=await client.post('https://generativelanguage.googleapis.com/v1beta/voices',headers={'x-goog-api-key':s.AI_KEY},json=body)
        if not r.is_success:
            raise ValueError(f'Google voice enrollment rejected (HTTP {r.status_code}). Check key, access and the spoken consent recording.')
        voice_id=r.json().get('id','')
    if not re.fullmatch(r'voice_[A-Za-z0-9_-]+',voice_id):
        raise ValueError('Google did not return a valid stored voice ID')
    with s.connect() as c:
        c.execute('UPDATE voice_config SET voice_id=?,enabled=0 WHERE id=1',(voice_id,))
    return current()

async def synthesize(text,voice_id):
    body={'model':TTS_MODEL,'input':[{'type':'user_input','content':[{'type':'text','text':text[:2000]}]}],
          'response_format':{'type':'audio'},'generation_config':{'speech_config':[{'voice':voice_id}]}}
    async with httpx.AsyncClient(timeout=45) as client:
        r=await client.post('https://generativelanguage.googleapis.com/v1beta/interactions',headers={'x-goog-api-key':s.AI_KEY},json=body)
        if not r.is_success:
            raise ValueError(f'Google custom speech rejected (HTTP {r.status_code})')
        data=r.json()
    audios=[p for step in data.get('steps',[]) if step.get('type')=='model_output'
            for p in step.get('content',[]) if p.get('type')=='audio']
    if not audios:
        fallback=data.get('output_audio')
        if isinstance(fallback,dict):audios=[fallback]
    if not audios:
        raise ValueError('Google returned no voice audio')
    raw=base64.b64decode(audios[-1]['data'],validate=True)
    if not raw.startswith(b'RIFF'):
        raise ValueError('Expected a WAV speech response; no unsupported audio is sent to a call')
    with wave.open(io.BytesIO(raw),'rb') as f:
        if f.getnchannels()!=1 or f.getsampwidth()!=2 or f.getcomptype()!='NONE':
            raise ValueError('Unsupported synthesized WAV format')
        return f.readframes(f.getnframes()),f.getframerate(),raw
