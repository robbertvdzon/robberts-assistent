# Directe MCP-bediening: bouwstatus

Datum: 5 december 2026. Volledige scope: [bedieningsplan](bediening-en-native-sessies-2026-12-05.md).
Deze tabel onderscheidt broncode, productie en de ChatGPT-koppeling. PR58 is gemerged en de
backend draait als `sha-4139f0a`; Argo CD meldt Synced/Healthy op manifestcommit `6bd0117`.
De nieuwe catalogus telt 161 directe tools naast de 10 bestaande. ChatGPT heeft op 5 december
expliciete toestemming gekregen voor alle 41 aangevraagde scopes. De laatste backend is
`sha-7b9490e`; bank en facturatie blijven alleen-lezen.

| Onderdeel | Gebouwd en uitgerold | Nog te controleren / beperkingen |
|---|---|---|
| Directe MCP-laag | Strikte JSON-schema's, scopes, capabilitycatalogus; geen routeringsmodel | Integratietest met de echte ChatGPT-connector na deployment |
| Schrijfacties | Duurzame Firestore-claim, AES-versleuteld antwoord, stabiele requestId, geen automatische herhaling bij onzekere uitkomst | Claims blijven zonder document-TTL bestaan; productiecontrole na uitrol |
| Moesbakfoto | Echte bakken/referentiefoto's, oorspronkelijke foto bewaren, vraag bij twijfel; officiële ChatGPT-fileParams | Echte telefoonfoto door de connector testen |
| Moestuinbeheer | Bakken aanmaken/bewerken/verwijderen, vastleggingen, achtergrond | Live vergelijken met app |
| Fotochat | Gesprekken/paginering/beelden lezen, leeg gesprek maken, tekst/foto bewaren zonder moestuinmodel | Live vergelijken met app |
| Notities | Bestaande lezen/bewerken plus aanmaken, hernoemen, verwijderen en versieherstel | Live controle met nieuwe scopes |
| Reminders/alarmen | Volledige ids; lijst, aanmaken, aanpassen, verwijderen | App-/telefoonsynchronisatie controleren |
| Voeding/dagboek/weer/agenda/documenten/maaier/nieuws/Strava | Rechtstreekse adapters voor bestaande servicetools; bestaande domein-AI bij maaltijden/correcties expliciet gemarkeerd | Extra directe maaltijd-/referentie-/geheugenacties, check-ins en dutjes zijn toegevoegd; live appvergelijking na uitrol |
| Briefing/koppelingen/nachtchecks/watches | Cache lezen zonder model, expliciete refresh, statussen en watchacties | Volledige instellingenpariteit controleren |
| Facturatie | MCP uitsluitend leesrecht met expliciete administratielijst; nieuw zuiver snapshotendpoint in facturatie-repo | Facturatie PR2 gemerged en uitgerold; eigen snapshot inclusief concepten én detail via TLS HTTP200/no-store; geen PDF-download |
| Software Factory | Stories/projecten/details/acties lezen; story maken, aanpassen, starten/queuen en commando's | Normale login en GitHub-leesroute HTTP200. Volledige storylijst overschrijdt de veilige limiet; compacte gepagineerde route in opvolg-PR, nog niet uitgerold |
| Product Factory | Producten/opdrachten/epics/vragen/processen lezen en gerichte schrijfacties met versie/idempotentie | Normale Google-login + alle geteste productonderdelen HTTP200; gerichte signalering/versies/goedkeuring/doorgifte toegevoegd; gebruikers-/credentialbeheer niet geëxposeerd |
| Personal News Feed | Artikelen/instellingen/bronnen/opdrachten/podcasts lezen; artikelacties, RSS, zoekopdrachten en podcasts | Normale login/instellingen/bronnen/opdrachten/podcasts HTTP200; categorie- en podcastbronbeheer toegevoegd; PNF PR243 gemerged/uitgerold; nieuwe pagina-API live HTTP200 |
| HKH | Adminstatistieken, requests, alle centrale workflowlogcategorieën/detail/filters | Normale Google-login + adminlees-API live HTTP200; paginering/freshness verder controleren |
| Home Assistant | Toestanden, toegestane acties en begrensde apparaatbediening | Normale status-API met eigen ingress-CA/hostnamecontrole live HTTP200; geen apparaatmutatie voor test uitgevoerd |
| OpenShift/databases/GitHub lezen | Directe MCP-adapters voor bestaande beperkte leespoorten | Namespacecatalogus v2, workload-/log-RBAC en eigen read-only databaseaccount met metadataviews ingericht; TLS/privileges op acht databases live gecontroleerd |
| Argo CD/GitHub schrijven | Argo status/sync met roterend eigen API-account; GitHub gerichte runs/PR-acties via bestaande SF-auth | Argo can-i bewijst begrenzing; SF PR540 incl. volledige verify groen en uitgerold; echte MCP-controle na backenduitrol, geen productiemutaties als test |
| Native Codex/Claude | Eigen native sessies via officiële APIs; mTLS REST-service draait op MacBook-server; start, lezen en vervolgen na adapterherstart live bewezen | Productiebackend bereikt Mac-server via mTLS. De echte ChatGPT-MCP heeft beide providers gestart en teruggelezen; aparte bestandsproef bevestigt lezen/schrijven. Desktopzichtbaarheid en echte reboot nog controleren |
| Runtime MCP verwijderen | Agent Runtime PR11 gemerged en uitgerold; `AR_MCP_ENABLED=false`, Argo Synced/Healthy | Pluginbeheer meldt de aparte Runtime-plugin niet meer geïnstalleerd; gewone v2-jobdienst behouden |

## Beveiliging en inrichting

Elke nieuwe mutatie vraagt `requestId` (1–120 letters/cijfers/underscore/streepje). Een retry krijgt
het opgeslagen antwoord terug. Dezelfde id met andere argumenten wordt geweigerd. Bij een
onzekere mutatie blijft de claim staan: controleer de toestand; maak niet automatisch een nieuwe id.
Firestore bevat voor deze claims alleen hashes, status, tijdstippen en versleutelde antwoorden.
Downloadlinks van foto's worden niet opgeslagen of gelogd. Alleen HTTPS-downloads van
`*.oaiusercontent.com`, geen redirects, maximaal 16 MiB, echte JPEG/PNG-validatie en begrensde
beeldafmetingen. Referentiebeelden zijn verkleind; de bewaarde gebruikersfoto blijft origineel.

Nieuwe Google-delegaties gebruiken per app een eigen configuratie. De identiteit uit het bij
Google opgehaalde ID-token moet overeenkomen met de expliciete eigenaar. De doelapp verifieert
het token zelf en blijft haar gewone rollen/rechten toepassen. Geen debuglogin en geen
productiecredentials in bouwjobs. Product Factory gebruikt sessiecookie én CSRF.

Benodigde environmentkeys (geheimen uitsluitend via bestaande secretinrichting):

- Per prefix `RA_HKH`, `RA_PERSONAL_NEWS_FEED`, `RA_PRODUCT_FACTORY`: `_URL`,
  `_OAUTH_CLIENT_ID`, `_OAUTH_CLIENT_SECRET`, `_OAUTH_REFRESH_TOKEN`, `_OWNER_EMAIL`.
- `RA_MCP_INVOICE_OWNERS`: expliciete, kommagescheiden administraties. Leeg betekent geen toegang.
- `RA_HOME_MCP_ENTITIES`: exacte ids of domeinpatronen zoals `light.*`.
- `RA_HOME_MCP_SERVICES`: exacte services zoals `light.turn_on`. Standaard alleen gangbare
  licht/schakelaar/scène/media/klimaatacties; geen locks, alarmcodes, templates of shell.

De nieuwe OAuth-scopes worden niet stilzwijgend aan bestaande ChatGPT-grants toegevoegd.
Na uitrol moet Robbert de gewenste rechten opnieuw toekennen. `capabilities_list` rapporteert
of de adapter geconfigureerd is; `couplings_status` geeft configuratiestatus. Beide bewijzen
zonder live-test nog geen succesvolle externe aanroep.

## Verificatie tot nu toe

Backendtestset en Modulith-architectuurcontrole zijn groen vóór deze documentatieaanpassing.
Nieuwe tests dekken onder andere HTTP-scopecontrole, strikte schema's, eenmalige parallelle
mutaties, onbekende uitkomsten, eigenaarsscheiding, gewijzigde bestandslinks, originele fotobytes,
begrensde referentiebeelden, productversies/idempotentie, padrandgevallen en HA-secretfiltering.
De facturatie-testset is groen inclusief controle dat het snapshotendpoint geen betaalmatching
of schrijfrepository aanroept. Dit vervangt geen aansluit- of productietest.

## Native aansluiting en eigen app-chat

De gewone Claude-login is door Robbert vernieuwd. Zowel Codex als Claude hebben via de
nieuwe service synthetische opdrachten beantwoord. Na een adapterherstart konden beide
bestaande gesprekken vervolgd worden; dubbele startverzoeken maakten geen dubbele sessie.
De LaunchAgent start na gebruikerslogin, niet vóór FileVault-ontgrendeling. Geen echte reboot
uitgevoerd. De desktopapps moeten nog afzonderlijk aan dezelfde historie/host worden getoetst.
Claude gebruikt de doelprojectmap voor de sandbox met ~/git als leescontext; Codex cwd is ~/git.

`RA_NATIVE_HOSTS_JSON` bevat vaste HTTPS-hostaliassen. PKCS12, wachtwoord en CA staan in
`robberts-assistent-native-client` als Sealed Secret, alleen in productie gemount. Previewrender
bevat geen native credential, mount of operatorlijst. De eigen app-chat ontdekt dezelfde
getypeerde acties via twee tools, zonder een tweede routeringsmodel. Alleen expliciete
`RA_DIRECT_CONTROL_EMAILS` met servergeautoriseerde integratiecontext mogen ze gebruiken.

Voor appdelegatie kan per prefix expliciet `_USE_SHARED_GOOGLE_DELEGATION=true` worden
gezet. De bestaande, normaal verkregen Google-toestemming wordt dan gebruikt, met een
expliciete eigenaar per doelapp. Dit is voor HKH, feed en Product Factory live geverifieerd.
Product Factory behoudt sessiecookie, CSRF en de ingestelde frontend-Origin. Interne API's
gebruiken de private ingress-CA; Google-tokenvernieuwing blijft de normale publieke TLS-trust
gebruiken. Geen TLS-verificatie uitgeschakeld. Nieuwe API-routes en RBAC staan centraal in
`robberts-infrastructure/manifests/assistant-access`.

Aanvullende verificatie: 708 backendtests inclusief Modulith groen; 11 native Python-tests groen;
Agent Runtime Maven verify groen. Deze tests bewijzen geen volledige appfunctiegelijkheid.

## Laatste bouwcontrole

Het complete Spring-context met MCP aan en alle adapters start met uitsluitend synthetische
configuratie en een Firebase-mock; er worden geen productiecredentials voor de test geladen.
De registratie bevat 161 directe tools naast de 10 bestaande MCP-functies. Zie het volledige
[bedieningsoverzicht](mcp-bedieningsoverzicht.md), inclusief expliciete grenzen en toolnamen.

De nieuwe nieuwsfeed-page/detail-API is nodig omdat de bestaande complete feed groter is dan
de veilige antwoordlimiet. Echte PostgreSQL/E2e bewijst eigenaarsscheiding, stabiele cursors bij
gelijke tijdstippen en inserts, kleine lijst, detaillezing en ongewijzigde leesvlaggen. Volledige
PNF Maven verify groen; de bestaande frontendlijst is niet gewijzigd en er is geen migratie.

De eigen Argo-sleutel is de enige specifieke Secret-leesuitzondering: GET op exact
argocd/robberts-assistent-local-user, geen andere Secrets en geen list. Tokenrotatie gebeurt
door de Argo-operator en de backend leest telkens het actuele token. Het bestaande globale
Argo-readonlybeleid blijft; sync is beperkt tot expliciete business-/acceptatieapps.

De GitHubcredential blijft in Software Factory. MCP/own app gebruiken dezelfde duurzame
claims vóór de normale REST-aanroep. Runpogingen en PR-HEAD/checks worden gecontroleerd;
alleen PR-merge heeft daarnaast de atomische verwachte-HEAD-voorwaarde bij GitHub. Geen vrije
URL-proxy, shell, workflowdefinitie- of secretbeheer. Bestaande kalender-/Docs-koppelingen zijn
alleen-lezen; MCP maakt ze niet ongemerkt schrijfbaar.

## Productiecontrole na uitrol

Op 5 december zijn 23 van 25 live verbindingstests vanuit de echte productiebackend groen.
Daaronder native-agents (mTLS), Argo, bank, facturatie, Firestore/storage, Google, OpenShift,
HKH, Product Factory en Personal News Feed. Dit zijn verbindingstests, geen bewijs dat alle
171 functies afzonderlijk in ChatGPT zijn uitgevoerd. De twee afwijkingen: de algemene Runtime-
verbindingstest antwoordt HTTP500 door een ontbrekend verplicht `taskType`-argument en de Software Factory-storylijst is groter dan de 2 MB-grens.
Deze ping is gecorrigeerd in de opvolg-PR; de gewone AI-route blijft bestaan voor appfuncties.
De aparte native codeagentroute werkt; de oude Runtime-MCP blijft nog actief tot de nieuwe route
met de echte ChatGPT-connector is bewezen.

De toestemmingspagina is via de gewone Google-login van de eigenaar bereikbaar en vraagt de
nieuwe scopes aan. Die zijn nog niet goedgekeurd. De echte telefoonfoto, app-/telefoonsynchronisatie
en native desktopzichtbaarheid zijn nog niet van begin tot eind bevestigd.

ChatGPT heeft op 5 december expliciet toestemming gekregen voor alle 41 aangevraagde scopes.
De echte ChatGPT-connector heeft daarna `sessions_capabilities` en beide `sessions_read`-
aanroepen succesvol uitgevoerd; overeenkomstige MCP-toolcalls staan in de backendlog.
De eigen OS-bestandscontrole had beide synthetische bewijsbestanden al onafhankelijk bevestigd.

Ook de echte `sessions_start`-route vanuit ChatGPT is bewezen: één Codex-sessie
`01a245ef-7405-7fb0-8404-e9cdace1050d` en één Claude-sessie
`256af5ec-c64b-4070-a170-b72040ae17c4` gaven de exact gevraagde synthetische testtekst terug.
Backendlogs bevestigen de twee starts en het teruglezen. Er zijn geen productiegegevens of
codewijzigingen voor deze modelproef gebruikt.

## Aanvullende echte MCP-controles

Vanuit de bestaande ChatGPT-testchat slagen ook `openshift_read` (deployments),
`argocd_application_read` (Synced/Healthy), `hkh_usage`, `feed_read` (50 kaartjes met cursor),
`home_states`, `home_allowed_actions` en `garden_beds_list`. Geen apparaat- of tuinmutaties
als test uitgevoerd. Nog niet bewezen: originele nieuwe telefoonfoto herkennen en opslaan,
app-/telefoonsynchronisatie van alle mutaties, zichtbaarheid van native sessies in de desktopapps
en starten na een echte reboot.

Na uitrol van de Runtime-pingcorrectie slagen 24/25 verbindingstests. De overgebleven fout is
gevonden bij het doorlezen van alle storypagina’s: bestaande projectkeys bevatten koppeltekens
zoals `hkh-autopilot-7`. Zowel producent als client krijgen dezelfde begrensde validatie, en
de regressietests gebruiken nu dit echte keypatroon. De gewone modelcatalogus van Runtime
antwoordt HTTP200; de native sessieroute is hiervan onafhankelijk.
