package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import nl.vdzon.robbertsassistent.nativecontrol.NativeSessionClient
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8

@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class NativeMcpTools(private val mapper: ObjectMapper, private val client: NativeSessionClient) : McpToolProvider {
    private fun text(label: String, max: Int = 8000) = mapper.mcpString(label, max)
    private fun id(a: JsonNode, field: String = "sessionId") = a.path(field).asText().also { require(it.matches(Regex("[A-Za-z0-9_-]{1,128}"))) }
    private fun engine() = text("codex of claude", 20).also { it.set<JsonNode>("enum", mapper.valueToTree(listOf("codex", "claude"))) }
    private fun engine(a: JsonNode) = a.path("engine").asText().also { require(it in setOf("codex", "claude")) }
    private fun host(a: JsonNode) = a.get("host")?.asText()
    private fun body(a: JsonNode, vararg remove: String) = a.deepCopy<ObjectNode>().also { it.remove(listOf("host") + remove) }
    private fun action(name: String, description: String, schema: JsonNode, write: Boolean = false, perform: (JsonNode) -> JsonNode) =
        McpAction("sessions_$name", "sessions:${if(write) "write" else "read"}", description, schema, write = write, openWorld = write,
            available = { client.configured }, execute = { a, _ -> McpOutput.json(mapper, perform(a)) })
    private fun schema(vararg fields: Pair<String, JsonNode>, required: List<String> = emptyList()) = mapper.mcpSchema("host" to text("Hostnaam uit sessions_hosts; weglaten alleen wanneer er precies één host is", 64), *fields, required = required)
    override fun tools(): List<McpAction> = listOf(
        McpAction("sessions_hosts", "sessions:read", "Lees ingestelde native hosts. Leeg betekent niet aangesloten. Dit is geen Agent Runtime-queue en er wordt geen model gestart.", mapper.mcpSchema(), execute = { _, _ -> McpOutput.json(mapper, mapOf("hosts" to client.hosts())) }),
        action("capabilities", "Lees de echte mogelijkheden en beperkingen per provider/host. Een ontvangen opdracht bewijst geen afgeronde beurt, groene tests of deployment. Bestaande elders beheerde chats worden niet door een tweede schrijver overgenomen.", schema()) { a -> client.request(host(a), "GET", "/native/v1/capabilities") },
        action("projects", "Lees bestaande projectmappen onder de gitroot op deze Mac.", schema()) { a -> client.request(host(a), "GET", "/native/v1/projects") },
        action("project_create", "Maak op expliciet verzoek een nieuwe lokale projectmap met lege Git-repository. Publiceert niets. Start daarna een eigen Codex- of Claude-sessie.", schema("project" to text("Nieuwe mapnaam", 81).put("pattern", "^[A-Za-z0-9][A-Za-z0-9_-]{0,80}$"), required = listOf("project")), true) { a -> client.request(host(a), "POST", "/native/v1/projects/create", body(a)) },
        action("list", "Lees lokale native gesprekken, inclusief bestaande historie. Gebruik nextCursor voor vervolgpagina's; een lege gefilterde pagina kan nog een vervolg hebben. Algemene claude.ai-chats vallen buiten deze API.",
            schema("engine" to engine(), "cursor" to text("Optionele vervolgcursor", 1000), "search" to text("Zoektekst", 200), required = listOf("engine"))) { a ->
            val query = listOf("engine", "cursor", "search").filter { a.has(it) }.joinToString("&") { "$it=${URLEncoder.encode(a.path(it).asText(), UTF_8)}" }
            client.request(host(a), "GET", "/native/v1/sessions?$query")
        },
        action("read", "Lees gebruikers-/assistenttekst en echte beurtstatus. Momentopnamen kunnen achterlopen op live activiteit; gebruik runtimeStatus en observedStatus. Geen verborgen redenering of ruwe tooluitvoer.",
            schema("engine" to engine(), "sessionId" to text("Gespreks-id", 128), "cursor" to text("Vervolgcursor", 1000), required = listOf("engine", "sessionId"))) { a ->
            client.request(host(a), "GET", "/native/v1/sessions/${engine(a)}/${id(a)}" + if(a.has("cursor")) "?cursor=${URLEncoder.encode(a.path("cursor").asText(), UTF_8)}" else "")
        },
        action("start", "Start op een expliciete codeopdracht een eigen native sessie in het gekozen project. Andere repos zijn leescontext. Geen Dockerjob of extra routeringsmodel. Alleen ontvangst bevestigen; echte uitvoering volgen met sessions_read. Publicatie/uitrol vergt een expliciete opdracht.",
            schema("engine" to engine(), "project" to text("Bestaande projectmap uit sessions_projects", 128), "message" to text("Concrete codeopdracht en acceptatiecriteria", 16000), "title" to text("Optionele chattitel", 200), "model" to text("Optionele expliciete modelkeuze; standaard providerkeuze, geen fallback", 100), required = listOf("engine", "project", "message")), true) { a -> client.request(host(a), "POST", "/native/v1/sessions/start", body(a)) },
        action("message", "Stuur een vervolg naar een door de API beheerde sessie. Codex live bijsturen vereist het actuele expectedTurnId; Claude levert een SDK-vervolgbericht en biedt geen bewezen live-steer-pariteit met willekeurige UI-processen.",
            schema("engine" to engine(), "sessionId" to text("Beheerd gespreks-id", 128), "message" to text("Vervolgopdracht", 16000), "expectedTurnId" to text("Alleen Codex: actuele actieve beurt bij live bijsturen", 128), required = listOf("engine", "sessionId", "message")), true) { a ->
            client.request(host(a), "POST", "/native/v1/sessions/${engine(a)}/${id(a)}/message", body(a, "engine", "sessionId"))
        },
        action("interrupt", "Vraag op expliciet verzoek onderbreking van een beheerde sessie. Gesprek blijft bewaard; ontvangst is nog geen bewijs dat alle processen zijn gestopt.",
            schema("engine" to engine(), "sessionId" to text("Beheerd gespreks-id", 128), "turnId" to text("Actuele Codex-beurt; niet nodig bij Claude", 128), required = listOf("engine", "sessionId")), true) { a ->
            client.request(host(a), "POST", "/native/v1/sessions/${engine(a)}/${id(a)}/interrupt", body(a, "engine", "sessionId"))
        },
        action("approvals", "Lees concrete openstaande providergoedkeuringen of vragen. Vraag Robbert expliciet om een beslissing; keur jezelf nooit goed.", schema("engine" to engine(), required = listOf("engine"))) { a -> client.request(host(a), "GET", "/native/v1/approvals?engine=${engine(a)}") },
        action("approval_reply", "Beantwoord één actuele goedkeuringsvraag uitsluitend NA Robberts expliciete beslissing over die getoonde actie. Geen generieke toestemming afleiden uit een codeopdracht. Gebruik decision OF answers.",
            schema("engine" to engine(), "approvalId" to text("Actueel goedkeurings-id", 128), "decision" to text("accept/decline/cancel", 20).also { it.set<JsonNode>("enum", mapper.valueToTree(listOf("accept", "decline", "cancel"))) },
                "answers" to mapper.createObjectNode().put("type", "object").put("maxProperties", 20).also { it.set<JsonNode>("additionalProperties", text("Expliciet antwoord per vraag-id", 4000)) }, required = listOf("engine", "approvalId")), true) { a ->
            client.request(host(a), "POST", "/native/v1/approvals/${engine(a)}/${id(a, "approvalId")}/reply", body(a, "engine", "approvalId"))
        },
        action("claude_handoff", "Draag een afgeronde beheerde Claude-sessie op verzoek over naar de desktopapp. Beëindigt het API-schrijfrecht voor dit gesprek om twee schrijvers te voorkomen. Controleer daadwerkelijke UI-zichtbaarheid apart.",
            schema("sessionId" to text("Beheerd Claude-gespreks-id", 128), required = listOf("sessionId")), true) { a -> client.request(host(a), "POST", "/native/v1/sessions/claude/${id(a)}/handoff", body(a, "sessionId")) },
    )
}
