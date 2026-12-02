#!/usr/bin/env python3
"""Lokale, beperkte CLI voor Desktop Commander. Alleen Python-standaardbibliotheek."""
import argparse
import base64
import getpass
import json
import os
from pathlib import Path
import re
import stat
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
import webbrowser

BASE_URL = "https://robberts-assistent.vdzonsoftware.nl"
SESSION_FILE = Path.home() / ".config/robberts-assistent/desktop-session.json"


class ChatError(Exception):
    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        # Een sessie-token mag nooit via een redirect bij een andere host belanden.
        return None


class Client:
    def __init__(self, token, base_url=BASE_URL):
        self.token = token
        self.base_url = base_url.rstrip("/")
        url = urllib.parse.urlsplit(self.base_url)
        if url.scheme != "https" or url.username or url.password or url.query or url.fragment:
            raise ChatError("De API vereist een HTTPS-adres zonder credentials of query.")
        self.opener = urllib.request.build_opener(NoRedirect())

    def request(self, path, fields=None, json_body=None):
        if not path.startswith("/api/v1/assistant/") and path not in (
            "/api/v1/auth/desktop-pair", "/api/v1/auth/desktop-pair/poll"
        ):
            raise ChatError("Dit commando geeft uitsluitend toegang tot de assistent-chat.")
        headers = {"Accept": "application/json"}
        if self.token:
            headers["Authorization"] = "Bearer " + self.token
        body = None
        if json_body is not None:
            body = json.dumps(json_body).encode()
            headers["Content-Type"] = "application/json"
        if fields is not None:
            boundary = "ra-" + uuid.uuid4().hex
            body = b"".join(
                ("--" + boundary + '\r\nContent-Disposition: form-data; name="' + key +
                 '"\r\n\r\n' + value + "\r\n").encode("utf-8")
                for key, value in fields.items()
            ) + ("--" + boundary + "--\r\n").encode()
            headers["Content-Type"] = "multipart/form-data; boundary=" + boundary
        request = urllib.request.Request(self.base_url + path, data=body, headers=headers)
        try:
            with self.opener.open(request, timeout=60) as response:
                return json.load(response)
        except urllib.error.HTTPError as error:
            # Geen ruwe serverbody: die kan persoonlijke gegevens of geheimen bevatten.
            if error.code in (401, 403):
                raise ChatError("Toegang geweigerd of sessie verlopen. Log opnieuw in; geen rechten omzeilen.") from None
            raise ChatError("API-aanroep mislukt (HTTP " + str(error.code) + ").") from None
        except (urllib.error.URLError, TimeoutError, OSError):
            raise ChatError("API niet bereikbaar. Een verstuurd bericht niet automatisch opnieuw versturen.") from None
        except (ValueError, UnicodeError):
            raise ChatError("De API gaf geen geldig JSON-antwoord.") from None

    def conversations(self, limit=20):
        return self.request("/api/v1/assistant/conversations?" + urllib.parse.urlencode({"limit": limit}))

    def conversation(self, conversation_id):
        return self.request("/api/v1/assistant/conversations/" + identifier(conversation_id))

    def job(self, job_id):
        return self.request("/api/v1/assistant/chat/jobs/" + identifier(job_id))

    def chat(self, message, conversation_id=None, wait=0):
        fields = {"message": message}
        if conversation_id:
            # De backend maakt bij een onbekend id anders stilzwijgend een nieuw gesprek.
            self.conversation(conversation_id)
            fields["conversationId"] = conversation_id
        started = self.request("/api/v1/assistant/chat/async", fields)
        job_id = started["jobId"]
        if wait <= 0:
            return started
        deadline = time.monotonic() + wait
        while time.monotonic() < deadline:
            result = self.job(job_id)
            if result.get("status") in ("DONE", "FAILED"):
                return result
            time.sleep(min(2, max(0, deadline - time.monotonic())))
        return {"jobId": job_id, "status": "RUNNING", "note": "Vraag later de status op met job; stuur hetzelfde bericht niet opnieuw."}


def identifier(value):
    if not re.fullmatch(r"[A-Za-z0-9_-]{1,160}", value):
        raise ChatError("Ongeldig gesprek- of job-id.")
    return value


def token_expiry(token):
    try:
        raw = base64.urlsafe_b64decode(token + "=" * (-len(token) % 4)).decode()
        parts = raw.split(":")
        if len(parts) == 4 and parts[2] == "assistant-chat":
            identity, expiry, _, signature = parts
        elif len(parts) == 3:
            identity, expiry, signature = parts
        else:
            raise ValueError()
        if not identity or not re.fullmatch(r"[a-f0-9]{64}", signature):
            raise ValueError()
        expiry = int(expiry)
        if expiry <= time.time():
            raise ValueError()
        return expiry
    except (ValueError, UnicodeError):
        raise ChatError("Geen geldig, niet-verlopen applicatiesessie-token.") from None


def save_session(token, session_file=SESSION_FILE):
    expires = token_expiry(token)
    # Valideer vóór het opslaan met uitsluitend een leesactie.
    Client(token).conversations(1)
    session_file.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    os.chmod(session_file.parent, 0o700)
    fd, temporary = tempfile.mkstemp(prefix=".session-", dir=session_file.parent)
    try:
        with os.fdopen(fd, "w") as stream:
            json.dump({"token": token, "expiresAt": expires}, stream)
        os.chmod(temporary, 0o600)
        os.replace(temporary, session_file)
    finally:
        if os.path.exists(temporary):
            os.unlink(temporary)
    return expires


def load_session(session_file=SESSION_FILE):
    try:
        mode = session_file.stat().st_mode
        if stat.S_IMODE(mode) & 0o077:
            raise ChatError("Sessiebestand is te ruim leesbaar; voer chmod 600 uit op het sessiebestand.")
        token = json.loads(session_file.read_text())["token"]
    except (OSError, KeyError, ValueError):
        raise ChatError("Nog niet aangemeld. Gebruik connect om via Google te koppelen; plak geen tokens in ChatGPT.") from None
    token_expiry(token)
    return token


def connect(no_browser=False):
    client = Client("")
    started = client.request("/api/v1/auth/desktop-pair", json_body={})
    code = started["code"]
    url = BASE_URL + "/api/v1/auth/desktop-login?" + urllib.parse.urlencode({"code": code})
    print("Controleer deze koppelcode in de browser: " + code, file=sys.stderr, flush=True)
    print("Meld je normaal aan via Google en bevestig de koppeling:\n" + url, file=sys.stderr, flush=True)
    if not no_browser:
        webbrowser.open(url)
    deadline = time.monotonic() + min(started["expiresIn"], 600)
    while time.monotonic() < deadline:
        result = client.request("/api/v1/auth/desktop-pair/poll", json_body={"deviceSecret": started["deviceSecret"]})
        if result.get("status") == "CONNECTED":
            return {"connected": True, "expiresAt": save_session(result["token"]), "scope": "assistant-chat"}
        time.sleep(2)
    raise ChatError("Koppelverzoek verlopen. Start connect opnieuw.")


def main(argv=None):
    parser = argparse.ArgumentParser(description="Robberts-assistent-chat via Desktop Commander")
    sub = parser.add_subparsers(dest="command", required=True)
    pair = sub.add_parser("connect", help="Koppel via gewone Google-login, zonder tokens te kopiëren")
    pair.add_argument("--no-browser", action="store_true", help="Toon de koppel-URL zonder browser te openen")
    login = sub.add_parser("login", help="Importeer een gewone applicatiesessie; token wordt niet getoond")
    login.add_argument("--token-stdin", action="store_true", help="Lees token uit stdin i.p.v. verborgen invoer")
    sub.add_parser("logout", help="Verwijder uitsluitend de lokale sessiekopie")
    sub.add_parser("status", help="Test de verbinding zonder gespreksinhoud af te drukken")
    conversations = sub.add_parser("conversations", help="Lijst gesprekken op")
    conversations.add_argument("--limit", type=int, default=20, choices=range(1, 101), metavar="1-100")
    conversation = sub.add_parser("conversation", help="Lees één gesprek")
    conversation.add_argument("id")
    chat = sub.add_parser("chat", help="Stuur een expliciete gebruikersopdracht; kan wijzigingen veroorzaken")
    chat.add_argument("--conversation", help="Bestaand gesprek-id; ontbrekend = nieuw gesprek")
    chat.add_argument("--wait", type=int, default=0, choices=range(0, 301), metavar="0-300")
    chat.add_argument("--message-stdin", action="store_true", required=True, help="Lees het bericht uit stdin")
    job = sub.add_parser("job", help="Lees de status/het antwoord van een verstuurd bericht")
    job.add_argument("id")
    args = parser.parse_args(argv)
    try:
        if args.command == "connect":
            result = connect(args.no_browser)
        elif args.command == "login":
            token = sys.stdin.read().strip() if args.token_stdin else getpass.getpass("Applicatiesessie (verborgen, geen AI/debug-token): ").strip()
            result = {"connected": True, "expiresAt": save_session(token)}
        elif args.command == "logout":
            SESSION_FILE.unlink(missing_ok=True)
            result = {"localSessionRemoved": True}
        else:
            client = Client(load_session())
            if args.command == "status":
                client.conversations(1)
                result = {"connected": True, "scope": "CLI voor gesprekken lezen en berichten sturen"}
            elif args.command == "conversations":
                result = client.conversations(args.limit)
            elif args.command == "conversation":
                result = client.conversation(args.id)
            elif args.command == "job":
                result = client.job(args.id)
            else:
                message = sys.stdin.read().strip()
                if not message:
                    raise ChatError("Een leeg bericht wordt niet verstuurd.")
                result = client.chat(message, args.conversation, args.wait)
        print(json.dumps(result, ensure_ascii=False, indent=2))
        return 0
    except (ChatError, KeyboardInterrupt) as error:
        print(json.dumps({"error": str(error) or "Afgebroken; controleer jobstatus voordat je opnieuw verstuurt."}, ensure_ascii=False), file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
