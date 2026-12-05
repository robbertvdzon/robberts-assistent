package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import org.springframework.stereotype.Component

/** Elke adapter roept een geautoriseerde applicatiefunctie aan, geen routeringsmodel. */
interface McpToolProvider { fun tools(): List<McpAction> }

data class McpAction(
    val name: String, val scope: String, val description: String, val schema: JsonNode,
    val write: Boolean = false, val openWorld: Boolean = false,
    val available: () -> Boolean = { true }, val fileParams: List<String> = emptyList(), val execute: (JsonNode, String) -> McpOutput,
)
data class McpOutput(val content: List<Map<String, Any>>, val isError: Boolean = false) {
    companion object {
        fun text(value: String) = McpOutput(listOf(mapOf("type" to "text", "text" to value)))
        fun json(mapper: ObjectMapper, value: Any?) = text(mapper.writeValueAsString(value))
        fun image(bytes: ByteArray, mime: String) = McpOutput(listOf(mapOf("type" to "image", "data" to java.util.Base64.getEncoder().encodeToString(bytes), "mimeType" to mime)))
    }
}
@Component
class McpTools(providers: List<McpToolProvider>, private val mapper: ObjectMapper) {
    private val validator = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
    val actions = providers.flatMap { it.tools() }.map { a ->
        if (!a.write) a else a.copy(schema = a.schema.deepCopy<ObjectNode>().apply {
            with("properties").set<JsonNode>("requestId", mapper.mcpString("Stabiele unieke opdracht-id; bij retry dezelfde id en argumenten gebruiken", 120).put("pattern", "^[A-Za-z0-9_-]{1,120}$"))
            withArray("required").add("requestId")
        }, description = a.description + " Gebruik een stabiele requestId. Bij een onzekere uitkomst eerst de toestand controleren.")
    }.also { all ->
        require(all.map { it.name }.distinct().size == all.size) { "Dubbele MCP-toolnaam" }
        all.forEach { require(it.name.matches(Regex("[a-z][a-z0-9_]{1,63}"))); validator.getSchema(it.schema) }
    }
    fun find(name: String) = actions.find { it.name == name }
    fun validate(action: McpAction, args: JsonNode): Boolean = args.isObject && validator.getSchema(action.schema).validate(args).isEmpty()
    fun catalog() = actions.map { a -> mapOf("name" to a.name, "scope" to a.scope, "write" to a.write, "available" to a.available()) }
}
internal fun ObjectMapper.mcpSchema(vararg fields: Pair<String, JsonNode>, required: List<String> = emptyList()): ObjectNode = createObjectNode().apply {
    put("type", "object"); put("additionalProperties", false)
    set<ObjectNode>("properties", createObjectNode().also { p -> fields.forEach { (k, v) -> p.set<JsonNode>(k, v) } })
    set<JsonNode>("required", valueToTree(required))
}
internal fun ObjectMapper.mcpString(description: String, max: Int = 8000): ObjectNode = createObjectNode().put("type", "string").put("description", description).put("maxLength", max)
