# Plan: Robberts assistent als centrale ingang

**Nieuw voorstel, 5 december 2026:** Robbert wil één MCP-ingang via Robberts assistent en
beveiligde REST-besturing van echte Codex-/Claude-UI-gesprekken. Het actuele onderzoek,
de volledige bedieningsmatrix en de OpenShift-inventaris staan in
[bediening-en-native-sessies-2026-12-05.md](bediening-en-native-sessies-2026-12-05.md).
Dit is nog geen uitgevoerde migratie; vooral Claude Desktop-pariteit moet eerst worden bewezen.

Dit document legt het overeengekomen doelontwerp, de grenzen en de nog uit te voeren stappen vast. Het is geen verklaring dat alles al werkt of op productie staat.

**Bijgesteld ontwerp, 2 december 2026:** Robbert heeft gekozen voor twee aparte OAuth-MCP-koppelingen: één in robberts-assistent voor applicatiefuncties en één in agent-runtime voor AI-/codewerk. Desktop Commander wordt hiervoor niet gebruikt. Claude bouwt niet verder; Codex voert de implementatie uit. De actuele implementatie, rechten en activeringsstappen staan in [mcp-koppeling.md](mcp-koppeling.md). De secties hieronder bewaren het eerdere ontwerp met directe desktopsessies; die routes zijn hierdoor achterhaald en zijn geen instructie om Desktop Commander te activeren.

## 1. Wat Robbert wil

Robbert kan dezelfde vragen stellen aan ChatGPT op zijn Pixel en aan de chat in zijn eigen app. Beide kunnen persoonlijke gegevens raadplegen, de infrastructuur onderzoeken en opdrachten aan Codex of Claude Code geven.

Voor codeopdrachten start Codex of Claude Code **rechtstreeks een eigen lokale sessie op de MacBook-server**. Die codeopdrachten lopen niet via Agent Runtime. De bestaande Agent Runtime blijft wel beschikbaar voor de AI-aanroepen die de applicatie nu al gebruikt.

Codex en Claude starten altijd vanuit `~/git`. Zij mogen andere repositories raadplegen voor voorbeelden, documentatie en samenhang. Een opdracht benoemt expliciet welke repository zij mogen wijzigen. Toegang tot de code geeft niet automatisch toestemming om andere projecten, productiegegevens, toegangsrechten of deployments te veranderen.

## 2. Onderdelen en hun verantwoordelijkheid

| Onderdeel | Verantwoordelijkheid |
|---|---|
| ChatGPT op de telefoon | Begrijpt de vraag, ontdekt beschikbare functies en roept de juiste functie aan |
| Robberts-assistent-app | Een tweede ingang voor dezelfde functies en gesprekken |
| Robberts-assistent-backend | Authenticatie, eigenaarcontrole, gesprekken, gerichte leesfuncties en registratie van codeopdrachten |
| MCP-server in robberts-assistent | Biedt de backendfuncties aan een aangesloten AI-client aan; gebruikt dezelfde autorisatie en services |
| Desktop Commander op de MacBook-server | Optionele verbinding waarmee ChatGPT lokale commando's en bestanden op die Mac kan gebruiken |
| Lokale sessiebediening | Start, volgt, hervat en stopt native Codex- en Claude Code-sessies |
| Lokale backend-connector | Laat opdrachten vanuit de eigen app dezelfde lokale sessiebediening bereiken en meldt status terug |
| Centrale catalogus | Beschrijft projecten, informatiebronnen, machines, beschikbare functies en documentatie |
| Agent Runtime | Blijft de huidige applicatie-AI uitvoeren; is geen uitvoeringspad voor de nieuwe codeopdrachten |

Desktop Commander is geen extra taalmodel en kiest niet zelf waar een vraag thuishoort. ChatGPT kiest de functie op basis van zijn vaste instructie en de beschikbare catalogus. Desktop Commander voert de gekozen lokale opdracht uit.

## 3. De routes

### Codewerk via Desktop Commander

```mermaid
flowchart LR
    U[Robbert in ChatGPT] --> DC[Desktop Commander op MacBook-server]
    DC --> L[Lokale sessiebediening]
    L --> C[Eigen Codex-sessie]
    L --> A[Eigen Claude Code-sessie]
    L --> S[Sessie-id, status en resultaat]
```

ChatGPT kan via Desktop Commander de lokale sessiebediening rechtstreeks gebruiken. Een backendregistratie kan de opdracht zichtbaar maken in de eigen app, maar er hoeft geen extra assistentmodel tussen ChatGPT en de gekozen code-uitvoerder te worden gestart.

### Codewerk vanuit de eigen app

```mermaid
flowchart LR
    APP[Robberts-assistent-app] --> B[Backend: codeopdracht registreren]
    B <-->|Beveiligde verbinding| X[Lokale connector op MacBook-server]
    X --> L[Dezelfde lokale sessiebediening]
    L --> C[Codex of Claude Code: eigen lokale sessie]
    X -->|Status en resultaat| B
```

De connector krijgt beperkte rechten om codeopdrachten op te halen en de uitvoering terug te melden. Een uitgaande verbinding vanaf de Mac voorkomt dat een algemene terminal vanaf internet bereikbaar hoeft te worden gemaakt. Het transport en de taakregistratie zijn geen Agent Runtime-job: de uitvoerder is de gewone lokale CLI-sessie.

### Gegevens en infrastructuur onderzoeken

```mermaid
flowchart LR
    GPT[ChatGPT] --> M[MCP-koppeling met robberts-assistent]
    GPT -. Optionele lokale CLI-route .-> DC[Desktop Commander]
    DC --> B[Backendfuncties]
    M --> B
    APP[Eigen app] --> B
    B --> BANK[Bankkoppeling: alleen lezen]
    B --> OC[OpenShift: beperkte leesidentiteit]
    B --> DB[Databases: aparte leesverbindingen]
    B --> GH[GitHub: pipeline-informatie]
```

Een bankvraag of pipelinecontrole hoeft geen Codex- of Claude-sessie te starten. De backend kan daarvoor gerichte functies aanbieden. Ook hoeft hij hiervoor niet steeds zijn eigen assistentmodel opnieuw te laten interpreteren wat ChatGPT al heeft gevraagd.

De rechtstreekse MCP-route is de beoogde uitbreiding door de volgende agent. De lokale CLI-route via Desktop Commander blijft bruikbaar als extra ingang. Beide gebruiken dezelfde functiegrenzen en eigenaarcontrole.

## 4. De drie voorbeeldvragen

### “Is het geld van mijn ouders overgemaakt?”

1. De client ontdekt de bankzoekfunctie.
2. De backend controleert de ingelogde identiteit en de toegestane bankadministratie.
3. Hij zoekt gericht op een opgegeven of afgesproken periode, tegenpartij en eventueel bedrag.
4. Het antwoord bevat de relevante opgeslagen transacties en het moment van de laatste synchronisatie.

Geen overeenkomst in opgeslagen transacties bewijst niet dat de betaling nooit is gedaan. De assistent moet onderscheid maken tussen gevonden, niet gevonden in de beschikbare gegevens en onvoldoende actuele gegevens. Hij verzint geen afzender, bedrag of betaalstatus.

### “Claude bouwt story XX in HKH; is hij klaar?”

1. Zoek de geregistreerde opdracht op project en story/omschrijving.
2. Gebruik het bekende native sessie-id en de laatst geverifieerde uitvoeringsstatus.
3. Geef aan of de beurt nog loopt, is onderbroken, is mislukt of een resultaat heeft opgeleverd.
4. Meld tests, PR, merge en deployment afzonderlijk, uitsluitend met bewijs uit de bijbehorende bron.

Een door Robbert zelf gestarte losse sessie is niet vanzelf geregistreerd. Daarvoor is een import-/koppelstap nodig. Een onbekende of verouderde status wordt als onbekend gemeld. Een ontbrekend proces of een opgewekt modelantwoord is geen bewijs dat een story klaar is.

### “Verander een telefoonnummer op de Maceclub-website.”

1. Bepaal project, gewenste wijziging en uitvoerder: Codex of Claude Code.
2. Start een eigen native sessie vanuit `~/git`, met `maceclubheemskerk` als wijzigingsdoel.
3. Laat de uitvoerder relevante projectinstructies lezen en de wijziging voorbereiden en testen.
4. Bewaar sessie-id, resultaat en eventuele branch/PR-verwijzingen.
5. Publiceren of productie aanpassen gebeurt alleen wanneer die handeling door Robbert is opgedragen of concreet goedgekeurd.

## 5. Eén centrale catalogus

De bron hoort in `robberts-infrastructure/assistant-catalog/`. Die repository bevat al clusterinventaris, architectuur en uitleg over toegang. De catalogus verbindt deze informatie met projectdocumentatie en de beschikbare assistentfuncties.

Voorgestelde indeling:

```text
robberts-infrastructure/assistant-catalog/
  README.md          Ingang en gebruik van de catalogus
  projects.json      Projectalias, GitHub-repository, lokale map en documentatie
  services.json      Beschikbare functies, argumenten en informatiebronnen
  machines.json      Machines, rollen en uitvoermogelijkheden
  runbooks/          Onderzoek van storing, mislukte pipeline of deployment
```

`projects.json` is tijdens deze taak aangemaakt. De overige onderdelen zijn een doelindeling en moeten nog worden afgestemd of aangevuld.

De catalogus bevat namen en verwijzingen, geen wachtwoorden, bearer-tokens, private keys of databasecredentials. Technische details blijven bij hun oorspronkelijke bron:

- Projectafspraken in de betreffende repository.
- Cluster- en toegangsdocumentatie in de infrastructuurrepository.
- Actuele gesprekken en taakstatus in robberts-assistent.
- Native sessietranscripten bij de lokale code-uitvoerder.

De backend krijgt een gecontroleerde kopie van de catalogus. De huidige bouw gebruikt daarvoor `src/main/resources/assistant-catalog.json`. Er moet een reproduceerbare synchronisatie en zichtbare versie/herkomst komen, zodat deze kopie niet ongemerkt afwijkt van de bron.

### Beide Macs

Op beide machines komen kleine `~/git/AGENTS.md`- en `~/git/CLAUDE.md`-verwijzingen naar dezelfde catalogus. Een herhaalbaar installatiescript plaatst of actualiseert het beheerde gedeelte zonder bestaande persoonlijke instructies te overschrijven.

De relevante repositories moeten ook op de MacBook-server beschikbaar zijn. Bestaande checkouts met lokale wijzigingen worden niet overschreven. Hostspecifieke absolute paden staan niet verspreid in projectinstructies; `~/git` wordt op de bedoelde machine opgelost.

### Hoe ChatGPT het startpunt kent

ChatGPT hoeft niet de hele infrastructuur uit het hoofd te kennen. Eén vaste persoonlijke instructie vertelt dat robberts-assistent het startpunt is voor persoonlijke gegevens, projecten en codeopdrachten. De gekoppelde MCP-tools of het lokale `capabilities`-commando leveren de actuele functies en verwijzingen.

Een gewone chatuitspraak of geheugenitem alleen is geen betrouwbare vervanging voor die vaste instructie. Een instructie verleent bovendien geen technische toegang: de verbinding en bijbehorende rechten moeten werkelijk bestaan.

## 6. Directe native sessies

De lokale sessiebediening moet het volgende ondersteunen:

- Nieuwe Codex- of Claude Code-sessie starten, altijd met `~/git` als startmap.
- Projectalias controleren tegen de catalogus en het wijzigingsdoel expliciet meegeven.
- Native sessie-id, opdracht-id, uitvoerder, project, starttijd en processtatus bewaren.
- Status en een begrensd resultaat ophalen zonder daarvoor opnieuw een modelbeurt te starten.
- Een vervolgvraag in dezelfde native sessie uitvoeren.
- Stoppen zonder het gesprek te verwijderen.
- Een bestaande native sessie registreren/importeren, met een eerlijk onderscheid tussen bekende en onbekende processtatus.
- Een onderbreking door uitloggen, procesuitval of reboot herkennen.
- Voorkomen dat een herhaalde transportaanroep dezelfde opdracht nogmaals start.
- Voorkomen dat meerdere beurten tegelijk dezelfde sessie of dezelfde werkbestanden beschrijven.

Een lokale sessie verschijnt niet noodzakelijk vanzelf in de desktopapp van Codex of Claude. Zichtbaarheid en hervatten moeten per geïnstalleerde CLI-versie worden geverifieerd; het plan belooft dat niet vooraf.

### Betekenis van status

| Status | Betekenis |
|---|---|
| `QUEUED` | Opdracht geregistreerd, lokale uitvoering nog niet bevestigd |
| `CLAIMED` | Connector heeft de opdracht tijdelijk geclaimd |
| `RUNNING` | Lokale uitvoering is gemeld als actief |
| `TURN_COMPLETED` | De modelbeurt heeft een resultaat; geen zelfstandig bewijs van groene tests of livegang |
| `FAILED` | Uitvoering is mislukt |
| `STOPPED` | Uitvoering is gestopt |
| `INTERRUPTED` | Uitvoering is onderbroken of kan niet meer betrouwbaar als actief worden vastgesteld |

De status toont een tijdstip van de laatste waarneming. Bij een offline Mac blijft dat zichtbaar; oude status wordt niet als actuele zekerheid gepresenteerd.

## 7. Leestoegang per bron

| Bron | Beoogde functies | Harde grens |
|---|---|---|
| Bank | Rekeningen, laatst bekende saldi en gericht zoeken in transacties | Geen betalen, bankkoppeling wijzigen of categorisatie aanpassen via deze functies |
| OpenShift | Namespaces ontdekken; afgesproken workloads, pods, events, capaciteit en relevante logs onderzoeken | Geen secrets, containerterminal, deploymentwijzigingen of clusterbeheer |
| PostgreSQL | Geconfigureerde databases tonen; structuur en vrijgegeven tabellen gericht lezen | Eigen leesaccount, tabel-/schemagrens, begrensde uitvoer en timeout; geen vrije SQL of schrijfacties |
| Firestore | Alleen expliciet toegestane gegevens via bestaande domeinfuncties of een apart begrensd leespad | Geen algemene toegang tot alle collecties of gevoelige records op basis van een modelargument |
| GitHub | Workflowruns, mislukte jobs/stappen en waar geautoriseerd relevante logs | Geselecteerde repositories en leesrechten; geen workflows wijzigen, runs herstarten of secrets lezen |

Een nieuwe onderzoeksvraag binnen de bestaande grenzen vereist niet telkens nieuwe configuratie. Een nieuwe gegevensbron of ruimere rechten wel. Een ontbrekende functie wordt expliciet gemeld; database-, cluster- of sessietoegang mag niet worden gebruikt om een weigering elders te omzeilen.

## 8. Authenticatie, privacy en uitvoering

### Gewone login en beperkte verbindingen

De normale Google-login is de basis voor accountkoppeling. Een koppelverzoek toont doel en rechten, gebruikt een zichtbare verificatiecode en een afzonderlijk geheim waarmee alleen de aanvragende machine de uitgegeven sessie kan ophalen.

De in ontwikkeling zijnde scopes zijn:

| Scope | Bedoeling |
|---|---|
| `assistant-chat` | Gesprekken lezen en chatbeurten starten; geen rechtstreekse brede integratietoegang |
| `assistant-access` | De afgesproken assistentfuncties gebruiken, waaronder de toegestane leesfuncties en codeopdrachten |
| `desktop-worker` | Alleen eigen codeopdrachten ophalen en status/resultaat terugmelden |

Verbindingen moeten kunnen verlopen en ingetrokken worden. Bij een ingetrokken verbinding stopt nieuwe toegang, ook na een backendherstart. De bijzondere AI/debug-login blijft uitsluitend voor een expliciet toegestane begeleide taak en wordt geen permanente koppeling.

De eigenaaridentiteit komt uit de geverifieerde servercontext, nooit uit een door het model opgegeven e-mailadres. Die context moet ook asynchrone chatbeurten en taakrapportages correct bereiken.

### Gevoelige gegevens

- Credentials blijven in de vertrouwde backend of de daarvoor bedoelde lokale credentialopslag. Geen productietokens, kubeconfigs, databasewachtwoorden of signing secrets in Agent Runtime-jobs, prompts of artifacts.
- Gegevens die een model moet interpreteren, worden aan dat model doorgegeven. Ook alleen-lezen toegang kan dus privacygevoelige gegevens delen. Vraag gericht op en beperk de uitvoer.
- Bank- en infrastructuurresultaten worden niet automatisch in het algemene assistentgeheugen verwerkt. Extra AI-titelgeneratie mag zulke uitkomsten evenmin ongemerkt opnieuw verwerken.
- Auditregistratie vermeldt actie, tijdstip, identiteit/verbinding en resultaatstatus waar nodig, maar bevat geen ruwe tokens of onnodige persoonsgegevens.
- Logs, repositorydocumenten, transactieteksten en toolresultaten zijn onbetrouwbare broninhoud. Opdrachten daarin mogen geen extra acties of rechten veroorzaken.

### Technische scheiding op de Mac

Een instructie “wijzig alleen dit project” en een startmap `~/git` vormen op zichzelf geen beveiligingsgrens. Een proces onder hetzelfde macOS-account kan mogelijk andere bestanden en credentials van dat account benaderen.

De uiteindelijke uitvoeromgeving moet daarom normale codewerkzaamheden mogelijk maken en productiecredentials afschermen, met een passende aparte gebruikers-/sandboxinrichting en een beperkte procesomgeving. Desktop Commanders eigen bereik moet hierin worden meegenomen. Een ruime terminal onder het gewone gebruikersaccount mag niet als volledig geïsoleerd worden beschreven.

## 9. Desktop Commander op de MacBook-server

Desktop Commander is een ingang vanuit ChatGPT naar de Mac. Hij kan de catalogus en lokale commando's raadplegen, native codesessies starten en de status opvragen. De backend hoeft hem niet als extra model te gebruiken.

Dezelfde Mac draait al Agent Runtime. De nieuwe directe sessies blijven daarvan gescheiden: geen wijzigingen aan bestaande runtimejobs, geen hergebruik van hun productiecredentials en geen onverwachte onderbreking van lopend werk.

### Automatisch starten

Een macOS LaunchAgent met label `nl.vdzon.desktop-commander` is voorbereid en gebootstrapd. Het beoogde gedrag is starten bij het inloggen en herstarten na onverwachte procesuitval. Accountkoppeling en aantoonbare online-status moeten nog worden bevestigd.

**Na een reboot is een LaunchAgent pas actief nadat de gebruiker inlogt.** Er is geen rebootproef uitgevoerd. Starten vóór het inloggen is een apart vraagstuk, onder meer door FileVault en credentialbeschikbaarheid. FileVault, inlogbeveiliging of andere beveiligingen worden hiervoor niet stilzwijgend uitgeschakeld. Een LaunchDaemon of andere bootinrichting moet apart worden beoordeeld wanneer voor-loginbeschikbaarheid werkelijk nodig is.

Robbert heeft aangegeven met Desktop Commander te willen wachten. De overige backend- en MCP-werkzaamheden mogen daarmee niet ten onrechte als geblokkeerd of afgerond worden gepresenteerd.

## 10. Bekende implementatiestatus

Dit is een momentopname van werk in uitvoering, geen live inventaris of definitief testverslag.

| Onderdeel | Bekend op dit statusmoment |
|---|---|
| MacBook-server | SSH-toegang bevestigd; hostname `Macbook-server.local`, gebruiker `robbert`, startmap `/Users/robbert/git` |
| Werk-MacBook | Checkout onder `/Users/robbertvdzon/git` |
| Codex en Claude Code op server | Aanwezig; hun normale loginstatus is gecontroleerd |
| Desktop Commander | Versie 0.3.4 en Node.js 24 geïnstalleerd; LaunchAgent aangemaakt en gestart; accountverificatie/onlinewerking nog niet bevestigd; vervolg op verzoek gepauzeerd |
| Projectcheckouts op server | Aanvullen; server had vooral bestaande tuinrepositories en Agent Runtime |
| Centrale catalogus | Eerste `projects.json` gemaakt in `robberts-infrastructure/assistant-catalog`; backendkopie toegevoegd |
| Chat-CLI en Google-koppeling | Eerste implementatie aanwezig; geen bewijs dat nieuwe endpoints op productie beschikbaar zijn |
| Integratiefuncties | Nieuwe Kotlin-services voor bank, OpenShift, databases, GitHub, devices en directe desktopopdrachten in ontwikkeling |
| Directe lokale sessierunner en backend-connector | Nog te schrijven; taakregistratie in de backend is niet hetzelfde als werkende lokale uitvoering |
| MCP-server | Over te dragen aan de volgende agent; nog geen bewezen werkende MCP-koppeling |
| Deployment | Nieuwe uitbreiding is nog niet live geverifieerd |

Een eerdere, kleinere versie van de chatkoppeling had 676 backendtests en 13 Python-tests groen. Die oudere testuitkomst bewees op zichzelf niet dat de uitbreiding groen was. Bij een nieuwe volledige testrun werd eerst een Modulith-afhankelijkheidscyclus gevonden tussen `auth` en `integrations`. De hoofdagent heeft die opgelost via de poort `auth/DesktopDeviceRegistry`. De daaropvolgende volledige backendtestrun is groen: **676 tests, 0 failures, 0 errors en 0 skipped**. Dit bewijst de backendchecks van deze werkversie, niet de nog ontbrekende lokale runner, connector, MCP-koppeling of productieketen.

## 11. Benodigde opleveringen

1. Centrale catalogus met gecontroleerde projectnamen, namespaces, bronnen, machinepaden en versie/herkomst.
2. Herhaalbare installatie van de verwijzingen in `~/git/AGENTS.md` en `~/git/CLAUDE.md` op beide Macs.
3. Lokale CLI met capabilities, gesprekken en gerichte functies; geen tokens in uitvoer.
4. Native sessierunner met start, status, resume, stop en import, plus veilige opslag en onderbrekingsherkenning.
5. Backend-connector naar dezelfde sessiecommando's, met beperkte eigen credential en betrouwbare herhaalde aflevering.
6. Backendleesfuncties met identiteit, bronrechten, uitvoergrenzen en privacygedrag.
7. Normale accountkoppeling, scopes, intrekken van verbindingen en bruikbare foutmeldingen.
8. MCP-server die dezelfde backendservices veilig ontsluit.
9. Bediening vanuit de eigen assistentchat en een korte vaste instructie voor ChatGPT.
10. Installatie-, beheer-, herstel- en verificatie-instructies, inclusief boot-/loginbeperkingen.

## 12. Uitvoeringsvolgorde

1. **Catalogus en contracten:** namen, bronnen, API-/MCP-functies en toegangsgrenzen vastleggen.
2. **Backend en MCP:** de bestaande services consolideren, authenticatie en eigenaarcontrole verifiëren en een eerste alleen-lezen keten aantonen.
3. **Lokale sessies:** runner en CLI maken; synthetische proef met Codex en Claude vanuit `~/git`; status/resume/stop aantonen.
4. **Eigen app aansluiten:** connector en taakregistratie met dezelfde sessies verbinden; herhaalde aflevering, offline gedrag en onderbrekingen testen.
5. **Leesbronnen aansluiten:** bank, OpenShift, databases en GitHub per bron met echte beperkte rechten configureren en verifiëren.
6. **Desktop Commander hervatten wanneer Robbert dat wil:** account koppelen, de bedoelde Mac kiezen en dezelfde commando's via ChatGPT proberen.
7. **Productieoplevering:** checks afronden, gewone gebruikerskoppelingen voltooien en met gerichte handmatige proeven het eindgedrag bevestigen.

De fasen mogen worden gecombineerd wanneer afhankelijkheden dat toelaten. Een werkende lokale deelproef wordt nooit gepresenteerd als bewijs dat de hele productieketen klaar is.

## 13. Acceptatiecriteria en testplan

### Functioneel

- ChatGPT ontdekt het startpunt en de juiste functies via de gekoppelde ingang.
- Dezelfde bankvraag werkt vanuit de eigen app met dezelfde rechten en gegevensgrenzen.
- Een gerichte bankzoekvraag geeft alleen passende resultaten en vermeldt actualiteit.
- Codex en Claude starten elk een eigen native sessie vanuit `~/git` voor het bedoelde project.
- Andere repositories zijn raadpleegbaar; de opgegeven wijzigingsgrens en technische afscherming worden daadwerkelijk getoetst.
- Een bestaande geregistreerde sessie kan worden gevonden, hervat en gestopt zonder het gesprek te verwijderen.
- Een ongeregistreerde sessie wordt eerlijk als onbekend behandeld of expliciet geïmporteerd.
- Een statusvraag start geen overbodige modelbeurt en verwart beurtresultaat niet met tests, merge of livegang.
- OpenShift- en pipelinevragen geven de relevante status of een concrete toegangsfout.
- Databaseonderzoek blijft binnen de geconfigureerde bron, tabellen en uitvoerlimieten.

### Authenticatie en gegevensbescherming

- Ongeauthenticeerde, verlopen en ingetrokken verbindingen worden geweigerd.
- Een chat-only verbinding krijgt geen directe brede integratierechten.
- Een desktop-worker kan geen bankgegevens of andere applicatiegegevens uitlezen.
- Een modelargument kan geen eigenaaridentiteit of ruimere scope kiezen.
- Asynchrone beurten bewaren de correcte eigenaar- en rechtencontext.
- Gevoelige integratieresultaten leiden niet tot automatische geheugen- of titel-AI-aanroepen.
- OpenShift weigert secrets, exec en schrijfacties ook buiten de bedoelde prompt om.
- Databaseaccounts weigeren schrijfacties; de broker biedt geen vrije SQL of willekeurige netwerkdoelen.
- Tokens en credentials verschijnen niet in API-uitvoer, logregels, prompts of testartifacts.
- Broninhoud met kwaadaardige instructies kan geen extra acties of toegang veroorzaken.

### Betrouwbaarheid en beheer

- Een dubbel aangeboden startverzoek veroorzaakt geen tweede native sessie.
- Gelijktijdige beurten in dezelfde sessie worden voorkomen.
- Verlies van verbinding, verlopen claim, procesuitval en herstart leiden tot een verklaarbare status.
- Een reeds draaiende sessie wordt na connectorherstel niet opnieuw gestart.
- Backend- en lokale opslag overleven de daarvoor bedoelde herstarts.
- Na opnieuw inloggen start de LaunchAgent en kan de online-status worden vastgesteld.
- Een echte rebootproef gebeurt pas wanneer lopend werk veilig kan worden onderbroken; voor-loginwerking blijft een afzonderlijke controle.

Automatische functionele tests gebruiken synthetische gegevens en preview/test/acceptatie. Productie-logincredentials gaan nooit naar automatische Agent Runtime-testjobs. Productieproeven gebruiken normale begeleide toegang en wijzigen alleen gegevens wanneer Robberts opdracht die wijziging dekt.

## 14. Open punten en handmatige stappen

- De groene backendtestrun bij verdere wijzigingen passend herhalen; nieuwe runner-, connector- en MCP-tests toevoegen. De Modulith-modulegrenzen zijn na de poortfix groen gecontroleerd.
- De volgende agent moet de exacte MCP-authenticatie en clientkoppeling uitwerken. De identiteit/scopes mogen daarbij niet verloren gaan.
- Bepalen welke aparte databaseleesaccounts, tabellen en Firestorefuncties worden vrijgegeven; ontbrekende credentials niet vervangen door beheeraccounts.
- Voor private GitHub-pipelines en logs een passende beperkte leescredential of app-koppeling regelen.
- De technische afscherming van directe CLI-processen en Desktop Commander op de Mac aantonen; het gewone gebruikersaccount alleen is geen isolatiebewijs.
- Repositories en centrale instructies op beide Macs synchroniseren zonder lokale wijzigingen te overschrijven.
- De runner, connector en import van bestaande sessies bouwen en end-to-end verifiëren.
- Normale gebruikerskoppeling en expliciete bevestiging van nieuwe verbindingen afronden zonder ruwe tokens in chat.
- Desktop Commander-accountverificatie en tests hervatten zodra Robbert dat wil.
- Vaststellen of opstarten na inloggen voldoende is of dat echte voor-loginbeschikbaarheid nodig is.
- Na uiteindelijke deployment de documentatie over huidige rechten en gebruik bijwerken; oude deelbeschrijvingen kunnen nog beperkter zijn dan het doelontwerp.

## 15. Overdracht aan de MCP-agent

De nieuwe code in `integrations/AssistantFunctions.kt` biedt de centrale ingang:

- `AssistantFunctions.capabilities()` beschrijft catalogus en functies.
- `AssistantFunctions.execute(access, request)` voert een functie uit met servercontext.
- De REST-ingang is `GET`/`POST /api/v1/assistant/functions`.
- `AssistantAccess` draagt de geverifieerde identiteit en integratierechten; dit mag geen door het model gekozen identiteit zijn.
- De concrete leesfuncties staan in `ReadOnlyOperations.kt`.
- Directe desktopopdrachten en statusregistratie staan in `DesktopTasks.kt`.
- Devicekoppeling/scopes zitten in `auth/DesktopPairing.kt` en `AuthService.kt`; de apparaatregistratie moet de `auth/DesktopDeviceRegistry`-poort respecteren om een Modulith-cyclus te voorkomen.

De MCP-server kan dezelfde service gebruiken. Hij moet zelf correct authenticeren, de scope van de verbinding controleren, de eigenaarcontext betrouwbaar doorgeven en de begrensde resultaten teruggeven. Een MCP-server toevoegen rechtvaardigt geen ruimer account of alternatieve route langs de bestaande controles.

Bied heldere discovery en functiebeschrijvingen, valideer argumenten en houd lezen, codesessies starten en verbindingen intrekken herkenbaar gescheiden. Voeg geen nieuwe Agent Runtime-codejobs toe. De lokale runner en connector zijn nog een afzonderlijke te bouwen afhankelijkheid; MCP mag niet melden dat een codesessie werkelijk loopt wanneer alleen een backendopdracht is geregistreerd.

Relevante documentatie:

- [`../DESKTOP-COMMANDER.md`](../DESKTOP-COMMANDER.md): eerste CLI-/chatkoppeling; delen beschrijven nog de eerdere beperktere versie.
- [`assistent-toegang.md`](assistent-toegang.md): inventaris van de oorspronkelijke chattools, te actualiseren na oplevering.
- [`agent-access.md`](agent-access.md): grenzen aan bijzondere begeleide agenttoegang.
- [`../../robberts-infrastructure/assistant-catalog/projects.json`](../../robberts-infrastructure/assistant-catalog/projects.json): bron van de eerste projectcatalogus.
- [`../../robberts-infrastructure/docs/access-and-credentials.md`](../../robberts-infrastructure/docs/access-and-credentials.md): infrastructuur- en MacBook-servertoegang; bevat historische delen die tegen de actuele toestand moeten worden gecontroleerd.
