"""Read-only owner audio and private context scoped to one active call."""
import asyncio
import json
from array import array
from collections import deque
from google.genai import types

class Monitor:
    def __init__(self, number):
        self.number = number
        self.listeners = set()
        self.playback = bytearray()
        self.notes = deque()
        self.expiry = None
        self.closed = False
        self.listen_mode = 'original'
        self.target_language = 'English'
        self.translation_listeners = set()
        self.last_speaker = None

    def publish(self, speaker, text):
        if not self.translation_listeners or (self.listen_mode=='recipient' and speaker=='Assistant'):
            return
        for q in self.translation_listeners:
            if self.last_speaker!=speaker and self.last_speaker is not None:
                if q.full():q.get_nowait()
                q.put_nowait((self.last_speaker,None))
            if q.full():q.get_nowait()
            q.put_nowait((speaker,text))
        self.last_speaker=speaker

    def outgoing(self, pcm):
        if self.listeners:
            self.playback.extend(pcm)
            del self.playback[:-320000]

    def incoming(self, pcm):
        if not self.listeners:
            return
        size = min(len(self.playback), len(pcm))
        if size:
            mixed = array('h', pcm)
            for i, value in enumerate(array('h', self.playback[:size])):
                mixed[i] = max(-32768, min(32767, mixed[i] + value))
            pcm = mixed.tobytes()
            del self.playback[:size]
        for queue in self.listeners:
            if queue.full():
                queue.get_nowait()
            queue.put_nowait(pcm)

    async def audio(self):
        if self.closed:
            return
        queue = asyncio.Queue(maxsize=35)
        self.listeners.add(queue)
        try:
            while True:
                chunk = await queue.get()
                if chunk is None:
                    return
                yield chunk
        finally:
            self.listeners.discard(queue)
            if not self.listeners:
                self.playback.clear()

    def close(self):
        self.closed = True
        for queue in self.listeners:
            if queue.full():
                queue.get_nowait()
            queue.put_nowait(None)
        self.notes.clear()

    async def deliver_notes(self, session):
        if not self.notes:
            return
        batch = list(self.notes)
        message = ('Private background facts from the phone owner. Use relevant facts in your next natural reply. '
                   'Do not announce, quote or acknowledge the note or start a new turn. '+json.dumps(batch,ensure_ascii=False))
        await session.send_client_content(turns=types.Content(role='user',parts=[types.Part(text=message)]),turn_complete=False)
        for _ in batch:
            self.notes.popleft()
