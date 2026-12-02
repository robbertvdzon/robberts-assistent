# Tijdelijke MCP-verbindingstest

Doel: aantonen of Robberts ChatGPT-account een eigen MCP-tool kan gebruiken op de
website, Pixel-app en eventueel Voice. Deze proef staat los van de backend en de
MCP-server die een andere agent bouwt.

De enige tool `test_connection` geeft een willekeurige bewijswaarde, tijd en
proefinstantie terug. Er is geen toegang tot bestanden, bankgegevens, databases,
terminal, Codex, Claude of productie. Daarom heeft deze openbare synthetische
proef geen OAuth nodig. Een succesvolle proef zonder OAuth bewijst nog niet dat
de definitieve OAuth-koppeling werkt; die moet afzonderlijk getest worden.

Benodigd: Python en `uv`, MCP Python SDK 2.3.0, en voor externe bereikbaarheid
bijvoorbeeld een tijdelijke Cloudflare Tunnel. Geen permanente service nodig.

```sh
cloudflared tunnel --url http://127.0.0.1:8788 --no-autoupdate
# Neem de geretourneerde hostname over, zonder https://:
RA_PROBE_PUBLIC_HOST=voorbeeld.trycloudflare.com uv run --python 3.14 --with 'mcp==2.3.0' python server.py
```

Voeg in ChatGPT een eigen MCP-server toe met de HTTPS-URL van de tunnel gevolgd
door `/mcp`, zonder authenticatie. Laat ChatGPT expliciet de tool aanroepen.
Een nieuw teruggegeven `proof` moet overeenkomen met een regel in
`/tmp/robberts-mcp-probe-calls.jsonl`. Alleen het kunnen toevoegen van de server
of ontdekken van tools bewijst geen geslaagde aanroep.

Vermeld het testkanaal bij de aanroep: `chatgpt-web`, `pixel-app` of `pixel-voice`.
De proefserver kan niet zelf bewijzen welk apparaat de ChatGPT-client gebruikt;
dat kanaal moet tijdens de betreffende test worden gekozen.

De URL werkt alleen zolang server en tunnel op deze laptop draaien. Na afloop
beide processen stoppen en de proefkoppeling uit ChatGPT verwijderen. Geen
gevoelige functies aan deze publieke proefserver toevoegen.

## Uitkomst van de eerste proef, 2 december 2026

- De externe HTTPS-verbinding en MCP-handshake werken met de officiële Python-client.
- In Robberts eigen ChatGPT-account kon de server via Plugins → Toevoegen →
  Aangepaste MCP-server toevoegen als **Robberts MCP-proef** worden verbonden.
- ChatGPT op de website heeft `test_connection(channel="chatgpt-web")` uitgevoerd.
  De ontvangen `proof` was `B88F4109`, met servertijd
  `2026-12-02T20:28:47.013303+00:00`. Beide komen overeen met het serverlog.
- Het testgesprek staat op
  `https://chatgpt.com/c/6b107f69-aac4-83ed-831e-e400e7a2a6d4`.
- Pixel-app en Pixel-Voice zijn nog **niet** aangetoond. Daarvoor moet een nieuwe
  aanroep vanuit de betreffende app/Voice-sessie in het log verschijnen. Het openen
  van het webgesprek op de telefoon bewijst geen nieuwe toolaanroep.
- OAuth en toegang tot de echte assistent zijn met deze proef niet getest.

Het actuele tijdelijke HTTPS-endpoint is alleen bedoeld voor deze begeleide
sessie. Gebruik het niet als productieadres. Het aanmaken van de proefplugin
heeft geen productieapplicatie of Desktop Commander aangepast.
