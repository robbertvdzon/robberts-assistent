package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.briefing.BriefingService
import nl.vdzon.robbertsassistent.couplings.CouplingsService
import nl.vdzon.robbertsassistent.nightlychecks.NightlyChecksService
import nl.vdzon.robbertsassistent.watches.WatchService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class SettingsMcpTools(private val mapper: ObjectMapper, private val couplings: CouplingsService, private val checks: NightlyChecksService,
    private val briefing: BriefingService, private val watches: WatchService) : McpToolProvider {
    private fun text(label: String) = mapper.mcpString(label, 128)
    override fun tools(): List<McpAction> = listOf(
        McpAction("couplings_status", "settings:read", "Lees welke backendkoppelingen zijn ingesteld. Dit is configuratiestatus, geen bewijs dat een verbinding werkt. Geen secrets of modelaanroep.", mapper.mcpSchema(), execute = { _, _ -> McpOutput.json(mapper, couplings.statuses()) }),
        McpAction("nightchecks_read", "settings:read", "Lees geregistreerde nachtchecks met laatste uitslag, of de laatste 50 resultaten voor checkId. Dit start geen check of model.", mapper.mcpSchema("checkId" to text("Optionele check-id")), execute = { a, _ ->
            McpOutput.json(mapper, if (a.has("checkId")) checks.history(a.path("checkId").asText(), 50) ?: error("Check niet gevonden") else checks.list())
        }),
        McpAction("nightcheck_run", "settings:write", "Draai op verzoek één geregistreerde nachtcheck opnieuw. Dit bewaart de uitslag en kan meldingen versturen; geen uitrol of dataherstel.", mapper.mcpSchema("checkId" to text("Check-id uit nightchecks_read"), required = listOf("checkId")), write = true, execute = { a, _ -> McpOutput.json(mapper, checks.runNow(a.path("checkId").asText()) ?: error("Check niet gevonden")) }),
        McpAction("briefing_read", "settings:read", "Lees uitsluitend de opgeslagen briefing en actualiteitsdatum. Een lege cache blijft leeg: deze leesactie start geen AI-model.", mapper.mcpSchema(), execute = { _, _ -> McpOutput.json(mapper, mapOf("upcoming" to briefing.cachedUpcoming(), "health" to briefing.cachedHealth())) }),
        McpAction("briefing_refresh", "settings:write", "Ververs op expliciet verzoek de opgeslagen upcoming-briefing of health-briefing. Dit start de gewone briefingfuncties, inclusief bestaande domein-AI en caching. Voor rechtstreekse onderzoeksdata operations-tools gebruiken.",
            mapper.mcpSchema("section" to text("upcoming of health").also { it.set<JsonNode>("enum", mapper.valueToTree(listOf("upcoming", "health"))) }, required = listOf("section")), write = true, execute = { a, _ ->
                McpOutput.json(mapper, when(a.path("section").asText()) { "upcoming" -> briefing.refreshUpcoming(); "health" -> briefing.refreshHealth(); else -> error("Onbekend onderdeel") })
            }),
        McpAction("watches_read", "watches:read", "Lees websitezoekopdrachten met volledige ids, zoekcriteria en resultaten. Geen zoekopdracht of AI wordt gestart.", mapper.mcpSchema(), execute = { _, _ -> McpOutput.json(mapper, watches.list()) }),
        McpAction("watches_delete", "watches:write", "Verwijder op verzoek één websitezoekopdracht via volledig id.", mapper.mcpSchema("id" to text("Volledig id uit watches_read"), required = listOf("id")), write = true, execute = { a, _ ->
            val id = a.path("id").asText(); require(watches.list().any { it.id == id }); watches.delete(id); McpOutput.json(mapper, mapOf("deleted" to true, "id" to id))
        }),
        McpAction("watches_acknowledge", "watches:write", "Markeer het gevonden resultaat van een websitezoekopdracht als gezien via volledig id.", mapper.mcpSchema("id" to text("Volledig id uit watches_read"), required = listOf("id")), write = true, execute = { a, _ ->
            val id = a.path("id").asText(); require(watches.list().any { it.id == id }); McpOutput.json(mapper, watches.acknowledge(id))
        }),
    )
}
