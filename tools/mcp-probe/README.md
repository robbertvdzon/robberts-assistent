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
- Robbert heeft de Pixel-app getest. De nieuwe aanroep met kanaal `pixel-app`
  staat in het serverlog met bewijswaarde `F99E2BB1` om `20:35:40 UTC`.
  Pixel-Voice is nog niet aangetoond.
- OAuth en toegang tot de echte assistent zijn met deze proef niet getest.

Het actuele tijdelijke HTTPS-endpoint is alleen bedoeld voor deze begeleide
sessie. Gebruik het niet als productieadres. Het aanmaken van de proefplugin
heeft geen productieapplicatie of Desktop Commander aangepast.

## Afzonderlijke OAuth-protocolproef

`oauth_server.py` draait los op poort 8789 en biedt uitsluitend
`test_oauth_connection` met scope `probe:read`. De toestemming geldt voor een
synthetische testgebruiker. Dit is **geen echte login of productie-autorisatie**;
sluit hier geen bankgegevens, bestanden of opdrachten op aan.

```sh
cloudflared tunnel --url http://127.0.0.1:8789 --no-autoupdate
RA_PROBE_OAUTH_BASE_URL=https://voorbeeld.trycloudflare.com uv run --python 3.14 --with 'mcp==2.3.0' python oauth_server.py
uv run --python 3.14 --with 'mcp==2.3.0' --with httpx python -m unittest discover -s . -p 'test_oauth.py'
```

Voer deze commando's uit vanuit deze map. Voeg het HTTPS-adres met `/mcp` toe
aan ChatGPT met OAuth en dynamische clientregistratie (DCR). De metadata wordt
automatisch ontdekt; de enige scope is `probe:read`. Geef op het proefscherm
testtoestemming en laat ChatGPT de tool daadwerkelijk aanroepen. Vergelijk de
ontvangen proof met `/tmp/robberts-mcp-oauth-calls.jsonl`.

De tien tests controleren onder meer PKCE, eenmalige codes, clientbinding,
scope- en resourcecontrole, CSRF, vervaldatums, clientsecretcontrole,
refreshrotatie en intrekking. Browsergedrag wordt daarnaast handmatig getest:
de referrerpolicy moet de Origin-header behouden en de CSP moet de vaste
ChatGPT-callbackdomeinen bij formulierredirects toestaan.

Clients, toestemming en tokens staan alleen in het geheugen. Een herstart
verwijdert dus ook de DCR-client; een reeds gemaakte ChatGPT-plug-in kan dan
een onbekende client-ID hebben. Maak voor deze tijdelijke proef een nieuwe
registratie. Voor productie zijn een vaste URL, echte accountlogin, duurzame
client/grant-opslag, scope-autorisatie en verdere beveiliging nodig.

Access tokens verlopen na 15 minuten, refresh tokens na een uur. De auditregels
bevatten alleen synthetische testresultaten. Stop na afloop de OAuth-server en
tunnel en verwijder de tijdelijke koppelingen uit ChatGPT.

### Aangetoonde OAuth-uitkomst, 2 december 2026

- ChatGPT ontdekte de OAuth-metadata en registreerde via DCR een client.
- De testtoestemming en PKCE-tokenuitwisseling zijn vanuit de browser voltooid.
- De plug-in **Robberts OAuth-proef 2** heeft vanuit ChatGPT de tool aangeroepen.
  Zowel ChatGPT als het serverauditlog geven `proof=28E6C3AA`,
  `server_time=2026-12-02T20:54:23.547728+00:00` en `oauth=true`.
- Gesprek: https://chatgpt.com/c/6b108579-142c-83ed-a585-d5f0993c2957
- Robbert heeft dezelfde OAuth-koppeling vanuit de Pixel-app gebruikt. De nieuwe
  aanroep staat in het serverauditlog met `channel=pixel-app`, `proof=3F7C776A`,
  `server_time=2026-12-02T20:56:26.474338+00:00` en `oauth=true`.
  Voice en echte gebruikerslogin zijn nog niet aangetoond.
- Eerdere niet-afgeronde proefregistraties kunnen nog in ChatGPT staan;
  gebruik alleen **Robberts OAuth-proef 2** voor de volgende proef.
