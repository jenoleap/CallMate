import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from fastapi import HTTPException
import expo_launch


class ExpoLaunchTests(unittest.TestCase):
    def setUp(self):
        folder = self.enterContext(tempfile.TemporaryDirectory())
        self.enterContext(patch.object(expo_launch, "RUNTIME", Path(folder)))

    def test_first_installation_can_retry_but_another_cannot_redeem(self):
        code = expo_launch.issue("owner")
        expo_launch.claim(code, "phone-a", "owner")
        expo_launch.claim(code, "phone-a", "owner")
        with self.assertRaises(HTTPException):
            expo_launch.claim(code, "phone-b", "owner")

    def test_replaced_expired_and_wrong_owner_codes_do_not_work(self):
        old = expo_launch.issue("owner")
        code = expo_launch.issue("owner")
        for ticket, owner in [(old,"owner"), (code,"another")]:
            with self.assertRaises(HTTPException):
                expo_launch.claim(ticket, "phone", owner)
        with patch.object(expo_launch.time,"time",return_value=expo_launch.time.time()+86401):
            with self.assertRaises(HTTPException):
                expo_launch.claim(code, "phone", "owner")
