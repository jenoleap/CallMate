import asyncio,struct,unittest
from unittest.mock import AsyncMock
from live_monitor import Monitor

class TestLiveMonitor(unittest.IsolatedAsyncioTestCase):
    async def test_two_tracks_and_isolated_listener(self):
        m=Monitor('test')
        first=m.audio()
        waiting=asyncio.create_task(anext(first))
        await asyncio.sleep(0)
        m.outgoing(struct.pack('<hh',500,1000))
        m.incoming(struct.pack('<hh',1000,-250))
        self.assertEqual(struct.unpack('<hh',await waiting),(1500,750))
        await first.aclose()
        self.assertFalse(m.listeners)
        self.assertFalse(m.closed)
    async def test_silent_notes_and_call_isolation(self):
        m=Monitor('one')
        other=Monitor('two')
        session=AsyncMock()
        m.notes.append('Appointment at noon')
        await other.deliver_notes(session)
        session.send_client_content.assert_not_called()
        await m.deliver_notes(session)
        kwargs=session.send_client_content.await_args.kwargs
        self.assertFalse(kwargs['turn_complete'])
        self.assertIn('Appointment at noon',kwargs['turns'].parts[0].text)
        self.assertFalse(m.notes)
        m.close()
        self.assertIsNone(await anext(m.audio(),None))
