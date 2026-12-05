package nl.vdzon.robbertsassistent.appbridge

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.mcp.*
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8

@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class HkhMcpTools(private val mapper: ObjectMapper, @Qualifier("hkhDelegation") private val client: DelegatedAppClient) : McpToolProvider {
    private fun text(label: String, max: Int = 200) = mapper.mcpString(label, max)
    private fun output(data: JsonNode) = McpOutput.json(mapper, mapOf("data" to data, "retrievedAt" to java.time.Instant.now().toString(),
        "coverage" to "Alleen centraal ingeleverde HKH-workflowlogging. Lokale DEBUG/TRACE-bestanden ontbreken; controleer sources en overview voor volledigheid en laatste ontvangst."))
    override fun tools(): List<McpAction> = listOf(
        McpAction("hkh_usage", "hkh:read", "Lees adminstatistieken met aantallen zoekopdrachten en gebruik over vandaag, 7 en 30 dagen.", mapper.mcpSchema(), available = { client.configured }, execute = { _, _ -> output(client.request("GET", "/api/admin/dashboard")) }),
        McpAction("hkh_workflow_logs", "hkh:read", "Lees centrale workflowlogcategorie, met cursor/filter en broninformatie. Vraag sources en app-logs/overview op voordat je afwezigheid van fouten concludeert. Vervolg paginering met before wanneer aanwezig.",
            mapper.mcpSchema("category" to text("Categorie").also { it.set<JsonNode>("enum", mapper.valueToTree(categories)) },
                "source" to text("Optionele bron"), "computer" to text("Optionele computer"), "level" to text("Optioneel INFO/WARN/ERROR", 20),
                "version" to text("Optionele versie"), "q" to text("Zoektekst", 500), "before" to text("Cursor van de vorige pagina", 200), "kind" to text("Sessiesoort"),
                "limit" to mapper.createObjectNode().put("type", "integer").put("minimum", 1).put("maximum", 200), required = listOf("category")),
            available = { client.configured }, execute = { a, _ ->
                val category = a.path("category").asText().also { require(it in categories) }
                val allowed = when (category) { "app-logs" -> listOf("source", "computer", "level", "version", "q", "before", "limit"); "sessions" -> listOf("kind", "source", "limit"); else -> listOf("limit") }
                val query = allowed.filter { a.has(it) }.joinToString("&") { "$it=${URLEncoder.encode(a.path(it).asText(), UTF_8)}" }
                output(client.request("GET", "/api/admin/workflow-log/$category" + if (query.isEmpty()) "" else "?$query"))
            }),
        McpAction("hkh_workflow_detail", "hkh:read", "Lees volledige sessie of instellingenwijziging via een id uit de centrale loglijst.",
            mapper.mcpSchema("category" to text("sessions of settings-changes").also { it.set<JsonNode>("enum", mapper.valueToTree(listOf("sessions", "settings-changes"))) }, "id" to text("Id", 128), required = listOf("category", "id")),
            available = { client.configured }, execute = { a, _ ->
                val category = a.path("category").asText().also { require(it in setOf("sessions", "settings-changes")) }
                val id = a.path("id").asText().also { require(it.matches(Regex("[A-Za-z0-9_-]{1,128}"))) }
                output(client.request("GET", "/api/admin/workflow-log/$category/$id"))
            }),
        McpAction("hkh_requests", "hkh:read", "Lees maximaal 200 recente zoek-/AI-aanroepen uit het adminlog. Dit is een begrensd venster, geen volledige historie.", mapper.mcpSchema(), available = { client.configured }, execute = { _, _ -> output(client.request("GET", "/api/admin/requests?limit=200")) }),
    )
    companion object { val categories = listOf("logins", "sources", "sessions", "app-logs", "app-logs/overview", "app-logs/versions", "settings-changes", "version-changes") }
}
