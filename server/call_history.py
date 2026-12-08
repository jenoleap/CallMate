"""Private call history, recording metadata and provider audio access."""
import base64, json, re, time, urllib.parse, urllib.request
from datetime import datetime
import storage as s

def detail(sid):
    with s.connect() as c:
        row=c.execute('SELECT * FROM calls WHERE sid=?',(sid,)).fetchone()
        if not row:return None
        result=dict(row)
        recording=c.execute('SELECT * FROM recordings WHERE call_sid=?',(sid,)).fetchone()
        events=c.execute('SELECT speaker,text,at FROM transcript_events WHERE sid=? ORDER BY id',(sid,)).fetchall()
    result['recording']=dict(recording) if recording else {'status':'unavailable','duration':0}
    if result['recording']['status']=='pending' and result['status'] in ('no-answer','busy','failed','canceled'):
        result['recording']['status']='absent'
    try:start=datetime.fromisoformat(result['created_at']).timestamp()
    except (ValueError,TypeError):start=time.time()
    # Adjacent ASR fragments belong to the same speaker turn, not separate bubbles.
    turns=[]
    source=[dict(e) for e in events]
    if not source:
        for line in result['transcript'].splitlines():
            speaker,sep,text=line.partition(': ')
            if sep:source.append({'speaker':speaker,'text':text,'at':start})
    for e in source:
        if e['speaker'] not in ('Caller','Assistant'):continue
        text=e['text']
        if turns and turns[-1]['speaker']==e['speaker']:
            previous=turns[-1]['text']
            # Preserve streaming whitespace; legacy fragments get a word separator.
            join='' if previous.endswith((' ','\n')) or text.startswith((' ','.',',','!','?',':',';')) else ' '
            turns[-1]['text']+=join+text
        else:turns.append({'speaker':e['speaker'],'text':text,'seconds':max(0,int(e['at']-start))})
    result['conversation']=turns
    return result

def start_inbound(sid):
    # Claim once before the provider request; ambiguous failures must not duplicate recordings.
    with s.connect() as c:
        if not c.execute("INSERT OR IGNORE INTO recordings(call_sid,status) VALUES(?,'pending')",(sid,)).rowcount:return
    body=urllib.parse.urlencode({'RecordingChannels':'dual','RecordingTrack':'both',
        'RecordingStatusCallback':s.PUBLIC+'/voice/recording-status',
        'RecordingStatusCallbackMethod':'POST','RecordingStatusCallbackEvent':'completed absent'}).encode()
    req=urllib.request.Request('https://api.twilio.com/2010-04-01/Accounts/'+s.SID+'/Calls/'+sid+'/Recordings.json',
        data=body,headers=provider_headers())
    try:
        with urllib.request.urlopen(req,timeout=12) as r:data=json.load(r)
        with s.connect() as c:c.execute("UPDATE recordings SET recording_sid=?,status=CASE WHEN status='pending' THEN 'in-progress' ELSE status END WHERE call_sid=?",(data['sid'],sid))
    except Exception:
        with s.connect() as c:c.execute("UPDATE recordings SET status='failed' WHERE call_sid=? AND status='pending'",(sid,))

def provider_headers():
    return {'Authorization':'Basic '+base64.b64encode((s.SID+':'+s.AUTH).encode()).decode()}

def recording_url(recording_sid):
    if not re.fullmatch(r'RE[0-9a-fA-F]{32}',recording_sid):raise ValueError('Invalid recording identifier')
    return 'https://api.twilio.com/2010-04-01/Accounts/'+s.SID+'/Recordings/'+recording_sid+'.mp3'
