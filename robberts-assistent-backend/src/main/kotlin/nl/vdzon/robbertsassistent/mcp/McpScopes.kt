package nl.vdzon.robbertsassistent.mcp

/** Eén bron voor OAuth-discovery en de menselijke toestemmingspagina. */
object McpScopes {
    val descriptions: Map<String, String> = linkedMapOf(
        "notes:read" to "Notities en versiegeschiedenis lezen", "notes:write" to "Notities en documenten beheren",
        "bank:read" to "Eigen opgeslagen bankgegevens lezen; geen betalingen",
        "bank:write" to "Eigen indeling, labels en toelichting bij bankgegevens aanpassen; geen betalingen",
        "chat:read" to "Assistentgesprekken lezen", "chat:write" to "Een expliciete AI-beurt in de assistent starten",
        "garden:read" to "Moestuinbakken, geschiedenis en referentiefoto's lezen", "garden:write" to "Foto's en waarnemingen bij moestuinbakken bewaren",
        "invoices:read" to "Facturen lezen van de toegestane administraties; geen facturen wijzigen",
        "reminders:read" to "Reminders lezen", "reminders:write" to "Reminders beheren",
        "alarms:read" to "Alarmen lezen", "alarms:write" to "Alarmen beheren",
        "nutrition:read" to "Voeding en inzichten lezen", "nutrition:write" to "Voeding, gewicht en check-ins vastleggen",
        "diary:read" to "Dagboek en activiteit lezen", "diary:write" to "Dagboek en dutjes beheren",
        "calendar:read" to "Agenda lezen", "calendar:write" to "Agenda beheren",
        "documents:read" to "Google-documenten lezen", "documents:write" to "Google-documenten beheren",
        "watches:read" to "Websitezoekopdrachten en resultaten lezen", "watches:write" to "Websitezoekopdrachten beheren",
        "mower:read" to "Robotmaaierstatus lezen", "mower:write" to "Robotmaaier bedienen",
        "notifications:write" to "Notificaties sturen", "weather:read" to "Weer, wind, water, lucht en afvalinformatie lezen",
        "news:read" to "Nieuws lezen", "activity:read" to "Activiteiten lezen",
        "home:read" to "Home Assistant-entiteiten lezen", "home:write" to "Vrijgegeven Home Assistant-apparaten en scènes bedienen",
        "factory:read" to "Software Factory-stories lezen", "factory:write" to "Software Factory-stories en uitvoering beheren",
        "products:read" to "Product Factory-producten en opdrachten lezen", "products:write" to "Product Factory-opdrachten en processen beheren",
        "feed:read" to "Eigen nieuwsfeed en podcasts lezen", "feed:write" to "Eigen nieuwsfeed, zoekopdrachten en podcasts beheren",
        "hkh:read" to "HKH-beheerstatistieken en workflowlogs lezen", "hkh:write" to "Gekozen HKH-beheeracties uitvoeren",
        "operations:read" to "OpenShift, Argo CD en pipelines lezen", "operations:write" to "Expliciete uitrol- en pipelineacties uitvoeren",
        "sessions:read" to "Native Codex- en Claude-gesprekken lezen", "sessions:write" to "Native Codex- en Claude-gesprekken starten en bijsturen",
        "settings:read" to "Briefing en koppelingsstatus lezen", "settings:write" to "Expliciete appbeheeracties uitvoeren",
    )
}
