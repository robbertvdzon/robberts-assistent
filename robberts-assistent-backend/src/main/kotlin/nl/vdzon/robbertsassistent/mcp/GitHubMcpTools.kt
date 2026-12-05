package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.softwarefactory.SoftwareFactoryClient
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

/** GitHubcredential blijft bij de bestaande factory; dit is een getypeerde REST-aanroep zonder AI. */
@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class GitHubMcpTools(private val mapper: ObjectMapper, private val client: SoftwareFactoryClient) : McpToolProvider {
    private fun text(description: String, max: Int = 120) = mapper.mcpString(description, max)
    private fun number(description: String) = mapper.createObjectNode().put("type", "integer").put("minimum", 1).put("description", description)
    private fun project(a: JsonNode) = a.path("project").asText().also { require(it.matches(Regex("[A-Za-z0-9_-]{1,120}"))) }
    private fun id(a: JsonNode, key: String) = a.path(key).asText().also { require(it.matches(Regex("[0-9]{1,20}"))) }
    private fun read(name: String, kind: String, description: String, idField: String? = null) = McpAction("github_$name", "operations:read", description,
        mapper.mcpSchema("project" to text("Projectalias uit operations_catalog"), *if(idField == null) emptyArray() else arrayOf(idField to text("Optioneel positief numeriek id", 20).put("pattern", "^[0-9]{1,20}$")), required = listOf("project")),
        available = { client.configured }, execute = { a, _ ->
            val suffix = if(idField != null && a.has(idField)) "/${id(a,idField)}" else ""
            McpOutput.json(mapper, client.request("GET", "/api/v1/github-control/${project(a)}/$kind$suffix"))
        })
    override fun tools(): List<McpAction> = listOf(
        read("workflows", "workflows", "Lees maximaal 100 workflowdefinities van een vrijgegeven repository. Geen code, secrets of workflowwijzigingen."),
        read("runs", "runs", "Lees de 25 recentste GitHub-pipelineruns, of één run via runId. Inclusief run_attempt en commit-SHA. Beperkte selectie is geen volledige historie; geen ruwe logs of credentials.", "runId"),
        McpAction("github_run_jobs", "operations:read", "Lees maximaal 100 jobs en stapstatussen van één GitHub-run. Geen ruwe loginhoud.", mapper.mcpSchema("project" to text("Projectalias"), "runId" to text("Numeriek run-id",20).put("pattern","^[0-9]{1,20}$"), required = listOf("project","runId")), available = { client.configured }, execute = { a, _ -> McpOutput.json(mapper, client.request("GET", "/api/v1/github-control/${project(a)}/jobs/${id(a,"runId")}")) }),
        read("pull_requests", "pulls", "Lees maximaal 50 open PR's, of één PR via prNumber, met huidige HEAD-SHA en mergegereedheid. Geen diffinhoud of verborgen credentials.", "prNumber"),
        McpAction("github_run_action", "operations:write", "Alleen op expliciet verzoek een bestaande GitHub-run opnieuw starten, alleen mislukte jobs herstarten, of de huidige uitvoering annuleren. Lees eerst runId en run_attempt. Dit kan bestaande build-/deployworkflows starten; meld alleen ontvangst en volg daarna status. Geen nieuwe workflowdefinitie of willekeurig commando.",
            mapper.mcpSchema("project" to text("Projectalias"), "runId" to number("Run-id"), "expectedAttempt" to number("Laatst gelezen run_attempt"), "action" to text("rerun, rerun_failed of cancel",20).also { it.set<JsonNode>("enum",mapper.valueToTree(listOf("rerun","rerun_failed","cancel"))) }, required = listOf("project","runId","expectedAttempt","action")), write = true, openWorld = true, available = { client.configured }, execute = { a, _ ->
                val body = a.deepCopy<com.fasterxml.jackson.databind.node.ObjectNode>().also { it.remove("project") }
                McpOutput.json(mapper,client.request("POST","/api/v1/github-control/${project(a)}/actions",body))
            }),
        McpAction("github_pull_request_merge", "operations:write", "Merge uitsluitend na expliciet verzoek de actuele PR-HEAD. Vereist volledige expectedHeadSha, geen concept-PR en alle in Software Factory ingestelde verplichte checks groen op exact die HEAD. Zonder ingestelde mergechecks wordt geweigerd. Kan bestaande automatische deployment starten.",
            mapper.mcpSchema("project" to text("Projectalias"), "prNumber" to number("PR-nummer"), "expectedHeadSha" to text("Volledige actuele HEAD-SHA",40).put("pattern","^[a-f0-9]{40}$"), required = listOf("project","prNumber","expectedHeadSha")), write = true, openWorld = true, available = { client.configured }, execute = { a, _ ->
                val body = a.deepCopy<com.fasterxml.jackson.databind.node.ObjectNode>().also { it.remove("project");it.put("action","merge") }
                McpOutput.json(mapper,client.request("POST","/api/v1/github-control/${project(a)}/actions",body))
            }),
    )
}
