# MCP-bedieningsoverzicht

Stand: 5 december 2026. Deze lijst komt uit de volledige geteste backendregistratie.
161 nieuwe/rechtstreekse tools, plus de 10 bestaande MCP-functies hieronder. Broncode,
serveraansluiting en de rechten in jouw ChatGPT-verbinding zijn afzonderlijke stappen.
Tijdens het schrijven staat de uitbreiding nog op PR58; actuele uitrolstatus staat in
[directe-mcp-voortgang.md](directe-mcp-voortgang.md).

ChatGPT → OAuth-MCP van Robberts assistent → getypeerde appservice of beveiligde REST.
Er zit geen tweede assistentmodel tussen voor routering. Een expliciete inhoudelijke functie
kan wel haar eigen AI gebruiken, zoals maaltijdanalyse, nieuwszoeken of productplanning;
dat staat bij de betreffende tool. Codeopdrachten gaan naar een eigen native sessie op de
Mac-server. De bestaande Runtime-jobdienst blijft voor andere applicaties bestaan.

| Onderdeel | Lezen | Schrijven/bedienen | Belangrijkste grens |
|---|---|---|---|
| Notities | Documenten, tekst, versies | Maken, hernoemen, verwijderen, wijzigen, herstellen | Tekstwijziging met huidige hash; geschiedenis blijft |
| Bank | Eigen opgeslagen rekeningen en transacties; categorieën over een periode, één categorie met aanbieders en boekingen, waar het geld heen gaat, noodzaak/luxe, saldoprognose en maandmails | Boekingen verplaatsen (ook als winkel- of tekstregel), label noodzaak/tussenin/luxe, eigen toelichting en tipstatus; vraagt het aparte recht `bank:write` | Geen betalingen; geen rekeningnummers in de uitvoer; start geen AI en haalt niets bij de bank op; vermeld laatste synchronisatie |
| Facturatie | Eigen vrijgegeven facturen, concepten, klantgegevens, regels en btw | Geen | Opgeslagen betaalstatus; geen bankmatching, factuurwijziging of PDF-download |
| Moestuin | Bakken, plattegrond, historie, referentiefoto's | Bakbeheer, waarnemingen, oorspronkelijke foto bewaren | ChatGPT herkent zelf en vraagt bij twijfel; JPEG/PNG tot 16 MiB |
| Fotochat | Gesprekken, berichten en beelden | Leeg gesprek maken, tekst/foto toevoegen | Opslaan zonder moestuinmodel te starten |
| Reminders/alarmen | Volledige ids en tijden | Maken, aanpassen, verwijderen | Verplaatste verlopen reminder wordt weer actief |
| Voeding/gewicht/check-ins | Maaltijdgegevens, dag/week/inzichten, activiteit/gewicht, check-ins | Maaltijd loggen/bevestigen/wijzigen/afstrepen/verwijderen, gewicht en check-ins, voedingsgeheugen | Maaltijdanalyse en leren/catalogisering zijn bestaande domein-AI; geen extra router |
| Dagboek/dutjes | Tijdlijn, dutjes en openstaande registratie | Vastleggen/start/stop/wijzig/verwijder via beschikbare tools | Geen algemene vrije databasewijzigingen |
| Activiteit | Opgeslagen stappen, energie, slaap, trainingen, syncdatum en Strava; wegingen met trend zonder pieken (`weight_history`) | Bestaande gewichtregistratie | MCP kan Health Connect op de telefoon niet zelf uitlezen of een telefoonsync afdwingen |
| Agenda/documenten | Bestaande gerichte Google-functies | Geen | Bestaande Google-koppeling is read-only; geen agenda-, document- of accountwijzigingen |
| Websites/watches | Opdrachten en resultaten | Maken, wijzigen, verwijderen en bevestigen | Beoordeling van een watch kan bestaande domein-AI gebruiken |
| Maaier/push/weer | Maaierstatus, weer/wind/water/lucht/afval | Gerichte maaierbediening en notificaties | Geen willekeurige apparaat-/shellcommando's |
| Briefing/koppelingen | Gecachte briefing, status en nachtchecks | Expliciete briefingrefresh en nachtcheck | Cache lezen start geen model; refresh kan domein-AI starten |
| Software Factory | Projecten, stories, details en open acties | Story maken/bewerken en expliciete uitvoercommando's | Geen algemene project-/secretbeheerproxy |
| Product Factory | Producten, opdrachten, signalen, vragen, epics, planning, kwaliteit en dispatcher | Product/opdracht/signalering, vraagantwoord/intrekken, goedkeuring, status/pauze/doorgifte/goedkeuringsbeleid en procesronde | Gewone rollen, versies en idempotentie; geen gebruikers-/rol- of agentcredentialbeheer |
| Personal News Feed | Gepagineerde artikelkaartjes, afzonderlijk artikel, instellingen/bronnen/opdrachten/podcasts | Artikelstatus/feedback/ster/verwijdering, categorieën/bronnen, zoekopdrachten en podcasts | Geen account-/wachtwoordbeheer; artikeltekst blijft onbetrouwbare data |
| HKH | Adminstatistieken, aanvragen, centrale workflowlogcategorieën/detail/paginering | Geen nieuwe beheerwrites | Geen willekeurige SQL of productielogin voor automatische testers |
| Home Assistant | Entiteitstatussen | Vrijgegeven light/switch/scene/media/climate-services | Allowlist; geen sloten, alarmcodes, templates of shell |
| OpenShift | Namespacemetadata, gekozen workloads, events en begrensde logs | Geen | Alleen expliciete namespaces; geen exec, resourcewijzigingen of algemene Secrets-toegang |
| Databases | Structuur en tabelstatistieken via twee views per vrijgegeven database | Geen | Geen zakelijke tabelrijen of vrije SQL; aanvullende views moeten expliciet worden vrijgegeven |
| Argo CD | Gezondheid, sync en live revisies van gekozen apps | Sync van expliciete commit op vrijgegeven businessapp | Geen root-/infrastructuursync, Application-bewerking, force/prune of annuleren zonder veilige operatievoorwaarde |
| GitHub | Workflows, recente runs/jobs, open PR's en PR-details | Run herhalen/annuleren, PR-merge met huidige HEAD en bestaande verplichte checks | Sleutel blijft in SF; geen algemene repository-, secrets- of workflowdefinitiebeheerproxy |
| Native Codex | Lokale chats op server, gebruikers-/assistenttekst en status | Eigen sessie starten/vervolgen/bijsturen/onderbreken, concrete goedkeuringsvraag beantwoorden | UI moet dezelfde host/daemon gebruiken; desktopzichtbaarheid apart te controleren |
| Native Claude | Lokale Code-/SDK-historie op server | Eigen sessie starten/vervolgen/onderbreken, idle UI-overdracht | Geen algemene claude.ai-webchats of gegarandeerde live-steer van externe UI-processen |

Toegevoegd op 7 december 2026: `bank_period_overview`, `bank_category_period`,
`bank_category_flow`, `bank_forecast`, `bank_month_mails`, `bank_needs` (lezen, `bank:read`),
`bank_transactions_move`, `bank_need_set`, `bank_category_note_set`, `bank_tip_status_set`
(schrijven, `bank:write`) en `weight_history` (`activity:read`). Het recht `bank:write` is nieuw:
vernieuw de ChatGPT-koppeling om het toe te kennen.

## Bestaande functies

`capabilities_list`, `notes_list`, `notes_read`, `notes_update`, `bank_accounts`,
`bank_transactions`, `chat_list`, `chat_read`, `chat_start`, `chat_result`.
`chat_start` alleen als je expliciet het assistentmodel wilt spreken; nooit als
routeringsomweg of om ontbrekende domeinrechten te omzeilen. De app-chat krijgt directe
beheeracties uitsluitend voor de expliciete operator met servergeautoriseerde context.
De MCP-chatroute krijgt die integratierechten niet.

## Rechten en uitkomst

Elke tool heeft een expliciete OAuth-scope. Nieuwe scopes worden niet stilzwijgend aan
bestaande grants toegevoegd: vernieuw na uitrol de ChatGPT-koppeling en kies zelf de rechten.
Nieuwe directe schrijfacties gebruiken een stabiele requestId; de bestaande notes_update gebruikt versiehashcontrole en chat_start blijft een afzonderlijke niet-idempotente AI-route. Dezelfde opdracht wordt niet opnieuw
uitgevoerd bij retry; bij onbekende uitkomst eerst toestand lezen. Claims krijgen geen TTL
die een oude opdracht opnieuw uitvoerbaar zou maken. Bevestig opslag/uitvoering pas na het
werkelijke antwoord en volg asynchrone taken tot hun echte eindstatus.

OpenShift-RBAC heeft één specifieke uitzondering op geen Secrets lezen: uitsluitend
`argocd/robberts-assistent-local-user`, voor de automatisch roterende eigen Argo API-sleutel.
Geen Secrets-list of andere Secret-toegang. Geen appcredentials naar codeagents/Runtime-jobs.
Native desktopbediening is door de computerbedieningstool geblokkeerd; de zichtbaarheid moet
Robbert in de app controleren. De service draait automatisch na gebruikerslogin; geen echte
reboot uitgevoerd en geen garantie vóór FileVault-ontgrendeling.

## Alle geregistreerde directe tools

### activity

| Tool | Recht | Type |
|---|---|---|
| `activity_days` | `activity:read` | Lezen |
| `activity_get_recent_activities` | `activity:read` | Lezen |

### alarms

| Tool | Recht | Type |
|---|---|---|
| `alarms_create` | `alarms:write` | Schrijven |
| `alarms_delete` | `alarms:write` | Schrijven |
| `alarms_list` | `alarms:read` | Lezen |
| `alarms_update` | `alarms:write` | Schrijven |

### calendar

| Tool | Recht | Type |
|---|---|---|
| `calendar_find_events` | `calendar:read` | Lezen |
| `calendar_upcoming_events` | `calendar:read` | Lezen |

### diary

| Tool | Recht | Type |
|---|---|---|
| `diary_correct_meal` | `diary:write` | Schrijven |
| `diary_delete_meal` | `diary:write` | Schrijven |
| `diary_delete_nap` | `diary:write` | Schrijven |
| `diary_end_nap` | `diary:write` | Schrijven |
| `diary_get_day_timeline` | `diary:read` | Lezen |
| `diary_log_nap` | `diary:write` | Schrijven |
| `diary_move_meal` | `diary:write` | Schrijven |
| `diary_set_meal_eaten` | `diary:write` | Schrijven |
| `diary_start_nap` | `diary:write` | Schrijven |
| `nap_update` | `diary:write` | Schrijven |
| `naps_day` | `diary:read` | Lezen |
| `naps_pending` | `diary:read` | Lezen |

### documents

| Tool | Recht | Type |
|---|---|---|
| `documents_read_doc` | `documents:read` | Lezen |

### factory

| Tool | Recht | Type |
|---|---|---|
| `factory_my_actions` | `factory:read` | Lezen |
| `factory_projects` | `factory:read` | Lezen |
| `factory_stories_list` | `factory:read` | Lezen |
| `factory_story_command` | `factory:write` | Schrijven |
| `factory_story_create` | `factory:write` | Schrijven |
| `factory_story_edit` | `factory:write` | Schrijven |
| `factory_story_read` | `factory:read` | Lezen |
| `factory_story_start` | `factory:write` | Schrijven |

### feed

| Tool | Recht | Type |
|---|---|---|
| `feed_article_read` | `feed:read` | Lezen |
| `feed_article_update` | `feed:write` | Schrijven |
| `feed_categories_save` | `feed:write` | Schrijven |
| `feed_podcast_create` | `feed:write` | Schrijven |
| `feed_podcast_delete` | `feed:write` | Schrijven |
| `feed_podcast_feeds_save` | `feed:write` | Schrijven |
| `feed_read` | `feed:read` | Lezen |
| `feed_request_command` | `feed:write` | Schrijven |
| `feed_request_create` | `feed:write` | Schrijven |
| `feed_rss_save` | `feed:write` | Schrijven |

### garden

| Tool | Recht | Type |
|---|---|---|
| `garden_bed_create` | `garden:write` | Schrijven |
| `garden_bed_delete` | `garden:write` | Schrijven |
| `garden_bed_entry_add` | `garden:write` | Schrijven |
| `garden_bed_read` | `garden:read` | Lezen |
| `garden_bed_update` | `garden:write` | Schrijven |
| `garden_beds_list` | `garden:read` | Lezen |
| `garden_chat_append` | `garden:write` | Schrijven |
| `garden_chat_create` | `garden:write` | Schrijven |
| `garden_chat_photo_read` | `garden:read` | Lezen |
| `garden_chat_read` | `garden:read` | Lezen |
| `garden_chats_list` | `garden:read` | Lezen |
| `garden_entry_delete` | `garden:write` | Schrijven |
| `garden_photo_read` | `garden:read` | Lezen |
| `garden_plan_background` | `garden:write` | Schrijven |

### hkh

| Tool | Recht | Type |
|---|---|---|
| `hkh_requests` | `hkh:read` | Lezen |
| `hkh_usage` | `hkh:read` | Lezen |
| `hkh_workflow_detail` | `hkh:read` | Lezen |
| `hkh_workflow_logs` | `hkh:read` | Lezen |

### home

| Tool | Recht | Type |
|---|---|---|
| `home_allowed_actions` | `home:read` | Lezen |
| `home_get_solar_status` | `home:read` | Lezen |
| `home_service_call` | `home:write` | Schrijven |
| `home_states` | `home:read` | Lezen |

### invoices

| Tool | Recht | Type |
|---|---|---|
| `invoice_read` | `invoices:read` | Lezen |
| `invoices_list` | `invoices:read` | Lezen |

### mower

| Tool | Recht | Type |
|---|---|---|
| `mower_get_mower_status` | `mower:read` | Lezen |
| `mower_park_mower` | `mower:write` | Schrijven |
| `mower_start_mowing` | `mower:write` | Schrijven |

### news

| Tool | Recht | Type |
|---|---|---|
| `news_get_latest_news` | `news:read` | Lezen |

### notes

| Tool | Recht | Type |
|---|---|---|
| `notes_create` | `notes:write` | Schrijven |
| `notes_delete` | `notes:write` | Schrijven |
| `notes_rename` | `notes:write` | Schrijven |
| `notes_restore` | `notes:write` | Schrijven |
| `notes_version_read` | `notes:read` | Lezen |
| `notes_versions` | `notes:read` | Lezen |

### notifications

| Tool | Recht | Type |
|---|---|---|
| `notifications_send_push` | `notifications:write` | Schrijven |

### nutrition

| Tool | Recht | Type |
|---|---|---|
| `checkin_delete` | `nutrition:write` | Schrijven |
| `checkin_record_at` | `nutrition:write` | Schrijven |
| `checkins_day` | `nutrition:read` | Lezen |
| `nutrition_day_read` | `nutrition:read` | Lezen |
| `nutrition_get_day_nutrition` | `nutrition:read` | Lezen |
| `nutrition_get_insights` | `nutrition:read` | Lezen |
| `nutrition_get_week_nutrition` | `nutrition:read` | Lezen |
| `nutrition_log_check_in` | `nutrition:write` | Schrijven |
| `nutrition_log_meal` | `nutrition:write` | Schrijven |
| `nutrition_log_weight` | `nutrition:write` | Schrijven |
| `nutrition_meal_confirm` | `nutrition:write` | Schrijven |
| `nutrition_meal_delete` | `nutrition:write` | Schrijven |
| `nutrition_meal_eaten` | `nutrition:write` | Schrijven |
| `nutrition_meal_read` | `nutrition:read` | Lezen |
| `nutrition_memory_read` | `nutrition:read` | Lezen |
| `nutrition_memory_update` | `nutrition:write` | Schrijven |
| `nutrition_photo_read` | `nutrition:read` | Lezen |
| `nutrition_reference_set` | `nutrition:write` | Schrijven |
| `nutrition_references` | `nutrition:read` | Lezen |

### operations

| Tool | Recht | Type |
|---|---|---|
| `argocd_application_read` | `operations:read` | Lezen |
| `argocd_applications` | `operations:read` | Lezen |
| `argocd_sync` | `operations:write` | Schrijven |
| `database_read` | `operations:read` | Lezen |
| `databases_list` | `operations:read` | Lezen |
| `github_pull_request_merge` | `operations:write` | Schrijven |
| `github_pull_requests` | `operations:read` | Lezen |
| `github_run_action` | `operations:write` | Schrijven |
| `github_run_jobs` | `operations:read` | Lezen |
| `github_runs` | `operations:read` | Lezen |
| `github_workflows` | `operations:read` | Lezen |
| `openshift_read` | `operations:read` | Lezen |
| `operations_catalog` | `operations:read` | Lezen |

### products

| Tool | Recht | Type |
|---|---|---|
| `products_assignment_save` | `products:write` | Schrijven |
| `products_automation_set` | `products:write` | Schrijven |
| `products_create` | `products:write` | Schrijven |
| `products_detail` | `products:read` | Lezen |
| `products_dispatching_set` | `products:write` | Schrijven |
| `products_epic_approval_mode_set` | `products:write` | Schrijven |
| `products_epic_command` | `products:write` | Schrijven |
| `products_list` | `products:read` | Lezen |
| `products_my_actions` | `products:read` | Lezen |
| `products_process_run` | `products:write` | Schrijven |
| `products_question_answer` | `products:write` | Schrijven |
| `products_question_withdraw` | `products:write` | Schrijven |
| `products_read` | `products:read` | Lezen |
| `products_replan` | `products:write` | Schrijven |
| `products_request_command` | `products:write` | Schrijven |
| `products_signal_create` | `products:write` | Schrijven |
| `products_status_set` | `products:write` | Schrijven |

### reminders

| Tool | Recht | Type |
|---|---|---|
| `reminders_create` | `reminders:write` | Schrijven |
| `reminders_delete` | `reminders:write` | Schrijven |
| `reminders_list` | `reminders:read` | Lezen |
| `reminders_update` | `reminders:write` | Schrijven |

### sessions

| Tool | Recht | Type |
|---|---|---|
| `sessions_approval_reply` | `sessions:write` | Schrijven |
| `sessions_approvals` | `sessions:read` | Lezen |
| `sessions_capabilities` | `sessions:read` | Lezen |
| `sessions_claude_handoff` | `sessions:write` | Schrijven |
| `sessions_hosts` | `sessions:read` | Lezen |
| `sessions_interrupt` | `sessions:write` | Schrijven |
| `sessions_list` | `sessions:read` | Lezen |
| `sessions_message` | `sessions:write` | Schrijven |
| `sessions_project_create` | `sessions:write` | Schrijven |
| `sessions_projects` | `sessions:read` | Lezen |
| `sessions_read` | `sessions:read` | Lezen |
| `sessions_start` | `sessions:write` | Schrijven |

### settings

| Tool | Recht | Type |
|---|---|---|
| `briefing_read` | `settings:read` | Lezen |
| `briefing_refresh` | `settings:write` | Schrijven |
| `couplings_status` | `settings:read` | Lezen |
| `nightcheck_run` | `settings:write` | Schrijven |
| `nightchecks_read` | `settings:read` | Lezen |

### watches

| Tool | Recht | Type |
|---|---|---|
| `watches_acknowledge` | `watches:write` | Schrijven |
| `watches_create_watch` | `watches:write` | Schrijven |
| `watches_delete` | `watches:write` | Schrijven |
| `watches_list_watches` | `watches:read` | Lezen |
| `watches_read` | `watches:read` | Lezen |
| `watches_update_watch` | `watches:write` | Schrijven |

### weather

| Tool | Recht | Type |
|---|---|---|
| `weather_get_air_quality_and_uv_forecast` | `weather:read` | Lezen |
| `weather_get_pollen_forecast` | `weather:read` | Lezen |
| `weather_get_rain_forecast_next_hours` | `weather:read` | Lezen |
| `weather_get_tide_extremes` | `weather:read` | Lezen |
| `weather_get_waste_pickups` | `weather:read` | Lezen |
| `weather_get_water_level_forecast` | `weather:read` | Lezen |
| `weather_get_weather_forecast` | `weather:read` | Lezen |
| `weather_get_wind_forecast_open_meteo_ijmuiden` | `weather:read` | Lezen |
| `weather_get_wind_forecast_windfinder_ijmuiden` | `weather:read` | Lezen |
| `weather_get_wind_waterinfo_ijmuiden` | `weather:read` | Lezen |
| `weather_get_wind_windfinder_ijmuiden` | `weather:read` | Lezen |


## Productiestatus op 5 december

PR58 is uitgerold (`sha-4139f0a`, Argo Synced/Healthy). Verbindingstests slagen voor 23/25
koppelingen. Dit is geen volledige functietest. Nieuwe ChatGPT-scopes wachten op toestemming;
de actuele [bouw- en aansluitstatus](directe-mcp-voortgang.md) noemt de resterende controles.
Software Factory krijgt een compacte gepagineerde lijst omdat de gewone storylijst te groot is.
