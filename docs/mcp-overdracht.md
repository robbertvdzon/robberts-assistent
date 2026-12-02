# Overdracht: MCP-server voor robberts-assistent

Status: werk in uitvoering, 2 december 2026. De gebruiker vraagt de huidige code
te pushen zodat een andere agent de MCP-server kan bouwen. De code staat op
`ai/assistent-platform-wip`, niet op main en niet in productie. Laat bestaande
productie-API's en Agent Runtime onaangeroerd tijdens de MCP-implementatie.

## Bruikbare ingang

`integrations/AssistantFunctions.kt` bevat:

- `AssistantFunctions.capabilities()`: projectcatalogus, beschikbare functies en argumentbeschrijvingen.
- `AssistantFunctions.execute(AssistantAccess, FunctionRequest)`: afhandeling van de functies.
- `GET /api/v1/assistant/functions`: catalogus, achter integratie-authenticatie.
- `POST /api/v1/assistant/functions`: functie uitvoeren met `action` en `arguments`.
- `AssistantFunctionTools`: dezelfde functies voor het bestaande assistent-chatmodel.

De MCP-server kan dezelfde service aanroepen; maak geen tweede implementatie van
bankzoeken of infrastructuuronderzoek. Geef de echte geauthenticeerde identiteit
door, nooit een e-mailadres dat het model als argument mag kiezen. Geef fouten
als toolfout terug, zonder ruwe exceptiontekst die secrets kan bevatten.

## Rechten en context

`auth/AuthService.kt` kent normale applicatiesessies en drie beperkte scopes:

- `assistant-chat`: gesprekken lezen en chatbeurten starten; geen directe integratie-API.
- `assistant-access`: chat en integratiefuncties, waaronder banklezen en codeopdrachten.
- `desktop-worker`: alleen lokale codeopdrachten ophalen en status terugmelden.

De normale Google-devicekoppeling staat in `auth/DesktopPairing.kt`.
`auth/DesktopDeviceRegistry` is de opslagpoort voor geregistreerde/intrekbare
verbindingen; `integrations/IntegrationDevices` bewaart uitsluitend tokenhashes
in Firestore (in-memory fallback voor tests). De MCP-server heeft nog een eigen,
passende authenticatie-/OAuth-aansluiting nodig. Maak daarvoor geen publieke
auth-bypass, en kopieer geen bestaande beheer- of AI/debug-token.

`AssistantAccess` is servercontext. Het chatpad geeft die ook aan asynchrone
beurten door. Gevoelige integratiefuncties markeren deze context zodat automatische
AI-titelgeneratie en geheugenupdates voor die beurt worden overgeslagen. Dit
voorkomt niet dat de expliciete chatinhoud zelf wordt opgeslagen of dat het
gebruikte AI-model de benodigde resultaten verwerkt.

## Wat de huidige code doet

- Bank: rekeningen/laatste saldi en begrensd transactiezoeken; gebruikt de bestaande
  `BankService.resolveOwner`-controle. Geen betalingen, koppelingen of categorisatiewijzigingen.
- OpenShift: vaste resource-soorten, geselecteerde velden, korte begrensde logs;
  geen secrets, vrije API-paden of container-exec. Leest met het backendserviceaccount.
- GitHub: laatste workflowruns en job-/stapstatus voor catalogusprojecten. Een
  optionele `RA_GITHUB_READ_TOKEN` is nodig voor private repositories. Nog geen logdownload.
- Databases: metadata en getypeerd begrensd tabellezen met aparte, expliciet
  geconfigureerde JDBC-leesverbindingen. Geen vrije SQL. Configuratie staat in
  `RA_INSPECTION_DATABASES_JSON`; credentials mogen nooit naar het model.
- Desktop: registratie, claim/lease en terugmelding voor **directe lokale**
  Codex-/Claude-sessies in Firestore. Dit zijn geen Agent Runtime-jobs.

## Wat nog ontbreekt of beoordeeld moet worden

1. De lokale CLI-sessierunner en de connector op de MacBook-server zijn nog niet
   geschreven. `sessions.start` registreert nu een opdracht die niemand uitvoert.
2. De bestaande Python-helper `tools/desktop-chat.py` ondersteunt nog alleen
   gesprekken en de oudere chat-only koppeling. Hij moet worden uitgebreid voor
   capabilities/functies en de nieuwe scopes; niet als al werkende integratie presenteren.
3. Geen productie-RBAC-uitbreiding, databaseleesaccounts of GitHub-readtoken ingericht.
   De nieuwe functies zijn nog niet live getest. Preview mag geen productiegegevens krijgen.
4. Catalogusbron is `robberts-infrastructure/assistant-catalog/projects.json`;
   `src/main/resources/assistant-catalog.json` is een eerste kopie, nog zonder synchronisatie.
5. Sessies moeten starten in `~/git`, andere repo's mogen geraadpleegd worden.
   Wijzigingen alleen in het doelproject. Dat vereist ook uitvoeringsbeveiliging,
   niet alleen een prompt. Geen productiecredentials of breed laptopprofiel doorgeven.
6. Nog geen ondersteuning om rechtstreeks elders gestarte Codex/Claude-sessies
   te importeren, geen native sessierunner, geen betrouwbare live processtatus.
7. Taskstatus `TURN_COMPLETED` bewijst uitsluitend het einde van een modelbeurt;
   tests, PR, merge en deployment hebben eigen bewijs nodig. Voorkom dubbel starten,
   behoud native sessie-id's en test herstel na crash/reboot vóór activering.
8. Beoordeel HTTP-foutafhandeling, uitgebreide invoervalidatie, per-scope bevoegdheden,
   limieten en audit vóór productie. Leesrechten en foutredactie zijn geen garantie
   dat vrije tekst in logs of toegestane databasekolommen nooit gevoelige inhoud bevat.
9. Nieuwe beveiligingstests voor integratiefuncties, bank-ownerisolatie, intrekken,
   scopes, taaklease/fencing en geheugenprivacy moeten nog worden uitgebreid.

## Desktop Commander: gepauzeerd

Desktop Commander Remote 0.3.4 en Node 24 staan op de MacBook-server. LaunchAgent
`nl.vdzon.desktop-commander` is geplaatst en gestart, maar apparaatverificatie is
niet bevestigd. Robbert heeft expliciet gevraagd hiermee te wachten. Niet alsnog
koppelen, herstarten of andere toegang instellen zonder zijn hervatting.
Automatisch starten betekent nu **na login**. Er is geen reboot getest en niets
aan FileVault of automatisch inloggen gewijzigd.

## Teststatus

De eerste beperkte Google-/chatkoppeling had 676 backendtests en 13 Python-tests
groen vóór de uitbreiding. De eerste volledige run met de nieuwe integraties had
675 geslaagde tests en één Modulith-afhankelijkheidscyclus. Dat is gecorrigeerd
door de auth-opslagpoort uit de integratiemodule te halen. Een nieuwe volledige
run is na deze correctie geslaagd: **676 tests, 0 failures, 0 errors, 0 skipped**.
De 13 bestaande Python-tests waren eveneens groen vóór deze backenduitbreiding.
Dit is geen bewijs dat alle nieuwe functionaliteit al afdoende gedekt of
productierijp is; gerichte tests voor de nieuwe rechten en functies ontbreken nog.
