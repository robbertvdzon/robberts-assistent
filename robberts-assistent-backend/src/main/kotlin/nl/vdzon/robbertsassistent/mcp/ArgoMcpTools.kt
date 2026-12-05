package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.argocd.ArgoClient
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class ArgoMcpTools(private val mapper: ObjectMapper, private val client: ArgoClient) : McpToolProvider {
    private fun text(description: String, max: Int = 100) = mapper.mcpString(description, max)
    override fun tools() = listOf(
        McpAction("argocd_applications", "operations:read", "Lees gezondheid, sync en echte revisies van vrijgegeven Argo-apps. Geen manifests, secrets of clustercredentials. Een onbekende status is geen gezonde status.", mapper.mcpSchema(), available = { client.configured }, execute = { _, _ -> McpOutput.json(mapper, client.list()) }),
        McpAction("argocd_application_read", "operations:read", "Lees actuele status en sourceHash van één vrijgegeven Argo-app. De hash is nodig om configuratiewijzigingen vóór een sync te detecteren.", mapper.mcpSchema("application" to text("Applicatienaam uit argocd_applications"), required = listOf("application")), available = { client.configured }, execute = { a, _ -> McpOutput.json(mapper, client.summary(client.application(a.path("application").asText()))) }),
        McpAction("argocd_sync", "operations:write", "Alleen op expliciet verzoek de opgegeven volledige commit-SHA synchroniseren voor een vrijgegeven app. Geen specwijziging, force of prune. Lees eerst appstatus; publicatie/uitrol is een afzonderlijke menselijke opdracht. Ontvangst bewijst geen geslaagde deployment.", mapper.mcpSchema("application" to text("Vrijgegeven applicatie"), "revision" to text("Expliciete volledige commit-SHA", 40).put("pattern", "^[a-f0-9]{40}$"), "expectedSourceHash" to text("sourceHash uit de laatste statuslezing", 64), required = listOf("application", "revision", "expectedSourceHash")), write = true, openWorld = true, available = { client.configured }, execute = { a, _ -> McpOutput.json(mapper, client.sync(a.path("application").asText(), a.path("revision").asText(), a.path("expectedSourceHash").asText())) }),
    )
}
