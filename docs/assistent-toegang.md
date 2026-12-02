# Wat de assistent-chat kan lezen en schrijven

Gecontroleerd op 2 december 2026 aan de hand van de geregistreerde tools in
`assistant/ai/AiConfig.kt` en de bijbehorende `*Tools.kt`-implementaties.
Productie op `https://api.sno.lab.vdzon.com:6443`, namespace `robberts-assistent`,
draait backend-image `sha-7dc8f3d` (één ready replica). De toolregistratie van die
commit is gelijk aan die in checkout `bbe06cb`. Dit is een controle van de
beschikbare functies, geen live test van elke externe koppeling. Niet-ingestelde
koppelingen kunnen een stub, lege uitkomst of foutmelding geven.

## Via het chatmodel beschikbare functies

| Onderdeel | Lezen | Schrijven / uitvoeren | Grenzen |
|---|---|---|---|
| Notities | Documenten opsommen; standaarddocument en document op titel lezen | Volledige tekst vervangen; nieuw leeg document maken | Geen hernoemen, verwijderen, sorteren of versies terugzetten via de chat. Bestaande tekst eerst lezen; schrijven vervangt het hele document. |
| Herinneringen | Actieve herinneringen | Eenmalig/herhalend aanmaken en verwijderen | Geen bestaande reminder wijzigen of afronden via een aparte tool. |
| Wekkers | Actieve wekkers | Eenmalig/herhalend zetten en verwijderen | Afgaan is afhankelijk van de telefoon/app. |
| Eten | Dagoverzicht en dagtotalen; weekoverzicht | Eten/drinken vastleggen, in woorden verbeteren, tijdstip/dag verplaatsen, opgegeten percentage aanpassen, verwijderen | Verwijderen is definitief. Bestaande eetmomenten worden voor wijziging gezocht in de laatste 14 dagen. Geen expliciete bevestig-tool, foto's toevoegen of beheer van referentiegerechten. |
| Honger / energie | Dagboek-tijdlijn, verbanden | Check-in vastleggen | Geen bestaande check-in wijzigen/verwijderen. |
| Gewicht | Gewicht in tijdlijn / beschikbare overzichten | Gewicht voor een dag vastleggen | Geen aparte verwijder-tool. |
| Dutjes | Dagboek-tijdlijn | Starten, beëindigen, achteraf vastleggen en verwijderen | Wijzigen/verwijderen op kort id binnen 14 dagen. Een dutjeswekker wordt op de telefoon gezet/gewist zodra de app het ziet. |
| Garmin / beweging | Slaap, trainingen, stappen en verbruik via tijdlijn/weekoverzicht | Nee | Synchronisatie loopt via de app; de chat kan horlogegegevens niet wijzigen. |
| Verbanden | Berekende verbanden tussen eten, slaap, bewegen, honger en energie | Nee | Alleen wat de tool als tekst teruggeeft; geen willekeurige databaseanalyse. |
| Agenda | Aankomende afspraken; zoeken op trefwoord | Nee | Geen afspraken maken, wijzigen of verwijderen. |
| Google Docs | Documenttekst op opgegeven document-id | Nee | Geen Drive-zoekfunctie of documenten schrijven. |
| Langdurige zoekopdrachten | Alle watches en hun status | Nieuwe watch; titel, URL, instructie en notificatievoorkeur aanpassen | Geen verwijderen, handmatig controleren of vondst bevestigen via de chat. |
| Robotmaaier | Status | Maaien starten en parkeren | Alleen bij expliciet gebruikersverzoek; fysiek apparaat. |
| Strava | Recente activiteiten | Nee | Geen volledige vrije zoekfunctie of wijzigingen. |
| Software factory | Stories/status en actiepunten voor Robbert | Nee | Geen story maken, goedkeuring geven of Codex starten. |
| OpenShift | Clustergezondheid via bestaande koppeling | Nee | Geen terminal, willekeurige logs, deployment of clusterwijzigingen. |
| Wind | Waterinfo/Windfinder-metingen, Windfinder- en Open-Meteo-voorspelling voor IJmuiden | Nee | Specifieke bronnen/locatie. |
| Weer | Regen komende uren en weersverwachting bij moestuin Heemskerk | Nee | Specifieke locatie. |
| Getij | Waterhoogte en hoog-/laagwater bij IJmuiden | Nee | Specifieke locatie. |
| Luchtkwaliteit | Luchtkwaliteit, UV en pollen bij moestuin | Nee | Specifieke locatie. |
| Nieuws | NOS-nieuwskoppen | Nee | Geen algemene webzoekmachine. |
| Afval | Ophaalkalender | Nee | Bestaande adreskoppeling. |
| Push | Geen tool voor notificatiegeschiedenis | Push naar Robberts telefoon versturen | Geen berichten naar willekeurige ontvangers. |

## In de app/backend aanwezig, maar niet beschikbaar als chattool

- **Bankzaken:** geen banktool geregistreerd. De chat kan dus geen rekeningen,
  saldi, transacties, maand-/jaaroverzichten, planning of categorisatieregels lezen
  of wijzigen. De bank-API heeft die functies wel, onder `/api/v1/banking` en
  achter normale applicatie-authenticatie en de bankkoppeling. Dit is een ontbrekende
  functie in het chatmodel, geen bewijs dat Robberts banktoestemming ontbreekt.
  De afzonderlijke bankclassificatie-AI maakt de gegevens niet toegankelijk voor
  de gewone chat.
- **Zonneplan:** `ZonneplanTools.getSolarStatus` bestaat, maar staat niet in
  `AiConfig.defaultTools`; de gewone chat kan die functie niet aanroepen.
- **Facturatie:** module bestaat, maar geen tool voor de gewone assistent-chat.
- **Vacatures:** eigen zoek- en beoordelingsproces/API, geen chattools voor
  vacatures, zoekvoorkeuren of beoordelingen.
- **Moestuin:** eigen gesprekservice, geen chattool om de moestuin-gesprekken
  of -gegevens te beheren vanuit de algemene assistent.
- **Koppelingen, instellingen, AI-modellen, nachtchecks, updates en briefingbeheer:**
  geen algemene chattools om deze te lezen of te wijzigen. Een specifieke tool,
  zoals clustergezondheid, geeft slechts zijn eigen deel terug.
- **Geheugen en andere gesprekken:** de huidige gesprekshistorie en het algemene
  geheugen gaan automatisch mee in een chatbeurt. Het geheugen wordt na een beurt
  automatisch door een aparte AI bijgewerkt. Het chatmodel heeft geen tool om
  zelf andere gesprekken te zoeken/lezen of de volledige geheugentekst direct te
  beheren. De app heeft daar wel API's voor.
- **Laptop, repositories, Desktop Commander en Codex:** geen geregistreerde tools.
  Een gesprek met de assistent kan momenteel geen laptopopdracht uitvoeren.

## Wat een bericht naar de chat veroorzaakt

`POST /api/v1/assistant/chat/async` start een echte AI-beurt, met de huidige
geregistreerde tools. Een bericht is dus niet alleen tekst toevoegen aan een
archief: de AI kan er een notitie, reminder, maaieractie enzovoort door uitvoeren.
Vraag om een concrete handeling; een leesonderzoek geeft geen toestemming om
productiedata te wijzigen. Een gespreks-id laat de beurt in hetzelfde gesprek in
de app verschijnen. Zonder id maakt de API een nieuw gesprek.

## Bronnen

- `robberts-assistent-backend/src/main/kotlin/nl/vdzon/robbertsassistent/assistant/ai/AiConfig.kt`
- De 19 daar geregistreerde `*Tools.kt`-klassen; `ZonneplanTools` is niet geregistreerd.
- `assistant/AssistantController.kt`, `assistant/AssistantService.kt` en `assistant/AssistantChatJobs.kt`
- `banking/BankController.kt` en `auth/AuthService.kt`
