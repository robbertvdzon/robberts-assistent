"""Afzonderlijke OAuth-proef: echte protocolcontrole, uitsluitend synthetische testtoestemming."""
import html
import os
import secrets
from urllib.parse import urlsplit

from mcp.server.auth.middleware.auth_context import get_access_token
from mcp.server.auth.settings import AuthSettings, ClientRegistrationOptions, RevocationOptions
from mcp.server.mcpserver import MCPServer
from mcp.server.transport_security import TransportSecuritySettings
from mcp.types import ToolAnnotations
from starlette.requests import Request
from starlette.responses import HTMLResponse, RedirectResponse, PlainTextResponse

from probe_auth import ProbeOAuth, SCOPE
from server import test_connection


def make_server(base_url):
    provider = ProbeOAuth(base_url)
    server = MCPServer(
        name="robberts-mcp-oauth-proef", title="Robberts MCP OAuth-proef", version="0.1.0",
        description="OAuth-verbindingstest. Alleen testcode en servertijd; geen persoonlijke gegevens of computerfuncties.",
        auth_server_provider=provider,
        auth=AuthSettings(
            issuer_url=base_url,
            resource_server_url=provider.resource,
            required_scopes=[SCOPE],
            validate_token_resource=True,
            client_registration_options=ClientRegistrationOptions(enabled=True, valid_scopes=[SCOPE], default_scopes=[SCOPE]),
            revocation_options=RevocationOptions(enabled=True),
        ),
    )

    @server.tool(
        name="test_oauth_connection",
        description="Test deze met OAuth beveiligde MCP-verbinding. Gebruik channel='pixel-app', 'pixel-voice' of 'chatgpt-web'. Geef de werkelijk ontvangen proof terug. Alleen synthetische testdata; geen bank, bestanden of codeopdrachten.",
        annotations=ToolAnnotations(read_only_hint=True, destructive_hint=False, idempotent_hint=True, open_world_hint=False),
    )
    async def test_oauth_connection(channel: str = "unknown") -> dict:
        token = get_access_token()
        if token is None or token.resource != provider.resource or SCOPE not in token.scopes:
            raise ValueError("OAuth-toegang ontbreekt")
        if channel not in {"pixel-app", "pixel-voice", "chatgpt-web", "local-check", "unknown"}:
            raise ValueError("Onbekend testkanaal")
        result = test_connection(channel)
        result.update({"oauth": True, "scope": SCOPE, "identity": "synthetic-probe-user"})
        # Apart OAuth-bewijs loggen zonder tokens, codes, clientsecrets of gebruikersgegevens.
        import json
        fd = os.open("/tmp/robberts-mcp-oauth-calls.jsonl", os.O_CREAT | os.O_APPEND | os.O_WRONLY, 0o600)
        with os.fdopen(fd, "a") as stream:
            stream.write(json.dumps(result) + "\n")
        return result

    security_headers = {"Cache-Control": "no-store", "Referrer-Policy": "strict-origin-when-cross-origin",
        "X-Frame-Options": "DENY", "X-Content-Type-Options": "nosniff",
        "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; form-action 'self' https://chatgpt.com https://chat.openai.com; base-uri 'none'; frame-ancestors 'none'"}

    @server.custom_route("/consent", methods=["GET", "POST"])
    async def consent(request: Request):
        provider.cleanup()
        if request.method == "POST":
            if request.headers.get("origin") != provider.base_url:
                return PlainTextResponse("Origin geweigerd", status_code=403, headers=security_headers)
            form = await request.form()
            request_id, csrf = str(form.get("request", "")), str(form.get("csrf", ""))
            cookie = request.cookies.get("probe_consent", "")
            if not cookie or not secrets.compare_digest(cookie, csrf):
                return PlainTextResponse("Ongeldige bevestiging", status_code=403, headers=security_headers)
            try:
                target = provider.finish(request_id, csrf, str(form.get("decision", "deny")))
            except Exception:
                return PlainTextResponse("Verzoek verlopen of ongeldig. Begin opnieuw vanuit ChatGPT.", status_code=400, headers=security_headers)
            response = RedirectResponse(target, status_code=303, headers=security_headers)
            response.delete_cookie("probe_consent", path="/consent", secure=True, httponly=True, samesite="strict")
            return response
        request_id = request.query_params.get("request", "")
        pending = provider.pending.get(request_id)
        if not pending:
            return PlainTextResponse("Verzoek verlopen. Begin opnieuw vanuit ChatGPT.", status_code=400, headers=security_headers)
        client = provider.clients[pending["client_id"]]
        name = html.escape(client.client_name or "ChatGPT")
        body = f'''<!doctype html><html lang="nl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>Robberts MCP OAuth-proef</title><style>body{{font:18px system-ui;max-width:620px;margin:50px auto;padding:24px;background:#171717;color:#eee}}button{{font:inherit;padding:12px;margin:6px;cursor:pointer}}code{{background:#333;padding:4px}}</style></head>
<body><main><h1>Robberts MCP OAuth-proef</h1><p><strong>{name}</strong> vraagt toestemming voor <code>probe:read</code>.</p>
<p>Hiermee mag ChatGPT alleen een willekeurige testcode en de servertijd ophalen.</p>
<p>Deze proef geeft geen toegang tot bankgegevens, bestanden, terminal, Codex, Claude of je echte assistent.</p>
<p>Dit is uitsluitend een OAuth-protocolproef met een synthetische testgebruiker. Er is hier geen echte Google-login of persoonscontrole.</p>
<form method="post" action="/consent"><input type="hidden" name="request" value="{html.escape(request_id)}">
<input type="hidden" name="csrf" value="{html.escape(pending['csrf'])}">
<button type="submit" name="decision" value="allow">Testtoestemming geven</button>
<button type="submit" name="decision" value="deny">Weigeren</button></form></main></body></html>'''
        response = HTMLResponse(body, headers=security_headers)
        response.set_cookie("probe_consent", pending["csrf"], max_age=300, path="/consent", secure=True, httponly=True, samesite="strict")
        return response

    return server, provider


if __name__ == "__main__":
    base = os.environ["RA_PROBE_OAUTH_BASE_URL"].rstrip("/")
    host = urlsplit(base).netloc
    assert urlsplit(base).scheme == "https"
    server, _ = make_server(base)
    server.run(transport="streamable-http", host="127.0.0.1", port=8789,
        stateless_http=True, json_response=True, max_request_body_size=16384,
        transport_security=TransportSecuritySettings(allowed_hosts=[host, "127.0.0.1:8789"],
            allowed_origins=[base, "https://chatgpt.com", "https://chat.openai.com"]))
