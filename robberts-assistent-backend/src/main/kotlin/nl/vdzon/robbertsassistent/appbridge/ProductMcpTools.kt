package nl.vdzon.robbertsassistent.appbridge

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import nl.vdzon.robbertsassistent.mcp.*
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class ProductMcpTools(private val mapper: ObjectMapper, @Qualifier("productDelegation") private val client: DelegatedAppClient) : McpToolProvider {
    private fun text(label: String, max: Int = 8000) = mapper.mcpString(label, max)
    private fun enum(vararg values: String) = text("Keuze", 100).also { it.set<JsonNode>("enum", mapper.valueToTree(values.toList())) }
    private fun id(a: JsonNode, field: String = "id") = a.path(field).asText().also { require(it.matches(Regex("[A-Za-z0-9_-]{1,128}"))) }
    private fun version() = mapper.createObjectNode().put("type", "integer").put("minimum", 0)
    private fun body(a: JsonNode, vararg remove: String) = a.deepCopy<ObjectNode>().also {
        it.put("idempotencyKey", a.path("requestId").asText()); it.remove(listOf("requestId") + remove)
    }
    private fun action(name: String, desc: String, schema: JsonNode, write: Boolean = false, perform: (JsonNode) -> JsonNode) =
        McpAction("products_$name", "products:${if (write) "write" else "read"}", desc, schema, write = write, openWorld = write,
            available = { client.configured }, execute = { a, _ -> McpOutput.json(mapper, perform(a)) })
    override fun tools(): List<McpAction> = listOf(
        action("list", "Lees producten waarvoor de gedelegeerde gebruiker rechten heeft.", mapper.mcpSchema()) { client.request("GET", "/api/products") },
        action("read", "Lees productonderdeel rechtstreeks. Antwoorden bevatten actuele versies voor veilige wijzigingen. Geen testcredentials of technische toegangstokens.",
            mapper.mcpSchema("productId" to text("Product-id", 128), "section" to enum(*sections.toTypedArray()), required = listOf("productId", "section"))) { a ->
            val section = a.path("section").asText().also { require(it in sections) }
            client.request("GET", "/api/products/${id(a, "productId")}" + if (section == "overview") "" else "/$section")
        },
        action("detail", "Lees één epic, story, productopdracht, gesprek of planning/design/dispatcher-run via een bestaand id.",
            mapper.mcpSchema("id" to text("Bestaand id", 128), "kind" to enum("epics", "stories", "product-requests", "conversations", "planning/sessions", "design/sessions", "dispatcher/sessions"), required = listOf("id", "kind"))) { a ->
            val kind = a.path("kind").asText().also { require(it in setOf("epics", "stories", "product-requests", "conversations", "planning/sessions", "design/sessions", "dispatcher/sessions")) }
            client.request("GET", "/api/$kind/${id(a)}")
        },
        action("my_actions", "Lees persoonlijke openstaande vragen, opdrachten en goedkeuringen.", mapper.mcpSchema()) { client.request("GET", "/api/my/actions") },
        action("create", "Maak een product met bestaande gebruikersrechten.", mapper.mcpSchema("name" to text("Naam", 300), required = listOf("name")), true) { a ->
            require(a.path("name").asText().isNotBlank()); client.request("POST", "/api/products", body(a))
        },
        action("assignment_save", "Bewaar de productopdracht en repository met versiecontrole. Lees eerst het huidige product en assignment.",
            mapper.mcpSchema("productId" to text("Product-id", 128), "goal" to text("Doel", 16000), "audience" to text("Doelgroep", 4000), "publicGitUrl" to text("Git-repository-URL zonder credentials", 1000), "expectedVersion" to version(), required = listOf("productId", "goal", "publicGitUrl", "expectedVersion")), true) { a ->
            val uri = java.net.URI(a.path("publicGitUrl").asText()); require(uri.scheme == "https" && uri.host != null && uri.userInfo == null && uri.query == null)
            client.request("PUT", "/api/products/${id(a, "productId")}/assignment", body(a, "productId"))
        },
        action("status_set", "Activeer/deactiveer een product; versie verplicht.", mapper.mcpSchema("productId" to text("Product-id", 128), "status" to enum("ACTIVE", "INACTIVE"), "expectedVersion" to version(), required = listOf("productId", "status", "expectedVersion")), true) { a ->
            client.request("PATCH", "/api/products/${id(a, "productId")}/status", body(a, "productId"))
        },
        action("automation_set", "Pauzeer of hervat automatische verwerking van een product. Hervatten kan AI-bouwtaken starten.", mapper.mcpSchema("productId" to text("Product-id", 128), "paused" to mapper.createObjectNode().put("type", "boolean"), "expectedVersion" to version(), required = listOf("productId", "paused", "expectedVersion")), true) { a ->
            client.request("PATCH", "/api/products/${id(a, "productId")}/automation", body(a, "productId"))
        },
        action("question_answer", "Beantwoord een openstaande productvraag rechtstreeks; geen advisor-model. De app controleert rol en versie.",
            mapper.mcpSchema("id" to text("Vraag-id", 128), "answer" to text("Antwoord", 16000), "expectedVersion" to version(), required = listOf("id", "answer", "expectedVersion")), true) { a ->
            client.request("POST", "/api/products/questions/${id(a)}/answer-directly", body(a, "id"))
        },
        action("epic_command", "Geef een epic expliciet goedkeuring, trek hem in, annuleer hem of vraag verfijning. Lees vooraf de actuele epic en verwachte versie. Goedkeuren alleen op verzoek.",
            mapper.mcpSchema("id" to text("Epic-id", 128), "command" to enum("approve", "product-owner-approval", "factory-owner-approval", "request-refinement", "withdraw", "cancel"), "reason" to text("Reden"), "expectedVersion" to version(), required = listOf("id", "command", "expectedVersion")), true) { a ->
            val command = a.path("command").asText().also { require(it in setOf("approve", "product-owner-approval", "factory-owner-approval", "request-refinement", "withdraw", "cancel")) }
            if (command in setOf("request-refinement", "withdraw", "cancel")) require(a.path("reason").asText().isNotBlank())
            client.request("POST", "/api/epics/${id(a)}/$command", body(a, "id", "command"))
        },
        action("process_run", "Start op verzoek één gewone productverwerkingsronde voor design, planning of dispatcher. Dit kan AI-taken en factory-stories starten.",
            mapper.mcpSchema("productId" to text("Product-id", 128), "process" to enum("design", "planning", "dispatcher"), required = listOf("productId", "process")), true) { a ->
            val process = a.path("process").asText().also { require(it in setOf("design", "planning", "dispatcher")) }
            client.request("POST", "/api/products/${id(a, "productId")}/$process/sessions/run")
        },
        action("replan", "Vraag herplanning aan met een concrete reden; start de normale planningfunctie.", mapper.mcpSchema("productId" to text("Product-id", 128), "reason" to text("Reden", 4000), required = listOf("productId", "reason")), true) { a ->
            require(a.path("reason").asText().isNotBlank()); client.request("POST", "/api/products/${id(a, "productId")}/planning/replan", body(a, "productId"))
        },
    )
    companion object { val sections = listOf("overview", "assignment", "signals", "questions", "meetings", "conversations", "product-requests", "epics", "stories", "backlog", "decisions", "planning/work-items", "planning/sessions", "design/sessions", "dispatcher/status", "dispatcher/attempts", "dispatcher/sessions", "schedule-runs") }
}
