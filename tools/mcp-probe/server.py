"""Tijdelijke MCP-connectiviteitsproef. Geen applicatiedata of uitvoerfuncties."""
import json
import os
import secrets
from datetime import datetime, timezone
from pathlib import Path
from typing import Literal

from mcp.server.mcpserver import MCPServer
from mcp.server.transport_security import TransportSecuritySettings
from mcp.types import ToolAnnotations

INSTANCE = secrets.token_hex(6)
AUDIT = Path(os.environ.get("RA_PROBE_AUDIT", "/tmp/robberts-mcp-probe-calls.jsonl"))
HOST = os.environ.get("RA_PROBE_PUBLIC_HOST", "localhost")

server = MCPServer(
    name="robberts-assistent-verbindingstest",
    title="Robberts MCP-verbindingstest",
    description="Een tijdelijke proef die uitsluitend een testcode en servertijd teruggeeft. Geen toegang tot persoonlijke gegevens, bestanden, terminal of andere apps.",
    version="0.1.0",
)


@server.tool(
    name="test_connection",
    description="Controleer of ChatGPT deze MCP-server echt kan bereiken. Gebruik channel='pixel-app' op de Pixel, 'pixel-voice' bij een gesproken test, of 'chatgpt-web' op de website. Geef de ontvangen proof en server_time terug aan Robbert. Deze functie leest geen persoonlijke gegevens en kan geen opdrachten uitvoeren.",
    annotations=ToolAnnotations(read_only_hint=True, destructive_hint=False, idempotent_hint=True, open_world_hint=False),
)
def test_connection(
    channel: Literal["pixel-app", "pixel-voice", "chatgpt-web", "local-check", "unknown"] = "unknown",
) -> dict:
    result = {
        "connected": True,
        "instance": INSTANCE,
        "channel": channel,
        "proof": secrets.token_hex(4).upper(),
        "server_time": datetime.now(timezone.utc).isoformat(),
        "access": "Alleen deze openbare verbindingstest; geen applicatie- of computertoegang.",
    }
    AUDIT.parent.mkdir(parents=True, exist_ok=True)
    fd = os.open(AUDIT, os.O_CREAT | os.O_APPEND | os.O_WRONLY, 0o600)
    with os.fdopen(fd, "a") as stream:
        stream.write(json.dumps(result) + "\n")
    return result


if __name__ == "__main__":
    server.run(
        transport="streamable-http",
        host="127.0.0.1",
        port=8788,
        json_response=True,
        stateless_http=True,
        max_request_body_size=16384,
        transport_security=TransportSecuritySettings(
            allowed_hosts=["127.0.0.1:8788", "localhost:8788", HOST],
            allowed_origins=["https://" + HOST, "https://chatgpt.com", "https://chat.openai.com"],
        ),
    )
