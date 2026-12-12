import unittest
from uuid import uuid4

from fastapi import HTTPException
from pydantic import ValidationError

from coach import CONFIG, Search, Turn, authorize, intent, turn


class CoachTests(unittest.IsolatedAsyncioTestCase):
    def test_four_scenarios(self):
        self.assertEqual(set(CONFIG["scenarios"]), {"travel","shopping","greeting","english_intro"})
        for scene in CONFIG["scenarios"].values():
            self.assertEqual(set(scene), {"role","background","goal","limits","strategy","finish"})

    def test_recall_and_language(self):
        self.assertEqual(intent({"current_user_message":"How could I say my first sentence more naturally?"})["user_intent"],"recall")
        self.assertEqual(intent({"current_user_message":"请用中文解释"})["response_language"],"Chinese")
        self.assertEqual(intent({"current_user_message":"I only have one afternoon."})["user_intent"],"practice")

    def test_tool_limits(self):
        with self.assertRaises(ValidationError):
            Search(session_id=uuid4(),keyword="station",limit=6)

    def test_missing_identity(self):
        with self.assertRaises(HTTPException):
            authorize("")

    async def test_reject_partial_history(self):
        req=Turn(session_id=uuid4(),scenario_code="travel",recent_messages=[{"role":"user","content":"unfinished"}],current_user_message="Hello",scope_token="fixture")
        with self.assertRaises(HTTPException) as cm: await turn(req)
        self.assertEqual(cm.exception.status_code,422)
