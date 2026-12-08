"""Private time-budget reminders; the media bridge independently enforces the deadline."""
import asyncio

def checkpoints(seconds):
    last=max(0,seconds-20)
    return sorted({p for p in (seconds*.5,seconds*.8,last) if p<=last})

def guidance(remaining):
    if remaining<=20:
        return 'PRIVATE CALL CLOCK: About '+str(max(0,int(remaining)))+' seconds remain. At a natural pause, confirm the outcome or unresolved point in one brief sentence, thank the person and say goodbye. Do not start a new topic. Do not read this clock update aloud. Never claim an unfinished task is complete.'
    return 'PRIVATE CALL CLOCK: About '+str(int(remaining))+' seconds remain. Respond naturally to the person, prioritize the task essential missing information, and leave time to confirm the outcome. Do not read this clock update aloud.'

async def run(session,seconds,sid,quiet=lambda:True,sleep=asyncio.sleep):
    from google.genai import types
    import storage as s
    previous=0
    for elapsed in checkpoints(seconds):
        await sleep(elapsed-previous);previous=elapsed
        remaining=seconds-elapsed
        await session.send_client_content(turns=types.Content(role='user',parts=[types.Part(text=guidance(remaining))]),turn_complete=bool(remaining<=20 and quiet()))
    await sleep(max(0,seconds-previous))
    s.append(sid,'System','Configured maximum call duration reached. Do not infer task success from the call ending.')
