package nl.vdzon.robbertsassistent.homecontrol

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.config.AppSecrets
import nl.vdzon.robbertsassistent.apitransport.ApiHttpTransport
import nl.vdzon.robbertsassistent.mcp.*
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class HomeMcpTools(private val mapper: ObjectMapper, private val secrets: AppSecrets,
    @Value("\${RA_HOME_MCP_ENTITIES:light.*,switch.*,scene.*,media_player.*,climate.*}") entityPatterns: String,
    @Value("\${RA_HOME_MCP_SERVICES:light.turn_on,light.turn_off,switch.turn_on,switch.turn_off,scene.turn_on,media_player.media_play,media_player.media_pause,media_player.volume_set,climate.set_temperature,climate.set_hvac_mode}") serviceNames: String,
    private val transport: ApiHttpTransport = ApiHttpTransport("")) : McpToolProvider {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build()
    private val entities = entityPatterns.split(',').map(String::trim).filter(String::isNotBlank)
    private val services = serviceNames.split(',').map(String::trim).filter(String::isNotBlank).toSet()
    private val configured get() = !secrets.homeAssistantUrl.isNullOrBlank() && !secrets.homeAssistantToken.isNullOrBlank()
    internal fun allowedEntity(id: String) = id.matches(Regex("[a-z0-9_]+\\.[a-z0-9_]+")) && entities.any { pattern ->
        if (pattern.endsWith(".*")) id.startsWith(pattern.dropLast(1)) else id == pattern
    }
    private fun request(method: String, path: String, body: JsonNode? = null): JsonNode {
        check(configured)
        val builder = HttpRequest.newBuilder(URI(secrets.homeAssistantUrl!!.trimEnd('/') + path)).timeout(Duration.ofSeconds(20))
            .header("Authorization", "Bearer ${secrets.homeAssistantToken}").header("Content-Type", "application/json")
        val client = if(secrets.homeAssistantUrl!!.startsWith("https://")) transport.forUrl(secrets.homeAssistantUrl!!) else http
        val response = client.send(builder.method(method, body?.let { HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(it)) } ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofInputStream())
        val bytes = response.body().use { it.readNBytes(4_000_001) }
        check(response.statusCode() in 200..299) { "Home Assistant-actie niet bevestigd" }; require(bytes.size <= 4_000_000)
        return sanitize(if (bytes.isEmpty()) mapper.createObjectNode() else mapper.readTree(bytes))
    }
    internal fun sanitize(node: JsonNode): JsonNode = when {
        node.isObject -> mapper.createObjectNode().also { out -> node.fields().forEach { (k, v) ->
            if (!k.matches(Regex("(?i).*(token|password|secret|credential|api_key).*"))) out.set<JsonNode>(k, sanitize(v))
        } }
        node.isArray -> mapper.createArrayNode().also { out -> node.forEach { out.add(sanitize(it)) } }
        else -> node
    }
    override fun tools(): List<McpAction> = listOf(
        McpAction("home_states", "home:read", "Lees actuele Home Assistant-toestanden en apparaatnamen. Optionele entityId geeft één apparaat. Alleen data; geen actie. Gebruik nextOffset voor vervolgpagina's.",
            mapper.mcpSchema("entityId" to mapper.mcpString("Optioneel volledig entity-id", 200), "offset" to mapper.createObjectNode().put("type", "integer").put("minimum", 0).put("maximum", 100000)),
            available = { configured }, execute = { a, _ ->
                val id = a.path("entityId").asText()
                if (id.isNotBlank()) {
                    require(id.matches(Regex("[a-z0-9_]+\\.[a-z0-9_]+")))
                    McpOutput.json(mapper, request("GET", "/api/states/$id"))
                } else {
                    val data = request("GET", "/api/states"); val offset = a.path("offset").asInt(0); val page = data.drop(offset).take(100)
                    McpOutput.json(mapper, mapOf("states" to page, "total" to data.size(), "nextOffset" to if(offset + page.size < data.size()) offset + page.size else null, "retrievedAt" to java.time.Instant.now().toString()))
                }
            }),
        McpAction("home_allowed_actions", "home:read", "Lees welke services en apparaten via MCP bediend mogen worden. Overige HA-functies vereisen een bewuste uitbreiding van de backendconfiguratie.", mapper.mcpSchema(), available = { configured }, execute = { _, _ ->
            McpOutput.json(mapper, mapOf("services" to services.sorted(), "entities" to entities))
        }),
        McpAction("home_service_call", "home:write", "Bedien expliciet genoemde apparaten met een toegestane Home Assistant-service. Lees eerst home_allowed_actions en home_states. Noem de echte entity-id; geen willekeurige template, URL, shell of verborgen target. Antwoord bevestigt ontvangst door HA, niet de fysieke eindtoestand; lees die daarna opnieuw.",
            mapper.mcpSchema("service" to mapper.mcpString("domain.service uit de toegestane lijst", 100),
                "entityIds" to mapper.createObjectNode().put("type", "array").put("minItems", 1).put("maxItems", 30).also { it.set<JsonNode>("items", mapper.mcpString("Entity-id", 200)) },
                "data" to mapper.mcpSchema("brightness" to mapper.createObjectNode().put("type", "integer").put("minimum", 0).put("maximum", 255),
                    "temperature" to mapper.createObjectNode().put("type", "number").put("minimum", 5).put("maximum", 35),
                    "volume_level" to mapper.createObjectNode().put("type", "number").put("minimum", 0).put("maximum", 1),
                    "hvac_mode" to mapper.mcpString("off/heat/cool/auto/dry/fan_only/heat_cool", 30).also { it.set<JsonNode>("enum", mapper.valueToTree(listOf("off", "heat", "cool", "auto", "dry", "fan_only", "heat_cool"))) }),
                required = listOf("service", "entityIds")), write = true, openWorld = true, available = { configured && services.isNotEmpty() && entities.isNotEmpty() }, execute = { a, _ ->
                    val service = a.path("service").asText().also { require(it in services && it.matches(Regex("[a-z0-9_]+\\.[a-z0-9_]+"))) }
                    val ids = a.path("entityIds").map { it.asText().also { id -> require(allowedEntity(id) && id.substringBefore('.') == service.substringBefore('.')) } }
                    val body = mapper.createObjectNode().also { out -> a.get("data")?.fields()?.forEach { (k, v) -> out.set<JsonNode>(k, v) }; out.set<JsonNode>("entity_id", mapper.valueToTree(ids)) }
                    val result = request("POST", "/api/services/${service.replace('.', '/')}", body)
                    McpOutput.json(mapper, mapOf("accepted" to true, "service" to service, "entityIds" to ids, "reportedChanges" to result))
                }),
    )
}
