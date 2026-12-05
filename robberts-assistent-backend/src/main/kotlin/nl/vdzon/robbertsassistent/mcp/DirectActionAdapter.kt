package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.integrations.DirectActionPort
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class DirectActionAdapter(private val tools: McpTools, private val operations: McpOperations, private val mapper: ObjectMapper) : DirectActionPort {
    override fun catalog(domain: String?): Any {
        if (domain == null) return tools.actions.groupBy { it.scope.substringBefore(':') }.map { (name, actions) ->
            mapOf("domain" to name, "actions" to actions.size, "configured" to actions.any { it.available() })
        }
        require(domain.matches(Regex("[a-z]{2,30}")))
        return tools.actions.filter { it.scope.substringBefore(':') == domain }.map {
            mapOf("name" to it.name, "description" to it.description, "schema" to it.schema, "available" to it.available())
        }
    }
    override fun execute(identity: String, name: String, arguments: Map<String, Any?>): Any {
        val action = tools.find(name) ?: error("Onbekende applicatieactie")
        val args: JsonNode = mapper.valueToTree(arguments)
        require(mapper.writeValueAsBytes(args).size <= 65536 && tools.validate(action, args)) { "Ongeldige actieargumenten" }
        return try {
            check(action.available())
            operations.execute(action, args, identity)
        } catch (_: Exception) {
            McpOutput(listOf(mapOf("type" to "text", "text" to "Uitkomst niet bevestigd. Controleer koppeling en toestand; start geen dubbele schrijfactie.")), true)
        }
    }
}
