import base64
import importlib.util
import io
import json
from pathlib import Path
import tempfile
import time
import unittest
from unittest.mock import patch
import urllib.error

spec = importlib.util.spec_from_file_location("desktop_chat", Path(__file__).with_name("desktop-chat.py"))
chat = importlib.util.module_from_spec(spec)
spec.loader.exec_module(chat)


def token(expiry=None):
    raw = "test@example.org:" + str(expiry or int(time.time()) + 3600) + ":" + "a" * 64
    return base64.urlsafe_b64encode(raw.encode()).decode().rstrip("=")


class DesktopChatTest(unittest.TestCase):
    def test_expired_and_malformed_credentials_are_rejected(self):
        for value in ("", "not-a-token", token(1)):
            with self.subTest(value=value), self.assertRaises(chat.ChatError):
                chat.token_expiry(value)

    def test_session_is_validated_before_storage_and_private(self):
        value = token()
        with tempfile.TemporaryDirectory() as temporary:
            location = Path(temporary) / "config/session.json"
            with patch.object(chat.Client, "conversations", return_value=[]) as read:
                chat.save_session(value, location)
                read.assert_called_once_with(1)
            self.assertEqual(0o600, location.stat().st_mode & 0o777)
            self.assertEqual(0o700, location.parent.stat().st_mode & 0o777)
            self.assertEqual(value, chat.load_session(location))

    def test_scoped_chat_session_is_accepted(self):
        raw = "test@example.org:" + str(int(time.time()) + 3600) + ":assistant-chat:" + "a" * 64
        scoped = base64.urlsafe_b64encode(raw.encode()).decode().rstrip("=")
        self.assertGreater(chat.token_expiry(scoped), time.time())
        wrong_scope = base64.urlsafe_b64encode(raw.replace("assistant-chat", "admin").encode()).decode().rstrip("=")
        with self.assertRaises(chat.ChatError):
            chat.token_expiry(wrong_scope)

    def test_pairing_never_prints_device_secret_or_session_and_stores_only_after_approval(self):
        responses = [{"deviceSecret": "hidden-device-secret", "code": "visible-code", "expiresIn": 600},
                     {"status": "PENDING"}, {"status": "CONNECTED", "token": "hidden-session"}]
        output = io.StringIO()
        with patch.object(chat.Client, "request", side_effect=responses) as request, \
             patch.object(chat, "save_session", return_value=123) as save, \
             patch.object(chat.time, "sleep"), patch.object(chat.webbrowser, "open") as opened, \
             patch.object(chat.sys, "stderr", output):
            self.assertTrue(chat.connect(no_browser=True)["connected"])
        save.assert_called_once_with("hidden-session")
        opened.assert_not_called()
        self.assertIn("visible-code", output.getvalue())
        self.assertNotIn("hidden-device-secret", output.getvalue())
        self.assertNotIn("hidden-session", output.getvalue())
        self.assertEqual(3, request.call_count)

    def test_failed_login_preserves_previous_session(self):
        with tempfile.TemporaryDirectory() as temporary:
            location = Path(temporary) / "session.json"
            location.write_text("previous")
            with patch.object(chat.Client, "conversations", side_effect=chat.ChatError("denied")):
                with self.assertRaises(chat.ChatError):
                    chat.save_session(token(), location)
            self.assertEqual("previous", location.read_text())

    def test_overly_readable_session_is_rejected(self):
        with tempfile.TemporaryDirectory() as temporary:
            location = Path(temporary) / "session.json"
            location.write_text(json.dumps({"token": token()}))
            location.chmod(0o644)
            with self.assertRaises(chat.ChatError):
                chat.load_session(location)

    def test_api_is_confined_to_assistant_and_https(self):
        with self.assertRaises(chat.ChatError):
            chat.Client(token(), "http://example.org")
        with self.assertRaises(chat.ChatError):
            chat.Client(token()).request("/api/v1/banking")
        for value in ("../memory", "id?limit=999", "", "id/other"):
            with self.subTest(value=value), self.assertRaises(chat.ChatError):
                chat.identifier(value)

    def test_request_preserves_unicode_and_multiline_message(self):
        client = chat.Client(token())
        response = io.BytesIO(b'{"jobId":"one"}')
        with patch.object(client.opener, "open", return_value=response) as opened:
            client.request("/api/v1/assistant/chat/async", {"message": "Vraag één\nNog een regel"})
        request = opened.call_args.args[0]
        self.assertIn("Vraag één\nNog een regel".encode(), request.data)
        self.assertEqual("POST", request.get_method())
        self.assertEqual("Bearer " + token(), request.get_header("Authorization"))

    def test_auth_failure_does_not_echo_server_or_token(self):
        client = chat.Client(token())
        error = urllib.error.HTTPError("https://example.org", 401, "secret", {}, io.BytesIO(b"sensitive-server-body"))
        with patch.object(client.opener, "open", side_effect=error):
            with self.assertRaises(chat.ChatError) as caught:
                client.conversations()
        self.assertNotIn("sensitive", str(caught.exception))
        self.assertNotIn(token(), str(caught.exception))

    def test_redirect_is_not_followed(self):
        self.assertIsNone(chat.NoRedirect().redirect_request(None, None, 302, "", {}, "https://elsewhere.org"))

    def test_unknown_conversation_never_sends_a_message(self):
        client = chat.Client(token())
        with patch.object(client, "request", side_effect=chat.ChatError("not found")) as request:
            with self.assertRaises(chat.ChatError):
                client.chat("test", "missing")
        self.assertEqual(1, request.call_count)
        self.assertEqual(("/api/v1/assistant/conversations/missing",), request.call_args.args)

    def test_submit_once_and_then_poll_existing_job(self):
        client = chat.Client(token())
        results = [{"conversationId": "existing"}, {"jobId": "one"}, {"status": "RUNNING"}, {"status": "DONE", "reply": "Klaar"}]
        with patch.object(client, "request", side_effect=results) as request, patch.object(chat.time, "sleep"):
            result = client.chat("test", "existing", wait=10)
        self.assertEqual("DONE", result["status"])
        writes = [call for call in request.call_args_list if len(call.args) > 1]
        self.assertEqual(1, len(writes))
        self.assertEqual("existing", writes[0].args[1]["conversationId"])

    def test_default_submission_returns_job_without_long_wait(self):
        client = chat.Client(token())
        with patch.object(client, "request", return_value={"jobId": "one"}) as request:
            self.assertEqual({"jobId": "one"}, client.chat("test"))
            request.assert_called_once()


if __name__ == "__main__":
    unittest.main()
