"""Read-only provider validation. Does not place calls or synthesize speech."""
import asyncio, time
import httpx
import storage as s
import voices

cached={};checked_at=0;lock=asyncio.Lock()
def invalidate():
    global checked_at
    checked_at=0

async def check(force=False):
    global cached,checked_at
    async with lock:
        if not force and cached and time.time()-checked_at<120:return dict(cached)
        result={'twilio_authenticated':False,'phone_number_active':False,'gemini_model_available':False,'ready_for_calls':False}
        async with httpx.AsyncClient(timeout=8) as client:
            if s.SID and s.AUTH:
                try:
                    r=await client.get(f'https://api.twilio.com/2010-04-01/Accounts/{s.SID}/IncomingPhoneNumbers.json',params={'PhoneNumber':s.PHONE},auth=(s.SID,s.AUTH))
                    result['twilio_authenticated']=r.is_success
                    if r.is_success:result['phone_number_active']=any(n.get('phone_number')==s.PHONE and n.get('capabilities',{}).get('voice') for n in r.json().get('incoming_phone_numbers',[]))
                except Exception:pass
            if s.AI_KEY:
                try:
                    r=await client.get('https://generativelanguage.googleapis.com/v1beta/models/'+voices.LIVE_MODEL,headers={'x-goog-api-key':s.AI_KEY})
                    result['gemini_model_available']=r.is_success
                except Exception:pass
        result['ready_for_calls']=all(result[k] for k in ('twilio_authenticated','phone_number_active','gemini_model_available')) and s.PUBLIC.startswith('https://')
        if not result['twilio_authenticated']:message='Connect your Twilio account in your server configuration.'
        elif not result['phone_number_active']:message='Your phone number needs Voice enabled in Twilio.'
        elif not result['gemini_model_available']:message='Twilio is connected. Add a valid Gemini key in your server configuration.'
        elif not s.PUBLIC.startswith('https://'):message='Set PUBLIC_BASE_URL to your HTTPS server address.'
        else:message='Your number and Gemini model are connected. You can make a test call.'
        result['readiness_message']=message;cached=result;checked_at=time.time()
        return dict(result)
