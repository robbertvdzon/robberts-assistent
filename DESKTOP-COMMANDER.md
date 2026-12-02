# Robberts-assistent gebruiken vanaf deze laptop

Gebruik bij vragen over Robberts assistentgesprekken het lokale commando:

```text
/Users/robbertvdzon/.local/bin/robberts-assistent status
/Users/robbertvdzon/.local/bin/robberts-assistent conversations --limit 20
/Users/robbertvdzon/.local/bin/robberts-assistent conversation GESPREK_ID
/Users/robbertvdzon/.local/bin/robberts-assistent chat --conversation GESPREK_ID --message-stdin
/Users/robbertvdzon/.local/bin/robberts-assistent job JOB_ID
```

`chat` leest het bericht uit stdin en geeft direct een `jobId` terug. Gebruik bij
terminaltools hun stdin-/procesinvoerfunctie, of een correct gequote heredoc met
letterlijke tekst. Interpoleer gebruikersinvoer nooit in shellcode. Zonder
`--conversation` ontstaat een nieuw gesprek in de app. Toon het uiteindelijke
antwoord pas als `job JOB_ID` status `DONE` heeft; meld `FAILED` als mislukt.
Voer vervolgstappen uit met de `conversationId` uit het resultaat. Verzend geen
berichten parallel naar hetzelfde gesprek: de backend biedt daarvoor nog geen
concurrencybescherming.

Een bericht start de AI in robberts-assistent; het is geen simpele archiefschrijfactie.
Die AI kan zijn tools gebruiken en daarmee echte wijzigingen doen. Verstuur daarom
alleen de concrete, door Robbert gevraagde opdracht. Een leesvraag blijft een
leesvraag. Lees geen gesprekken op eigen initiatief.

## Inloggen

Start op deze laptop:

```text
/Users/robbertvdzon/.local/bin/robberts-assistent connect
```

Het commando opent het koppelscherm op de normale app-origin. Vergelijk de code
met de terminal, meld je aan met je gewone Google-account (of gebruik de bestaande
app-sessie) en klik **Deze laptop koppelen**. Er hoeft geen token te worden gekopieerd.
Het verzoek verloopt na tien minuten. De laptop haalt de sessie éénmalig op met
een aparte, niet-getoonde device secret; de zichtbare code kan geen sessie ophalen.
Bij een podherstart tijdens het koppelen het commando opnieuw starten.

De backend moet eerst de nieuwe `/api/v1/auth/desktop-pair`-endpoints bevatten.
Een 404 vóór die deployment betekent dat deze functie nog niet op productie staat.

Als alternatieve handmatige import voor een bestaande applicatiesessie, in
een eigen terminal buiten ChatGPT:

```text
/Users/robbertvdzon/.local/bin/robberts-assistent login
```

De invoer blijft verborgen. De sessie wordt met één leesactie gecontroleerd en
staat daarna alleen in `~/.config/robberts-assistent/desktop-session.json`
(map 700, bestand 600). De CLI print de token nooit. Lees of print dit bestand
niet met Desktop Commander, en kopieer het niet naar prompts, repository's of
Agent Runtime-jobs. `logout` verwijdert de lokale kopie; het trekt een bestaande
server-sessie niet in. Bij verlopen sessie opnieuw via de gewone login aanmelden.

Zonder voltooide koppeling/import is de CLI niet aangemeld. Vraag Robbert niet om een
token in ChatGPT te plakken. De speciale AI/debug-token is geen permanente
koppeling: productielogin daarmee mag uitsluitend voor een expliciet toegestane,
begeleide taak. Lees `docs/agent-access.md` voordat die route wordt gebruikt.

De nieuwe koppelroute geeft een **server-side beperkte sessie** met scope
`assistant-chat`, geldig voor 30 dagen. Die werkt alleen op gesprekken opsommen,
één gesprek lezen, een chatbeurt starten en jobstatus opvragen. De gewone app-API
(inclusief bankzaken, instellingen, geheugenbeheer, foto's en gesprekken verwijderen)
weigert deze sessie. De sessie mag ook geen andere laptops koppelen. Een chatbeurt
kan wel de bestaande assistenttools uitvoeren op verzoek van de gebruiker.
Bij de alternatieve handmatige import van een gewone sessie blijven diens bestaande
applicatierechten gelden; de CLI beperkt dan alleen zelf zijn acties. Gebruik bij
voorkeur altijd `connect`.

## Fouten en grenzen

- Bij 401/403 stoppen en opnieuw aanmelden; geen database of cluster gebruiken
  om de toegangscontrole te omzeilen.
- Bij netwerkfouten na versturen het bericht niet automatisch opnieuw versturen.
  Het kan al zijn aangekomen; controleer job en gesprek om dubbele acties te voorkomen.
- `job` status staat op de backend in pod-geheugen en kan bij een herstart verloren
  gaan; gesprekken zelf zijn persistent.
- De CLI volgt geen HTTP-redirects met de Authorization-header.
- De helper ontsluit geen bankgegevens en geeft de assistent geen nieuwe tools.
  Zie [het lees-/schrijfoverzicht](docs/assistent-toegang.md).
- Dit is geen automatische overdracht aan Codex; de chat-API roept momenteel
  zelf het assistentmodel aan.

## Lokaal installeren en testen

Het uitvoerbare bestand is een symlink naar `tools/desktop-chat.py` in deze
checkout. Python 3 is de enige afhankelijkheid. Test zonder productiegegevens:

```sh
python3 -m unittest discover -s tools -p 'test_desktop_chat.py' -v
```
