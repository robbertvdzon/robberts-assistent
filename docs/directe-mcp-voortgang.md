# Directe MCP-bediening: bouwstatus

Datum: 5 december 2026. Volledige scope: [bedieningsplan](bediening-en-native-sessies-2026-12-05.md).
Deze tabel onderscheidt broncode en aansluiting. Nieuwe tools zijn nog niet in productie uitgerold.

| Onderdeel | Gebouwd in deze branch | Nog te doen vóór gereedmelding |
|---|---|---|
| Directe MCP-laag | Strikte JSON-schema's, scopes, capabilitycatalogus; geen routeringsmodel | Integratietest met de echte ChatGPT-connector na deployment |
| Schrijfacties | Duurzame Firestore-claim, AES-versleuteld antwoord, stabiele requestId, geen automatische herhaling bij onzekere uitkomst | Firestore-retentie vastleggen en productiecontrole |
| Moesbakfoto | Echte bakken/referentiefoto's, oorspronkelijke foto bewaren, vraag bij twijfel; officiële ChatGPT-fileParams | Echte telefoonfoto door de connector testen |
| Moestuinbeheer | Bakken aanmaken/bewerken/verwijderen, vastleggingen, achtergrond | Live vergelijken met app |
| Fotochat | Gesprekken/paginering/beelden lezen, leeg gesprek maken, tekst/foto bewaren zonder moestuinmodel | Live vergelijken met app |
| Notities | Bestaande lezen/bewerken plus aanmaken, hernoemen, verwijderen en versieherstel | Live controle met nieuwe scopes |
| Reminders/alarmen | Volledige ids; lijst, aanmaken, aanpassen, verwijderen | App-/telefoonsynchronisatie controleren |
| Voeding/dagboek/weer/agenda/documenten/maaier/nieuws/Strava | Rechtstreekse adapters voor bestaande servicetools; bestaande domein-AI bij maaltijden/correcties expliciet gemarkeerd | Aanvullende typed CRUD waar app meer kan dan bestaande tools |
| Briefing/koppelingen/nachtchecks/watches | Cache lezen zonder model, expliciete refresh, statussen en watchacties | Volledige instellingenpariteit controleren |
| Facturatie | MCP uitsluitend leesrecht met expliciete administratielijst; nieuw zuiver snapshotendpoint in facturatie-repo | Facturatie eerst uitrollen; administraties instellen |
| Software Factory | Stories/projecten/details/acties lezen; story maken, aanpassen, starten/queuen en commando's | Open vragen/verdere instellingen; live contractcontrole |
| Product Factory | Producten/opdrachten/epics/vragen/processen lezen en gerichte schrijfacties met versie/idempotentie | Eigen Google-delegatie aansluiten; overige appacties aanvullen |
| Personal News Feed | Artikelen/instellingen/bronnen/opdrachten/podcasts lezen; artikelacties, RSS, zoekopdrachten en podcasts | Eigen Google-delegatie aansluiten; categoriebeheer aanvullen |
| HKH | Adminstatistieken, requests, alle centrale workflowlogcategorieën/detail/filters | Eigen Google-delegatie aansluiten; paginering/freshness live controleren |
| Home Assistant | Toestanden, toegestane acties en begrensde apparaatbediening | Echte entiteiten/services controleren en functioneel testen |
| OpenShift/databases/GitHub lezen | Directe MCP-adapters voor bestaande beperkte leespoorten | Namespacecatalogus, RBAC, databaseleesaccounts en GitHub-token aansluiten |
| Argo CD/GitHub schrijven | Nog niet gebouwd | Concrete afgeschermde API-acties, tokens en integratietests |
| Native Codex/Claude | Codex App Server kan deze bestaande chat uitlezen (lokale read-only proef) | Beveiligde REST-service, sessiebeheer, UI-zichtbaarheid/bijsturen bewijzen, Mac-serverinstallatie |
| Runtime MCP verwijderen | Bewust nog actief | Pas na bewezen vervangende native route; bestaande Runtime-jobdienst behouden |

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
