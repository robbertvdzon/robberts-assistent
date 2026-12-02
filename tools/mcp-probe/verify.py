"""Controleer de publieke proef met de officiële MCP-client; nooit appdata gebruiken."""
import asyncio
import json
import sys

from mcp import ClientSession
from mcp.client.streamable_http import streamable_http_client


async def verify(url):
    async with streamable_http_client(url) as (read, write, *_):
        async with ClientSession(read, write) as session:
            initialized = await session.initialize()
            listed = await session.list_tools()
            assert [tool.name for tool in listed.tools] == ["test_connection"], "Onverwachte functies gepubliceerd"
            assert listed.tools[0].annotations.read_only_hint is True
            schema = listed.tools[0].input_schema
            assert set(schema["properties"]) == {"channel"}, "Onverwachte invoerparameters"
            result = await session.call_tool("test_connection", {"channel": "local-check"})
            assert not result.is_error
            data = json.loads(result.content[0].text)
            assert data["connected"] is True and data["channel"] == "local-check"
            assert len(data["proof"]) == 8
            denied = await session.call_tool("read_file", {"path": "/etc/passwd"})
            assert denied.is_error, "Bestandstoegang mag niet bestaan"
            print(json.dumps({"server": initialized.server_info.name, "only_public_probe": True,
                              "proof": data["proof"], "file_tool_unavailable": True}, ensure_ascii=False))


if __name__ == "__main__":
    asyncio.run(verify(sys.argv[1]))
