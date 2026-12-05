# ChatGPT koppelen aan Robberts assistent

> Nieuw ontwerpvoorstel van 5 december 2026: één MCP-ingang plus native UI-sessies via
> beveiligde REST. Zie [onderzoek en volledige bedieningsmatrix](bediening-en-native-sessies-2026-12-05.md).
> De tekst hieronder beschrijft de bestaande, nog actieve MCP-implementatie.

Status 2 december 2026: de echte backendkoppeling staat in productie (actuele
loginfix in image `sha-50cd65d`). De OAuth-metadata is extern bereikbaar; een
anonieme MCP-aanroep krijgt 401 met de juiste OAuth-challenge. De Google-login
met het door Robbert gekozen account is doorlopen. Robbert bevestigde dat de
koppeling werkt; het backendlog bevat echte aanroepen van `bank_transactions`,
`notes_list` en `notes_read`. Er zijn geen bank- of notitie-inhouden in dit
document opgenomen. De afzonderlijke
synthetische proef werkt al via ChatGPT-web, Pixel-app en volgens Robbert via spraak.

## Verdeling

```mermaid
flowchart LR
  C[ChatGPT op Pixel of web] -->|OAuth| A[MCP in robberts-assistent]
  A --> N[Notities]
  A --> B[Eigen bankgegevens lezen]
  A --> H[Assistentgesprekken]
  C -. aparte OAuth-koppeling .-> R[MCP in agent-runtime]
  R -.-> X[Codex of Claude]
```

Desktop Commander wordt hiervoor niet gebruikt en blijft gepauzeerd. De
MCP-server van Robberts assistent start geen Codex/Claude-sessies. Bank- en notitievragen gaan direct
naar de bestaande applicatieservices, zonder extra assistentmodel. `chat_start`
is een bewuste opdracht aan het bestaande assistentmodel en kan zijn bestaande
acties uitvoeren. Het start geen directe codeopdracht.

## Rechten

| Scope | Functies |
|---|---|
| `notes:read` | `notes_list`, `notes_read` |
| `notes:write` | `notes_update`: volledige tekst vervangen met verwachte hash en atomische controle van de gelezen tekst |
| `bank:read` | `bank_accounts`, `bank_transactions`: bestaande gegevens, begrensd, met laatste synchronisatie; geen betalingen |
| `chat:read` | `chat_list`, `chat_read`: recente gesprekken en begrensde teksthistorie |
| `chat:write` | `chat_start`, `chat_result`: bestaande assistentacties zoals notities, reminders, eten en maaier/push; integratiefuncties voor bank/infrastructuur/code staan voor deze beurt uit |

De server is expliciet voor **één ingestelde eigenaar**. Bestaande notities en
gesprekken zijn applicatiebreed opgeslagen; ze worden niet als multi-user-opslag
gepresenteerd. De OAuth-identiteit moet de ingestelde eigenaar én een toegestane
Google-identiteit zijn. Het model kan geen e-mailadres kiezen. BankService
controleert bovendien de bankeigenaar.

De ingestelde MCP-eigenaar is `robbertvdzon@gmail.com`, het account dat Robbert
voor deze verbinding gebruikt. Dit adres stond al op de bestaande app-allowlist;
de allowlist is hiervoor niet uitgebreid. Het andere toegestane app-adres wordt
hier niet automatisch dezelfde OAuth-identiteit.

OpenShift-, GitHub- en databaseonderzoek zijn voorbereid in de bestaande
integratieservice, maar worden in deze eerste MCP-versie nog niet als tools
aangeboden. Daarvoor moeten de afzonderlijke leesaccounts/RBAC, databronnen en
kolommen eerst concreet worden ingericht. De afzonderlijke Agent-runtime-MCP is gebouwd
in [PR 9](https://github.com/robbertvdzon/agent-runtime/pull/9): vaste tenant, eigen OAuth,
Codex/Claude-opdrachten en codewerk met een eigen werkbranch en repositorycontroles.
Alle 127 Runtime-tests slagen; de nieuwe worker is op macbook-server geïnstalleerd en online.
Op 3 december 2026 is ook die tweede ChatGPT-verbinding bevestigd met de drie agent-scopes.
ChatGPT startte succesvol één Codex- en één Claude-opdracht en haalde hun echte resultaten op;
beide Runtime-jobs eindigden als `SUCCEEDED`. De tests gebruikten geen repository of persoonlijke
gegevens. Live codepublicatie en Pixel-spraak met de tweede koppeling zijn hiermee niet getest. Zie de
[Runtime-documentatie](https://github.com/robbertvdzon/agent-runtime/blob/main/docs/mcp-koppeling.md).
De huidige assistentverbinding is met `notes:read` en `bank:read` getest; de overige
scopes vereisen hun eigen toestemming. De oudere desktop-opdrachtregistratie is
geen werkende runner en maakt geen deel uit van deze MCP-koppeling.

## Authenticatie

Spring Authorization Server verwerkt authorization-code, PKCE, clientbinding,
redirectcontrole, tokenverval, refreshrotatie en revocation. De client is vooraf
geregistreerd; openbare dynamische clientregistratie staat uit. Alleen de exacte
ChatGPT-callback wordt geaccepteerd. De enige resource is de eigen `/mcp`-URL;
opgegeven andere resources worden geweigerd en access tokens krijgen die vaste
audience. Gewone app-/desktop-/AI-tokens zijn geen MCP-token.

Google-login gebruikt de bestaande verificatie en allowlist, aangevuld met een
eenmalige nonce, CSRF, Origin-controle en sessierotatie. Iedere nieuwe verbinding
toont een Nederlands toestemmingsscherm. Een access token geldt tien minuten;
refresh tokens roteren en de volledige grant heeft een vaste eindtijd van zeven
dagen. Daarna opnieuw koppelen. Meer → ChatGPT-toegang toont actieve grants en
kan ze verwijderen, waardoor zowel access als refresh onbruikbaar worden.
Een al gestarte assistentbeurt wordt door intrekken niet teruggedraaid.

De loginpagina gebruikt `Referrer-Policy: strict-origin-when-cross-origin`, zoals
[Google Identity Services adviseert](https://developers.google.com/identity/gsi/web/guides/get-google-api-clientid).
De header `no-referrer` verbergt ook de herkomstinformatie die GIS voor zijn
controle nodig heeft. Loginweigeringen loggen uitsluitend een vaste reden
(origin, verlopen sessie, eigenaar of nonce), nooit het Google-token.

Firestore bewaart OAuth-staat met AES-256-GCM; tokenindexen bevatten alleen hashes.
Een revisiecheck in een Firestore-transactie voorkomt dat twee gelijktijdige
code-/refreshuitwisselingen elkaars wijzigingen overschrijven. De encryptiesleutel
staat afzonderlijk in de deploymentsecret. De geauthenticeerde serverstaat bevat
Java-serialisatie van Spring Security-objecten met een begrensd klassenfilter.
Een incompatibele frameworkupgrade of sleutelrotatie vereist opnieuw koppelen;
beschadigde staat geeft geen toegang. Configureer Firestore TTL voor `expiresAt`
op `mcp-oauth-state` en `mcp-oauth-index`; vervallen records worden ook zonder
TTL al geweigerd, maar TTL verzorgt de fysieke opruiming.

De browserlogin heeft een kortlevende HttpSession. Bij herstart of wisseling van
pod tijdens login moet die flow opnieuw worden gestart. Bestaande afgeronde
grants staan in Firestore en blijven bruikbaar. De huidige deployment heeft één
replica; voor meerdere replica's is gedeelde login-sessieopslag nodig.

## Configuratie en activering

Zonder `RA_MCP_ENABLED=true` staan de MCP- en logincontrollers uit. Bestaande
app-API's blijven hun AuthService-controle houden. Bij activering zijn verplicht:

| Variabele | Waarde |
|---|---|
| `RA_MCP_PUBLIC_URL` | `https://robberts-assistent.vdzonsoftware.nl` (zonder pad) |
| `RA_MCP_OWNER` | Bestaand toegestaan Google-e-mailadres van de eigenaar |
| `RA_MCP_CLIENT_SECRET_HASH` | `{bcrypt}` gevolgd door de BCrypt-hash van een nieuw, willekeurig clientgeheim |
| `RA_MCP_CALLBACK_URL` | Exacte HTTPS-callback die ChatGPT in zijn MCP-formulier toont |
| `RA_MCP_STORAGE_KEY` | Base64 van 32 cryptografisch willekeurige bytes |

Daarnaast moet de bestaande Firestore-configuratie actief zijn. Preview-login
met overgeslagen Google-auth is expliciet niet toegestaan. Geen productiekeys
naar previews of Agent Runtime-jobs kopiëren.

`uv run tools/setup-mcp-secret.py --owner <eigenaar> --callback <ChatGPT-callback>`
maakt de afzonderlijke `deploy/base/sealed-secret-mcp.yaml`, zonder Reflector-
annotaties. Het ruwe clientgeheim staat alleen in het genegeerde lokale bestand
`.keys/mcp-chatgpt-client.env` met modus 0600. De productiepatch verwijst naar de
aparte secret; de previewoverlay verwijdert die SealedSecret en zet MCP expliciet
uit. Het script past zelf niets toe in het cluster en hergebruikt bij herhaling
dezelfde sleutels; het roteert ze niet stilzwijgend.

De frontend-nginx proxy't `/mcp`, `/mcp/*`, `/oauth2/*` en de twee OAuth
well-known-paden naar de backend. MCP/OAuth-request-URL's worden daar niet
gelogd. Gebruik uitsluitend HTTPS en een vaste hostname. Google moet de bestaande
frontend-origin voor zijn client toestaan; een tijdelijke tunnel is hiervoor geen
vervanging.

Voeg in ChatGPT een eigen MCP-server toe met:

- URL: `https://robberts-assistent.vdzonsoftware.nl/mcp`
- OAuth-client-ID: `robberts-assistent-chatgpt`
- Clientgeheim: het nieuwe ruwe geheim (alleen aan ChatGPT geven; backend bewaart de hash).
- Registratie: eigen OAuth-client; authenticatie `client_secret_basic` of `client_secret_post`.
- Begin met `notes:read` en `bank:read`; voeg schrijven of assistentopdrachten bewust toe.

Controleer de callback vóór het activeren, meld als eigenaar bij Google aan en
kies de rechten. Test eerst een notitielijst of de eigen rekeningen. Een schrijfactie
is een afzonderlijk expliciet verzoek. Verifieer na intrekken dat oude tokens
401 krijgen. Herhaal de proef vanaf Pixel en spraak.

`chat_start` geeft direct een job-id; gebruik daarna `chat_result`. Start dezelfde
opdracht niet opnieuw bij vertraging. Jobs zelf staan zoals in de bestaande app
in het geheugen en kunnen bij herstart verdwijnen; gesprekken blijven bewaard.
Controleer in dat geval het gesprek vóór een herhaling. Foto's en geheugenbeheer
worden niet als MCP-tools aangeboden.

## Validatie

De nieuwe tests controleren de OAuth-keten tot een echte notitiefunctie, scope-
en tokenisolatie, verkeerde clientcredentials, PKCE/codehergebruik, refreshrotatie,
intrekken, login-CSRF/Origin/nonce/eigenaar, notitieconflicten, versleuteling,
opslagherstel en gelijktijdige staatwijzigingen. Tests gebruiken synthetische
gegevens en de in-memory implementatie van hetzelfde transactionele opslagcontract.
Ze bewijzen nog geen productie-Firestore-transactie of echte Google-browserlogin.

Backend: `mvn test` vanuit `robberts-assistent-backend`. Frontend: `flutter analyze`.
Leg de concrete productie-/Pixel-uitkomsten hieronder vast zodra die zijn getest.

De volledige backendset heeft 693 geslaagde tests onder Java 21, inclusief 17
nieuwe tests voor de MCP/OAuth-grenzen en de uitgeschakelde legacy-desktoproute.
De gerichte Flutter-analyse is schoon, drie widget-/routetests slagen en nginx
accepteert de proxyconfiguratie in zijn productie-baseimage. PR 57 is samengevoegd;
de productiebuilds en uitrol van backend en web zijn geslaagd.

Het actuele ChatGPT-formulier heeft voor deze vaste server callback
`https://chatgpt.com/connector/oauth/Dmmdk9-kCuzT` gegenereerd. Een callback van de
eerdere proeftunnel kan dus niet worden hergebruikt: controleer altijd de URL van
het formulier voor de daadwerkelijke server. De productie-SealedSecret is daarop
aangepast zonder clientgeheim of encryptiesleutel te roteren. Voor de eerste
koppeling staan alleen `notes:read` en `bank:read` geselecteerd; aanvullende
schrijf- en chatrechten kunnen daarna bewust worden verleend.
