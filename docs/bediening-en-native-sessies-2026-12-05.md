# Robberts assistent als centrale bediening — onderzoek 5 december 2026

Dit is een **voorstel plus inventaris**, geen uitgevoerde migratie. De bestaande OAuth-MCP-koppelingen,
uitvoeringsjobs, toegangsrechten en productiegegevens zijn niet gewijzigd. Met “agent-factory”
wordt hier de huidige repository en dienst **agent-runtime** bedoeld; Software Factory en
Product Factory zijn afzonderlijke applicaties.

## Conclusie en gewenste route

Eén MCP-ingang in Robberts assistent is een passend ontwerp. De backend kan concrete acties
zelf uitvoeren of via beveiligde REST doorgeven aan een lokale sessieservice op de MacBook-server.
Er hoeft geen extra taalmodel tussen ChatGPT en de gekozen Codex-/Claude-sessie te zitten.

```mermaid
flowchart LR
  P[ChatGPT op Pixel] -->|OAuth en actierechten| M[MCP van Robberts assistent]
  U[Eigen assistent-app] --> M
  M --> B[Eigen applicatieservices]
  M --> F[Beveiligde API Software Factory]
  M -->|REST met service-identiteit| S[Sessieservice op MacBook-server]
  S --> C[Codex App Server]
  S --> A[Claude-sessieadapter]
  C --> CU[Zichtbare Codex-chat]
  A -. te bewijzen per sessiesoort .-> AU[Claude Code UI]
```

De model-API van OpenAI/Anthropic is iets anders dan een API die de eigen desktopgesprekken
bestuurt. Alleen een model aanroepen levert geen bestaande UI-chat op. De huidige Docker-jobs
zijn ook iets anders dan native, zichtbare gesprekken.

**Codex:** App Server documenteert gesprekken lezen/lijsten/starten/hervatten en een beurt
starten, bijsturen of onderbreken. De geïnstalleerde CLI ondersteunt de daemon/control-socket-proxy.
De adapter moet de juiste bestaande App Server, gebruiker, sessieopslag en host gebruiken.
Een zelf gestart los proces of alleen hetzelfde model biedt nog geen garantie voor dezelfde UI.

**Claude:** de Agent SDK kan sessies bewaren, lezen en hervatten; Remote Control kan lokale
Claude Code-sessies in de web-/mobiele interface tonen. De officiële Desktop-documentatie zegt
expliciet dat CLI en Desktop hun eigen sessielijst hebben. `claude --desktop --resume <id>`
kan een CLI-gesprek naar Desktop brengen. Dit bewijst niet dat een eigen REST-client elk al
lopend Desktop-gesprek gelijktijdig kan overnemen/bijsturen. Daarvoor is eerst een gerichte proef
nodig. Gewone Claude-chat, Cowork en Claude Code zijn verschillende sessiesoorten.

**Deze chat:** `Verbind ChatGPT met Codex`, id `01a2380d-6d11-7963-992a-dd4f0e272021`,
is door de bestaande Codex-app-tool als `kind=codex`, `hostId=local`, werkmap
`/Users/robbertvdzon/git` bevestigd. Hij draait op de huidige laptop. Een alleen op
macbook-server geïnstalleerde sessieservice krijgt daar niet automatisch toegang toe.
Kies daarom servergesprekken als standaard of koppel de huidige laptop als extra host.
Gespreksinhoud en identifiers hoeven daarvoor niet naar andere repositories of publieke logs.

## Wat is werkelijk onderzocht?

- Cluster gecontroleerd: `https://api.sno.lab.vdzon.com:6443`.
- Alle Deployments, StatefulSets en DaemonSets via alleen-lezen cluster-API geïnventariseerd:
  **152 workloads**, met de ingestelde replica's gereed. Resources op nul replica's zijn
  bewust uitgeschaald, geen bewijs van een storing. Dit is beschikbaarheidsmetadata, geen
  functionele of browsertest van iedere applicatie.
- [Volledige technische werklastlijst](openshift-software-2026-12-05.csv): inclusief alle
  OpenShift-platformcomponenten, namen, namespaces en replica-aantallen.
- Productiebackend Robberts assistent gebruikt image `sha-50cd65d`; de onderzochte Kotlin-code
  verschilt voor deze inventaris niet van die productieversie.
- Configuratieaanwezigheid gecontroleerd zonder geheimen af te drukken. Software Factory,
  Google, Husqvarna, Strava, Telegram, Home Assistant en facturatie hebben configuratie.
  Dat bewijst geen verse succesvolle API-aanroep voor iedere externe leverancier.
- OpenShift-autorisaties van de **eigen ServiceAccount van de assistent** gecontroleerd.
  De ruimere toegang van deze begeleide Codex-sessie is geen toegang van de assistent.
- Geen banktransacties, facturen, notities of gespreksteksten opgevraagd voor deze inventaris.
- MacBook-server: Codex CLI `0.159.3`, Claude Code `2.1.285`; `Claude.app` en `ChatGPT.app`
  aanwezig. Op de huidige laptop is Codex CLI `0.164.0` aanwezig.

## Software op OpenShift en huidige toegang vanuit de assistent

“Geen koppeling” betekent geen concrete applicatieactie of gegevenskoppeling gevonden in de
assistent. Bereikbaarheid via het cluster of aanwezigheid van een Git-repository verleent geen
functionele toegang. Algemene clustergezondheid is evenmin een controle van elke applicatie.

| Software | Productie / overige omgevingen | Wat kan Robberts assistent nu? | Wijzigen vanuit assistent/MCP? |
|---|---|---|---|
| Robberts assistent | `robberts-assistent`: backend, webfrontend | Eigen notities, banklezen, gesprekken en functies uit de volgende tabel | Gedeeltelijk; per functie |
| Moestuin | `groentetuin-frontend` in dezelfde namespace | Eigen foto-/tuinchat via aparte backendroutes | Geen specifieke MCP-tool of algemene assistenttool voor tuinchat |
| Software Factory | `software-factory`: backend/frontend | Stories en actiepunten via bestaande bridge-client; echte configuratie en eerdere succesvolle sessieverversing in productielog bevestigd | **Nee:** nog geen story aanmaken/bewerken/starten/goedkeuren via assistent |
| Agent Runtime | `agent-runtime`, `agent-runtime-acceptance` | Bestaande assistent-AI gebruikt Runtime; aparte Runtime-MCP kan eigen AI-/codejobs starten | Geen native UI-chatbesturing vanuit de assistent-MCP |
| Product Factory | `product-factory`, `product-factory-acceptance`, preview `product-factory-pr-63` | Geen eigen Product Factory-koppeling in de assistent aangetroffen | Nee |
| HKH | `hkh`, `hkh-acceptance`; acceptatie bevat ook website/redactie | Geen eigen applicatie-API-koppeling aangetroffen | Nee |
| HKH Autopilot | `hkh-autopilot`, `hkh-autopilot-acceptance` | Geen eigen applicatie-API-koppeling aangetroffen | Nee |
| PvdD | `pvdd`, `pvdd-acceptance`; acceptatie heeft vergaderbronmock | Geen eigen applicatie-API-koppeling aangetroffen | Nee |
| Maceclub Heemskerk | `maceclubheemskerk` | Repository staat in projectcatalogus; dit is geen websitebeheerfunctie | Nee; codewerk vereist de nieuwe sessieroute of bestaande aparte Runtime-MCP |
| Personal News Feed | `personal-news-feed`: backend, frontend, reader, cloudflared | De algemene nieuwstool is geen beheer-API voor deze reader | Geen reader-/beheeracties gekoppeld |
| Facturatie | `facturatie`: backend/frontend | Backend heeft een geconfigureerde **leesclient voor facturen** en een app-endpoint | Geen factuur-MCP-/chattool; geen facturen aanmaken/wijzigen. De interne factuurleesroute omvat meerdere eigenaren; voeg bij MCP eerst passende eigenaarsrechten toe |
| Home Assistant | `home-assistant` | Geconfigureerde Zonneplan-leesclient voor zonnepanelen | Geen algemene apparatenbediening; zonnepanelen-tool is niet geregistreerd in de gewone assistent-chat |
| Centrale PostgreSQL | `postgres-production`, `postgres-nonproduction`, metrics en previewcontroller | Onderzoeksdatabasecatalogus van de assistent is **leeg** | Geen database-inhoud via assistent; geen schrijf- of vrije SQL-tool |
| Argo CD / previews | `argocd`: controllers/server/Redis/repo-server, preview-reconciler | Geen Argo-applicatie-/sync-koppeling | Geen deploy/sync/rollback |
| Node metrics | `node-metrics` | OpenShift-healthclient kan best-effort nodegegevens lezen | Alleen lezen |
| Samba / Time Machine | `smb-timemachine` | Geen koppeling | Nee |
| Platform en secretbeheer | OpenShift operators, ingress/DNS/netwerk, monitoring, storage, Sealed Secrets, Reflector, Reloader | Alleen de beperkte clusterhealth-koppeling; geen algemeen platformbeheer | Geen secrets lezen, exec, herstarts of platformupdates |

Er zijn centrale PostgreSQL-backup- en restorecheck-CronJobs actief. Oudere app-specifieke
backup-CronJobs van onder andere Runtime, HKH, PvdD en Product Factory staan gepauzeerd.
De oude databaseworkloads staan veelal op nul omdat centrale PostgreSQL wordt gebruikt.
Previewomgevingen veranderen regelmatig; de tabel en CSV zijn een momentopname.

## Vaste architectuureis: directe MCP-tools, geen extra assistentmodel

**Aanvullende expliciete keuze van Robbert:** alle gewenste applicatiehandelingen moeten
rechtstreeks als MCP-tool beschikbaar zijn. `chat_start` of “vraag het aan de assistent-chat”
is **geen implementatie van een directe MCP-koppeling**. Het gaat om dezelfde backend en
applicatieservices, niet om doorsturen naar een tweede assistentmodel.

```mermaid
flowchart LR
  C[ChatGPT begrijpt de vraag] --> M[Concrete MCP-tool]
  M --> S[Geautoriseerde backendservice]
  S --> D[Eigen opslag of beveiligde applicatie-API]
  D --> C
```

Voorbeeld: `reminders_create` roept de reminderservice aan; er wordt geen assistentgesprek
of AI-job gestart om die reminderopdracht opnieuw te interpreteren. Dit geldt ook voor
zoeken, overzichten, wijzigingen, apparaatbediening en beheertaken. De eigen assistent-app
kan dezelfde services blijven gebruiken via zijn eigen interface.

Een AI-model mag uitsluitend onderdeel zijn van een **expliciet gekozen inhoudelijke AI-taak**,
zoals Codex een story laten bouwen, Product Factory een ontwerp laten uitwerken of bestaande
moestuin-AI om een analyse vragen. Dat staat zichtbaar in de functiebeschrijving; geen verborgen
fallback naar `chat_start` als een directe functie ontbreekt. Ontbrekende functies worden als
ontbrekend gemeld.

De tabel hieronder is de **gewenste directe bediening**, niet een bewering dat alles al werkt.
Er zijn op dit moment negen directe MCP-tools: `notes_list`, `notes_read`, `notes_update`,
`bank_accounts`, `bank_transactions`, `chat_list`, `chat_read`, `chat_start`, `chat_result`.
De bestaande `chat_start` blijft alleen bedoeld voor een expliciete opdracht aan het
assistentmodel zelf; het is geen omweg voor onderstaande tools. Historische indirecte
mogelijkheden zijn onderaan dit document apart opgenomen.

| Onderdeel | Gewenst rechtstreeks lezen via MCP | Gewenst rechtstreeks wijzigen/uitvoeren via MCP |
|---|---|---|
| Notities | Documenten, inhoud en versies | Tekst bijwerken met versiecontrole; documenten maken, hernoemen, sorteren en verwijderen; herstel waar ondersteund |
| Bankgegevens | Eigen rekeningen, saldi en transacties met synchronisatiedatum | Bestaande planning/rubricering/synchronisatie als afzonderlijke acties indien gewenst; geen betalingsfunctie toevoegen |
| Assistentgesprekken | Gesprekken en berichten | Eigen gespreksbeheer; alleen op expliciet verzoek een nieuwe AI-beurt |
| Agenda en Google Docs | Afspraken zoeken, documenten lezen | Gewenste schrijfhandelingen via de eigen leveranciers-API, niet via assistent-chat |
| Reminders en alarmen | Lijst en details | Maken, wijzigen en verwijderen; bestaande services hergebruiken of ontbrekende bewerking toevoegen |
| Websitezoekopdrachten / watches | Opdrachten, status en resultaten | Maken, wijzigen, stoppen/verwijderen voor zover ondersteund; inhoudelijke AI-beoordeling is onderdeel van de zoektaak zelf |
| Voeding / dagboek | Dag, week, tijdlijn en opgeslagen inzichten | Maaltijden vastleggen, corrigeren, verplaatsen, afvinken en verwijderen |
| Gewicht / check-ins / dutjes | Historie en details | Vastleggen, bewerken, starten/stoppen en verwijderen voor zover passend bij het gegevenstype |
| Activiteit / stappen / calorieën / Strava | Bestaande gegevens en synchronisatiestatus | Bestaande sync-/correctiehandelingen met eigen rechten |
| Robotmaaier | Status | Maaien starten, parkeren en gewenste ondersteunde instellingen wijzigen |
| Weer / wind / water / lucht / pollen / afval / nieuws | Rechtstreeks de betreffende bronservice aanroepen | Alleen concrete bron-/voorkeuracties waar die bestaan |
| Push / Telegram / FCM | Relevante apparaat-/koppelingsstatus | Rechtstreeks berichten/notificaties sturen en gewenste instellingen beheren |
| Briefing / samenvatting / nachtcontroles | Opgeslagen briefing, uitslagen en geschiedenis | Concrete refresh-/run-/instellingsacties; AI-generatie alleen als zichtbare taak, geen routeringsmodel |
| **Moestuin / fotochat** | **Tuingesprekken, berichten, beschikbare foto's en tuincontext** | **Foto's en waarnemingen opslaan, gesprek voortzetten zonder verborgen tweede AI; optionele expliciete moestuin-AI-analyse** |
| Zonnepanelen / Home Assistant | Beschikbare entiteiten, toestand en historie | Vrijgegeven apparaten, scènes/scripts en ondersteunde instellingen bedienen |
| **Facturatie** | **Facturen, factuurdetails en betaalstatus via een eigen directe MCP-leesfunctie** | **Niet in deze scope: facturen wijzigen, aanmaken of versturen** |
| Software Factory | Stories, vragen, status en resultaten | Stories aanmaken/bewerken/starten/pauzeren/hervatten, vragen beantwoorden en goedkeuringen geven |
| Product Factory | Producten, opdrachten, epics, planning, gesprekken en runs | Product-/planningsbeheer en expliciete proces-/agentacties met bestaande rollen |
| Personal News Feed | Feeds, artikelen, zoekopdrachten en podcasts | Voorkeuren/feeds/leesstatus beheren; zoek- en podcastopdrachten uitvoeren |
| HKH-beheer / workflowlogging | Gebruik, zoekstatistieken, centrale logs en bronstatus | Alleen expliciet gekozen bestaande beheeracties; loglezen start geen agent |
| OpenShift / databases / GitHub / Argo CD | Geautoriseerde status-, log- en gegevensselecties | Afzonderlijk gekozen concrete beheeracties; geen vrije shell-/SQL-proxy |
| Instellingen en koppelingen | Status en mogelijkheden per gebruiker | De gewenste bestaande appbeheerfuncties rechtstreeks ontsluiten |
| Codex / Claude native UI | Sessies en voortgang per host | Echte native gesprekken starten, hervatten, bijsturen en stoppen via beveiligde REST |

### Moestuin en foto's: rechtstreeks bewaren én analyseren

Moestuin/fotochat is een **vaste bouweis**. ChatGPT kan waar de client dit ondersteunt zelf de
foto analyseren; daarvoor hoeft de foto niet eerst door het assistentmodel of het bestaande
moestuinmodel. De directe MCP-tools moeten de tuincontext/foto's lezen en foto's, berichten en
waarnemingen kunnen opslaan. Als ChatGPT een analyse maakt, kan die als waarneming met herkomst
worden opgeslagen, zonder opnieuw te laten genereren door de moestuin-AI.

Het bestaande `GardenChatService.chat` roept vision-AI aan en is daarom geen modelvrije
opslagfunctie. De backend heeft echter al `GardenPlanService`: `plan()`, `beds()`, `bed(id)`,
`latestPhotos(bedId)` en **`addEntry(bedId, text, uploads, date)`**. Die laatste slaat foto's en
tekst bij een bak op zonder een taalmodel aan te roepen. Hergebruik deze modelvrije service
achter de geautoriseerde MCP-adapter; voeg de benodigde toegangs-, retry- en uploadgrenzen toe.
Een eventuele `garden_analyze` is een afzonderlijke, expliciete AI-actie; nooit de standaard
achter foto uploaden, een gesprek lezen of een waarneming opslaan.

Foto's vragen een echte bestand-/resourcekoppeling: geauthenticeerde upload of een door de
ChatGPT-client ondersteunde bestandsreferentie, begrensde bestandsgrootte/MIME en controle op
foto-/gesprekstoegang. Geen willekeurige externe URL-download of onbegrensde base64 in de prompt.
Aanlevering van een Pixel-foto en teruglezen daarvan moeten in de gekozen ChatGPT-client worden
bewezen voordat die ervaring als werkend wordt aangemerkt. Dit is nog niet geïmplementeerd.

Voorgestelde functies: `garden_conversations_list`, `garden_conversation_read`, `garden_photo_read`,
`garden_photo_add`, `garden_observation_add`, `garden_message_add`; namen/transport vaststellen bij
het API-contract. Alleen voor expliciete bestaande AI-functionaliteit: `garden_analyze`.

### Vaste gebruikersflow: foto maken, bak herkennen en bewaren

Robbert wil vanuit ChatGPT op zijn telefoon een foto van een moestuinbak maken/aanleveren.
**ChatGPT herkent zelf welke bestaande bak het is en bewaart de foto via directe MCP bij die
bak. Als ChatGPT het niet weet of er is twijfel, vraagt het eerst aan Robbert welke bak het is.**
Geen extra assistentmodel of moestuinmodel voor het herkennen of opslaan.

1. ChatGPT krijgt via MCP de actuele bekende bakken, hun namen/ids, tuinplattegrond/positie en
   waar beschikbaar relevante referentiefoto's/kenmerken. Het model verzint geen bak-id en
   gebruikt geen toevallige herinnering als vervanging voor de actuele catalogus.
2. ChatGPT vergelijkt de aangeleverde foto zelf met die context. Herkenning gebruikt ook vaste
   kenmerken zoals ligging/omgeving en bakvorm; alleen hetzelfde gewas zien is onvoldoende.
3. Bij een duidelijk te onderscheiden bestaande bak mag het model direct bewaren. Bij geen
   passende bak, meerdere plausibele bakken of onvoldoende referenties vraagt het één gerichte
   vervolgvraag, bijvoorbeeld “Welke bak is dit?” of “Is dit de bak bij het hek of bij de schuur?”.
   Een onzekere gok is geen geldige definitieve koppeling.
4. Het antwoord van Robbert bepaalt de bestaande bak. Een nieuwe bak wordt alleen aangemaakt
   wanneer Robbert dat vraagt; niet stilzwijgend als gevolg van een onbekende foto.
5. Een concrete opslagtool, bijvoorbeeld `garden_bed_entry_add`, bewaart de **originele foto**
   en eventuele door ChatGPT gemaakte waarneming bij de gevalideerde bak-id. Het moment van
   opslaan wordt vastgelegd; een fotodatum alleen als die bekend of door Robbert opgegeven is.
   Foto's, waarneming en herkomst worden niet opnieuw door een tweede model gegenereerd.
6. De tool geeft foto-/vastlegging-id en bak-id terug. Pas na bevestigde opslag meldt ChatGPT
   bijvoorbeeld “Opgeslagen bij Bak bij het hek”. De foto verschijnt in de bestaande bakgeschiedenis
   van de moestuin-app, niet alleen als losse chatbijlage.
7. Een bevestigde foto kan later als referentie worden opgehaald. Dit is bewaarde applicatiecontext,
   geen belofte dat het ChatGPT-model blijvend is getraind of de bak in ieder toekomstig gesprek kent.

De nieuwe tools omvatten hiervoor ten minste bakken/plattegrond lezen, bakgeschiedenis en
referentiefoto's lezen en een foto-vastlegging opslaan. Een praktische naamset is
`garden_beds_list`, `garden_bed_read`, `garden_photo_read`, `garden_bed_entry_add`.
De bestaande `GardenPlanService.addEntry` is de modelvrije opslagbasis; MCP mag niet via
`chat_start` of `GardenChatService.chat` lopen voor deze flow.

**Acceptatie:** een herkenbare bak wordt zonder onnodige vraag opgeslagen; een onduidelijke bak
leidt eerst tot een vraag; een door Robbert bevestigde keuze wordt correct gebruikt; een
verwijderde/onbekende bak-id wordt geweigerd; dezelfde opslagretry maakt geen dubbele
vastlegging. De opgeslagen foto is daarna via MCP én de moestuin-app terug te lezen. Ook de
werkelijke foto-overdracht vanuit de Pixel/ChatGPT-client wordt getest. Tot die proef is de
gewenste ervaring een bouweis en geen reeds werkende functie.

### Facturatie: expliciete directe leestoegang

Facturen lezen is een **vaste bouweis**, rechtstreeks via bijvoorbeeld `invoices_list` en
`invoice_read`, zonder `chat_start` of een model voor het ophalen/samenvatten. ChatGPT kan het
teruggegeven resultaat zelf uitleggen. Hergebruik de bestaande facturatieleesclient, maar
respecteer administratie-/eigenaarsrechten. De huidige interne route kan facturen van meerdere
eigenaren teruggeven en mag niet ongefilterd als algemene MCP-tool worden gepubliceerd.
Facturen aanmaken, aanpassen, versturen of betalingen initiëren vallen niet onder deze keuze.

### OpenShift-toegang: gemeten rechten

ServiceAccount: `system:serviceaccount:robberts-assistent:robberts-assistent-backend`.
`RA_OPENSHIFT_HEALTH_ENABLED=true` en de echte healthclient is actief.

- `get clusteroperators.config.openshift.io`: toegestaan.
- `list deployments` in `robberts-assistent`: geweigerd.
- `list pods` in `maceclubheemskerk` en `software-factory`: geweigerd.
- `get pods/log` in `software-factory`: geweigerd.
- `list namespaces`: geweigerd.
- `get secrets` en `create pods/exec`: geweigerd.
- `patch clusterversions.config.openshift.io`: geweigerd.

Daarnaast staat in de onderzoekscatalogus alleen bij Robberts assistent en Maceclub een
namespace. Zelfs met nieuwe RBAC moet die catalogus dus worden uitgebreid voor andere apps.
`RA_INSPECTION_DATABASES_JSON` is leeg en `RA_GITHUB_READ_TOKEN` niet ingesteld.
De oude `sessions.*`-registratie is uitgeschakeld; die aanzetten levert niet vanzelf een
werkende native sessierunner op. Een beschrijving in `capabilities()` is geen uitvoeringsbewijs.

## Software Factory uitbreiden

**Vaste eis van Robbert:** Robberts assistent moet Software Factory kunnen **lezen én bewerken**.
Dit is onderdeel van de gewenste centrale bediening, niet alleen een mogelijke vervolgstap.
De huidige koppeling blijft in de inventaris als alleen-lezen beschreven totdat de schrijfclient
werkelijk gebouwd, geautoriseerd en getest is.

De gewenste dekking omvat stories aanmaken en bewerken, starten, pauzeren en hervatten,
vragen beantwoorden, goedkeuringen geven en de status/resultaten lezen. Gebruik de acties die
Software Factory zelf ondersteunt en behoud project-/gebruikersrechten. Story aanmaken en
uitvoering starten zijn afzonderlijke acties. Goedkeuring voor uitvoering is geen impliciete
algemene toestemming voor productiepublicatie of het wijzigen van alle factoryinstellingen.

Software Factory heeft zelf al REST-routes voor stories maken, bewerken, fasen/commando's,
refinement/ontwikkeling starten, vragen beantwoorden en goedkeuringen. De assistent gebruikt
nu uitsluitend de GET-routes voor stories en actiepunten. De ontbrekende schakel is dus een
expliciete, geautoriseerde schrijfclient plus directe MCP-tools, geen model dat de UI nabootst.

Voorgestelde acties: `factory_stories_list`, `factory_story_read`, `factory_story_create`,
`factory_story_update`, `factory_story_start`, `factory_story_pause`,
`factory_question_answer`, `factory_approval_decide`. Exacte routes/rollen afstemmen op het
bestaande factorycontract; Product Factory-integratiecredentials niet zonder meer hergebruiken.
Een story aanmaken moet afzonderlijk kunnen van starten, zodat een idee niet meteen codebouw
of publicatie triggert. Idempotency voorkomt dubbel aangemaakte stories na een netwerkretry.

## Doelbediening van de overige applicaties

Onderstaande acties zijn **gewenste koppelingen**, geen bewering dat de assistent ze al kan
uitvoeren. Per applicatie moeten de bestaande API, rollen en benodigde ontbrekende endpoints
nog worden geïnventariseerd. Een app op OpenShift hebben is geen bewijs dat de assistent er
functionele toegang toe heeft.

| Applicatie | Gewenste centrale bediening |
|---|---|
| Product Factory | Producten en productopdrachten beheren, epics/backlog/planning bekijken en aanpassen, agentvragen beantwoorden, versiegebonden besluiten/goedkeuringen geven en procesruns volgen |
| Software Factory | Stories en uitvoering lezen en bewerken, starten/pauzeren/hervatten, vragen beantwoorden en goedkeuringen afhandelen |
| Facturatie | **Vaste eis: facturen, details en betaalstatus rechtstreeks via MCP lezen**, met administratie-/eigenaarsrechten; geen factuurschrijfacties in deze scope |
| HKH | App-/redactie-inhoud en instellingen beheren voor zover aanwezig; productontwikkeling via factory of native codeopdracht |
| HKH Autopilot | De afzonderlijke app en productontwikkeling beheren; eigen omgeving/projectidentiteit behouden |
| PvdD Commissie-assistent | Vergaderingen, stukken en voorbereidingswerk bedienen voor zover geïmplementeerd; inhoudelijke handelingen per gebruikersrol |
| Personal News Feed | Feeds/voorkeuren, artikelen en leesstatus beheren, zoekopdrachten en podcasts starten en resultaten lezen |
| Maceclub Heemskerk | Website-inhoud zoals een telefoonnummer wijzigen via een beheer-API waar die bestaat; anders een concrete codeopdracht starten en de publicatiestappen volgen |
| Home Assistant | Status van expliciet vrijgegeven apparaten/entiteiten lezen en acties/scènes uitvoeren; dit is een aparte uitbreiding bovenop de bestaande zonnepanelenleesclient |
| Moestuin | **Vaste eis: tuincontext, gesprekken, foto’s en waarnemingen rechtstreeks via MCP lezen/opslaan**; geen verborgen extra assistentmodel; AI-analyse alleen als aparte expliciete taak |
| Robberts assistent zelf | De ontbrekende directe MCP-bediening uit de onderdelenmatrix toevoegen, inclusief relevante voorkeuren, briefing en koppelingstatus |
| OpenShift / Argo CD / GitHub | Applicatiegezondheid, uitrol en pipelines lezen; gewenste schrijf-/herstelacties afzonderlijk definiëren en autoriseren |

Ook buiten OpenShift zijn Google Agenda, Google Docs, Strava, de robotmaaier en notificaties
bestaande koppelingen. Die horen in dezelfde actiescatalogus, met onderscheid tussen lezen en
wijzigen. Hardware/apparaten bestaan alleen in de bediening voor zover ze werkelijk gekoppeld
zijn; niet alle externe leveranciers bieden dezelfde schrijf-API.

Voorgestelde prioriteit: (1) Software Factory en Product Factory, (2) native Codex/Claude-sessies,
(3) dagelijkse eigen appfuncties, facturatie en nieuws, (4) overige app-/apparaatbediening en
operationele beheertaken. De native UI-proef blijft vooraf nodig om die route te kunnen beloven.

## Aanvullend vastgelegde scope: zes verplichte koppelingen

Robbert heeft expliciet bevestigd dat de volgende onderdelen **bedienbaar moeten worden** via
Robberts assistent en diens MCP, naast de eerder vastgelegde Software Factory-schrijfkoppeling.
“HKK” is hier geïnterpreteerd als **HKH**. Hieronder staat doelgedrag; de koppelingen zijn hiermee
niet al gebouwd of in productie geactiveerd.

| Koppeling | Vast te leggen bediening | Technische basis / huidige grens |
|---|---|---|
| Product Factory | Producten/opdrachten, backlog/epics/planning beheren; gesprekken en agentvragen lezen/beantwoorden; besluiten/goedkeuringen geven; procesruns starten en volgen | Bestaande product-, advisor-, planning-, dispatcher- en AI-HTTP-API's hergebruiken met de echte productlidmaatschappen en rollen |
| Personal News Feed | Feeds/categorieën/voorkeuren lezen en wijzigen; artikelen lezen/gelezen markeren/sterren/feedback geven; zoekopdrachten en podcasts maken, volgen en waar ondersteund stoppen of opnieuw uitvoeren | Bestaande settings-, feed-, request- en podcastcontrollers; gebruikersgegevens blijven gekoppeld aan de juiste gebruiker |
| HKH-beheer | Zoek- en gebruiksstatistieken per periode, AI-vragen en recente verzoeken bekijken; status en fouten kunnen onderzoeken | `GET /api/admin/dashboard` bevat vandaag/7/30 dagen gebruik; `GET /api/admin/requests` bestaat. Exacte metrics en filters aanbieden zoals de API ze definieert |
| hkh-workflow-logging | Centrale workflowlogs doorzoeken, fouten verklaren, sessies en logins bekijken, bronnen/computers/versies vergelijken en instellingen-/versiewijzigingen terugvinden | De HKH-backend heeft al `/api/admin/workflow-log/*`; bron buiten OpenShift is niet hetzelfde als een ontbrekende centrale log-API |
| Home Assistant | Beschikbare entiteiten en hun toestand lezen, vrijgegeven apparaten bedienen en scènes/scripts/automatiseringen uitvoeren of instellen voor zover de ondersteunde API dit biedt | Eigen HA-adapter bovenop REST/WebSocket waar nodig; bestaande zonnepanelenleesclient geeft nog geen algemene bediening. Beschikbare diensten/entiteiten ontdekken en begrenzen |
| Argo CD | Applicaties, health/syncstatus, verschillen, events en history lezen; expliciete sync-/herstelacties kunnen aanvragen | Eigen service-identiteit met applicatie-/projectgebonden RBAC; GitOps-bron blijft leidend. Rollback alleen als gekozen strategie en appconfiguratie dit ondersteunen |
| GitHub | Repositories, issues/PR's, checks en Actions-logs lezen; issues/PR's bewerken; workflows starten/herhalen/stoppen en expliciete review-/mergeacties waar toegestaan | GitHub App met geselecteerde repositories en afzonderlijke lees-/schrijfrechten; bestaande branchbescherming en reviews blijven van toepassing |

Home Assistant “instellen” en Argo/GitHub-beheer zijn geen algemene terminal- of geheimentoegang.
Schrijfacties worden als concrete functies aangeboden met een zichtbare doelentiteit, app,
repository of revision. Secrets, tokens, gebruikerswachtwoorden en productie-debuglogins zijn
geen functionele beheergegevens voor het model.

### HKH en workflow: aangetroffen leesroutes

De onderzochte HKH-broncode bevat onder andere:

- `GET /api/admin/dashboard`: algemene adminstatus en gebruik vandaag, laatste 7 en 30 dagen.
- `GET /api/admin/requests`: recente requestregels, maximaal 1000 per aanroep.
- `GET /api/admin/workflow-log/sources`: bronnen die meldingen hebben gestuurd.
- `GET /api/admin/workflow-log/logins`: loginmeldingen, met bronfilter.
- `GET /api/admin/workflow-log/sessions`: workflowsessies per soort/bron.
- `GET /api/admin/workflow-log/sessions/{id}`: details van één sessie.
- `GET /api/admin/workflow-log/app-logs`: appregels met filters voor bron, computer,
  minimumniveau, versie, zoektekst en cursorpaginering.
- `GET /api/admin/workflow-log/app-logs/overview`: per bron/computer laatste melding,
  versie en aantallen over 24 uur.
- `GET /api/admin/workflow-log/app-logs/versions`.
- `GET /api/admin/workflow-log/settings-changes` en `/{id}`.
- `GET /api/admin/workflow-log/version-changes`.

Deze route-inventaris is uit broncode, niet uit een nieuwe productie-login of een uitlezing van
privélogregels. De assistent heeft deze admin-koppeling nog niet. Gebruik voor de toekomstige
koppeling echte service-/gedelegeerde adminrechten, niet de publieke ingestmarkering en niet
een productie-AI/debugtoken. Ingestrechten zijn geen leesrechten.

**Betekenis van “alle logging”:** alle beschikbare categorieën en pagina's uit het centrale
workflowlogboek moeten bereikbaar zijn, niet alleen de laatste 200 regels of één computer.
Het huidige ingestcontract accepteert applicatielogs op INFO/WARN/ERROR-niveau; DEBUG/TRACE en
niet-doorgestuurde lokale bestanden zijn daarmee niet bewezen gedekt. De assistent toont bron,
periode, laatste ontvangst, retentie en eventuele afkapping/missende bronnen. Voor aanvullende
lokale logs komt pas een bronadapter wanneer blijkt dat die niet centraal beschikbaar zijn.
Statistieken geven aan of bots, AI-vragen en collectiezoekopdrachten zijn meegeteld; geen
verschillende tellingen samenvoegen zonder toelichting.

Voorbeeldvragen die als acceptatie gebruikt kunnen worden:

- “Hoeveel zoekopdrachten waren er vandaag in HKH, en hoeveel daarvan waren AI-vragen?”
- “Welke workflowcomputers hebben de afgelopen 24 uur fouten gemeld?”
- “Laat zien wat er misging in die sessie en of daarvoor instellingen of de versie veranderden.”
- “Maak in Product Factory een opdracht aan voor dit product en laat zien wat de volgende stap is.”
- “Voeg deze RSS-feed toe en maak een podcast over de nieuwste artikelen.”
- “Voer deze Home Assistant-scène uit en controleer de toestand daarna.”
- “Waarom is deze Argo-app niet gesynchroniseerd, en welke revision zou een sync uitrollen?”
- “Herhaal deze mislukte GitHub-workflow en volg de nieuwe run tot de echte eindstatus.”

### Uitvoeringseis voor alle koppelingen

De app, assistent-chat en MCP gebruiken dezelfde geautoriseerde applicatieacties. Concrete
MCP-acties mogen geen extra assistentmodel als uitvoerings- of routeringslaag gebruiken. De actiescatalogus vermeldt wat werkelijk
beschikbaar is, welke identiteit/rol geldt en of een actie alleen leest of ook iets start/wijzigt.
Een API-route in een andere applicatie hebben is nog geen werkende assistentkoppeling.

Native Codex/Claude-besturing blijft een afzonderlijk werkpakket binnen dezelfde centrale
MCP-ingang. Software Factory, Product Factory, nieuws en monitoring hoeven niet afhankelijk te
worden van een codeagent voor gewone applicatiehandelingen.

## Sessieservice: klein contract, echte native gesprekken

Voorgestelde REST-acties: `GET /sessions`, `GET /sessions/{id}`, `POST /sessions`,
`POST /sessions/{id}/messages`, `POST /sessions/{id}/steer`, `POST /sessions/{id}/interrupt`
en eventueel `GET /sessions/{id}/events` voor streaming.

Elke sessie bewaart provider, host, native sessie-id, project, werkmap en mogelijkheden.
De lijst moet onderscheid maken tussen geregistreerde en alleen ontdekte bestaande gesprekken.
Toon per sessie bijvoorbeeld `canRead`, `canResume`, `canSteerLive`, `canInterrupt`,
`visibleInUi`, `supportsApprovals`. Een Claude-sessietype mag geen Codex-mogelijkheden beloven.
Bij een onbereikbare host: offline melden, geen fictieve status of stille herstart.

Voor een lopende beurt is bijsturen iets anders dan een volgend bericht in de wachtrij zetten.
Gebruik waar mogelijk een verwachte actieve beurt-id en één schrijver per sessie. Start geen
parallel tweede agentproces op hetzelfde gesprek. Na een serviceherstart moet status met de
provider worden gereconcilieerd; niet automatisch alle startverzoeken opnieuw uitvoeren.

Werkmap bij voorkeur `~/git`, zoals Robbert eerder koos. Repositorycatalogus en rootinstructies
moeten op elke gekoppelde machine beschikbaar zijn. Per opdracht staat vast welke repository
mag worden gewijzigd. “Andere repositories kunnen lezen” betekent niet dat overal schrijven is
toegestaan. Gebruik bestaande provider-sandbox/goedkeuringsfuncties en lever vragen/goedkeuringen
terug aan de gebruiker; schakel ze niet voor het gemak uit.

### Beveiligde verbindingen

- ChatGPT → Robberts assistent: bestaande gebruikers-OAuth, met aparte scopes voor sessies lezen,
  starten/bijsturen en stoppen en afzonderlijke bedrijfsacties.
- Backend → MacBook-server: TLS en een aparte service-identiteit, bijvoorbeeld mTLS of kortlevende
  audience-gebonden service-JWT's. Bereikbaar via een beveiligde tunnel/private verbinding.
  Alleen een tunnel of geheim URL-pad is geen authenticatie.
- Codex-control-socket en Claude-interne transports blijven lokaal; geen publieke, ongeauthenticeerde
  App Server of ongedocumenteerde Desktop-websocket naar buiten publiceren.
- De sessieservice accepteert vaste acties en gevalideerde project-/hostnamen, geen vrije shellproxy.
  Providerlogins blijven op de host. Geen productie-debugcredentials naar jobs of prompts doorgeven.
- Productiedata, deploy/merge, destructieve acties en het afhandelen van goedkeuringen houden hun
  eigen autorisatie. De centrale assistent verleent niet automatisch de rechten van de ontwikkelaar.
- Log wie wat vroeg, aan welke sessie en wat de uitkomst was; geen tokens of volledige privégesprekken.

Een actiescatalogus in de backend is hiervoor geschikter dan een steeds langer promptbestand.
Laat `capabilities_list` per ingelogde gebruiker de actuele functies, beschikbaarheid, benodigde
rechten en mogelijke gevolgen melden. De infrastructuurrepo bewaart de declaratieve bronnen;
backend/adapters bepalen wat daadwerkelijk werkt. Zo hoeft ChatGPT niet alle infrastructuur
uit het hoofd te kennen. Bestaande `assistant-catalog.json`-kopieën zijn nog niet automatisch
met de infrastructuurcatalogus gesynchroniseerd.

## Aanbevolen volgorde en acceptatie

1. **Native proef per provider:** één bestaande UI-chat lezen; via de API één nieuw gesprek
   starten dat in de gewenste UI zichtbaar is; beurt starten; tijdens uitvoering bijsturen;
   na herstart hetzelfde gesprek hervatten. Test expliciet wat er gebeurt als Desktop de sessie
   al open heeft. Geen codewijzigingen of publicaties voor deze eerste proef nodig.
2. **Hostkeuze vastleggen:** standaard MacBook-server; huidige laptop apart koppelen wanneer ook
   deze chat bereikbaar moet zijn. Geen impliciete migratie of kopie van gesprekshistorie.
3. **REST-adapter en directe MCP-tools in Robberts assistent:** geen extra routeringsmodel voor
   concrete sessiecommando's of applicatiehandelingen. De eigen assistent-chat kan dezelfde
   applicatieservice gebruiken; MCP stuurt niet eerst een bericht aan die chat.
4. **Software Factory-schrijfclient** en gerichte directe tools voor overige applicatiefuncties.
5. **Onderzoeksrechten:** per namespace een minimale read-only Role/RoleBinding, aparte beperkte
   databaseaccounts en GitHub Actions-read-koppeling; secrets/exec buiten het onderzoekspad houden.
6. **Oude Runtime-MCP uitfaseren** zodra de gekozen vervangende sessiefuncties echt zijn bewezen
   en bereikbaar via de assistent-MCP. De bestaande Runtime-jobdienst niet verwijderen: assistent,
   Software Factory en andere apps gebruiken die voor hun huidige AI-uitvoering. Native gesprekken
   zijn een tweede uitvoeringstype en mogen die bestaande functies niet stilzwijgend vervangen.

De geslaagde Codex-/Claude-MCP-tests van 3 december bewezen Docker-jobuitvoering. Ze bewezen
**niet** het nieuwe vereiste van zichtbare native UI-chats. Voor dit nieuwe ontwerp zijn daarom
nieuwe acceptatieproeven nodig. “Zoveel mogelijk als de UI” blijft per provider een expliciete
mogelijkhedenlijst; geen belofte van volledige UI-pariteit.

## Bronnen

Officiële documentatie, geraadpleegd op 5 december 2026:

- [Codex App Server](https://learn.chatgpt.com/docs/app-server): thread- en turn-API, lokale transports.
- [Claude Desktop: overstappen vanaf CLI](https://code.claude.com/docs/en/desktop#coming-from-the-cli):
  eigen sessielijsten, `/desktop` en `--desktop --resume`.
- [Claude Agent SDK: sessies](https://code.claude.com/docs/en/agent-sdk/sessions): lezen, voortzetten,
  hervatten en forks; geen bewijs van algemene Desktop-procesbesturing.
- [Claude Remote Control](https://code.claude.com/docs/en/remote-control): lokale uitvoering met
  bediening vanuit andere interfaces.

Lokale bronnen voor de actuele implementatie:

- `robberts-assistent-backend/.../mcp/McpController.kt`: negen directe MCP-tools.
- `robberts-assistent-backend/.../assistant/ai/AiConfig.kt` en `*Tools.kt`: tools in assistent-chat.
- `robberts-assistent-backend/.../integrations/{AssistantFunctions,ReadOnlyOperations}.kt`:
  catalogus, aanroepgates en onderzochte API's.
- `robberts-assistent-backend/.../softwarefactory/`: bestaande leesbridge.
- `robberts-assistent-backend/.../facturatie/Facturatie.kt`: factuurleesclient, configuratie en app-route.
- `softwarefactory/softwarefactory/.../web/controllers/DashboardCommandController.kt`:
  mogelijke story-schrijfacties in de doelapplicatie.
- Cluster-API, actieve podconfiguratie en ServiceAccount-autorisatiechecks; geen databasegegevens.

Aanvullende bronnen voor de bevestigde scope:

- `hkh/backend/.../dashboard/AdminDashboardController.kt` en `requestlog/RequestLog.kt`.
- `hkh/backend/.../workflowlog/api/AdminWorkflowLogController.kt` en `WorkflowLogIngestController.kt`.
- `personal-news-feed-by-claude-code/newsfeedbackend/newsfeedbackend/.../{settings,feed,request,podcast}/api/`.
- `product-factory/product-factory-app/.../{product,advisor,planning,dispatcher,memory}/`: HTTP-API's.
- [Home Assistant REST API](https://contributors.home-assistant.io/core/internals/rest-api/).
- [Argo CD API-documentatie](https://argo-cd.readthedocs.io/en/stable/developer-guide/api-docs/).
- [GitHub Actions workflow-runs](https://docs.github.com/en/rest/actions/workflow-runs).

## Historische technische inventaris: indirecte route in de bestaande versie

Dit is uitsluitend de gemeten uitgangssituatie op 5 december 2026. **Dit is niet de gewenste
bouwroute en voldoet niet aan de eis van directe MCP-bediening.** Waar hieronder
“via assistent-chat” staat, is nog een directe MCP-adapter nodig. Sommige bestaande diensten
kunnen daarvoor direct hergebruikt worden; andere hebben een extra concrete servicefunctie nodig.

<details>
<summary>Oude lees-/schrijfmatrix met indirecte assistenttools (uitgangssituatie)</summary>

| Onderdeel | Nu lezen via MCP | Nu wijzigen via MCP | Belangrijkste ontbrekende bediening |
|---|---|---|---|
| Notities | **Direct**: documenten en inhoud | **Direct**: bestaande tekst vervangen met versiecontrole; via assistent-chat ook document maken | Direct documenten maken/hernoemen/verwijderen/sorteren en geschiedenis herstellen |
| Eigen bankgegevens | **Direct**: rekeningen, saldi en begrensd transacties zoeken met synchronisatiedatum | Nee | Synchroniseren, budgetplanning, rubriceringsregels en categorieën bestaan deels in app-API maar niet MCP. Betalingen zijn geen bestaande appfunctie |
| Assistentgesprekken | **Direct**: recente gesprekken en laatste tekstberichten | **Direct** een beurt starten/vervolgen via `chat_start` | Gesprekken verwijderen, geheugen beheren, volledige paginering, foto-/spraakbestanden meesturen |
| Agenda | Via assistent-chat: komende afspraken en zoeken | Nee | Afspraken maken/verplaatsen/verwijderen; koppeling is nu lezen |
| Google Docs | Via assistent-chat: document lezen | Nee | Documenten schrijven, Drive-breed beheren |
| Reminders | Via assistent-chat: lijst | Via assistent-chat: maken en verwijderen | Fijnmazige directe tools; geen algemene bewerktool gevonden |
| Alarmen | Via assistent-chat: lijst | Via assistent-chat: zetten en verwijderen | Directe bediening en meer bewerkingen |
| Websitezoekopdrachten / watches | Via assistent-chat: lijst | Via assistent-chat: maken en bijwerken | Alle appfuncties rechtstreeks als MCP, bijvoorbeeld verwijderen |
| Voeding / dagboek | Via assistent-chat: dag, week, tijdlijn en inzichten | Via assistent-chat: maaltijden invoeren/corrigeren/verplaatsen/afvinken/verwijderen | Directe MCP-tools en volledige gelijkheid met alle appbewerkingen |
| Gewicht / check-ins / dutjes | Via assistent-chat: deels via tijdlijn en inzichten | Via assistent-chat: gewicht en check-in vastleggen; dutjes starten/stoppen/invoeren/verwijderen | Alle apphistorie/sync en check-ins bewerken/verwijderen als directe acties |
| Activiteit / stappen / calorieën | Deels via tijdlijn/voedingsinzichten; Strava recente activiteiten | Alleen beperkte aanpalende acties zoals gewicht | Activity-sync en algemene gegevenscorrecties rechtstreeks via MCP |
| Robotmaaier | Via assistent-chat: status | Via assistent-chat: maaien starten en parkeren | Directe MCP-tools, meer apparaatinstellingen |
| Weer / wind / water / lucht / pollen / afval / nieuws | Via assistent-chat | Geen beheeracties | Directe tools; niet iedere bron is een beheerbare dienst |
| Push / Telegram / FCM | Geen algemene berichtgeschiedenis | Via assistent-chat: push sturen | Rechten scheiden van algemene `chat:write`; apparaatinstellingen beheren |
| Morgen-/healthbriefing en samenvatting | Geen specifieke MCP-tool; onderliggende bronnen deels via assistent-chat | Geen algemene briefinginstellingen via MCP | Briefing ophalen/verversen, planning en voorkeuren |
| Moestuin / fotochat | Nee, aparte tuinconversaties zijn geen assistentgesprekken | Nee | Tuinchat, foto's en overige tuinspecifieke acties ontsluiten |
| Zonnepanelen / Zonneplan | Geen directe tool; `ZonneplanTools` bestaat maar ontbreekt in `AiConfig.defaultTools` | Nee | Leesfunctie daadwerkelijk registreren/ontsluiten; geen algemene Home Assistant-bediening |
| Facturatie | Backend/app kan facturen lezen, maar MCP-/assistent-chattool ontbreekt | Nee | Afgebakende factuurleesfunctie; schrijfacties pas met eigen API en rechten |
| Software Factory | Via assistent-chat: stories en open actiepunten | **Nee** | Stories maken/bewerken, starten/pauzeren, vragen beantwoorden, goedkeuringen geven |
| OpenShift algemene gezondheid | Via assistent-chat: versie/operators/algemene gezondheid | Nee | Gerichte applicatie/pod/log-status; update-informatie heeft wel een app-API maar geen eigen MCP-tool |
| OpenShift detailonderzoek | Geen bruikbare toegang: benodigde RBAC ontbreekt | Nee | Pods/logs/events/deployments per toegestane namespace |
| Databases | Geen ingestelde onderzoeksverbindingen | Nee | Eigen read-only accounts en expliciete tabellen/kolommen; geen vrije SQL nodig |
| GitHub pipelines | Geen ingestelde Actions-read-token; private repositories dus niet betrouwbaar bereikbaar | Nee | Begrensde read-only koppeling en directe MCP-tool |
| Codex / Claude native UI-chats | **Nee** vanuit assistent-MCP | **Nee** | Beveiligde REST-sessieservice, hostkeuze en provideradapter |
| Instellingen, koppelingstests, nachtcontroles, app-startgeschiedenis, notificatieapparaten, OAuth-verbindingbeheer | Deels gewone app-REST, geen volledige MCP-bediening | Deels gewone app-REST, geen volledige MCP-bediening | Expliciete beheerfuncties met passende gebruikersrechten |

</details>
