package nl.vdzon.robbertsassistent.appbridge

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import nl.vdzon.robbertsassistent.apitransport.ApiHttpTransport
import nl.vdzon.robbertsassistent.argocd.ArgoClient
import nl.vdzon.robbertsassistent.config.AppSecrets
import nl.vdzon.robbertsassistent.mcp.ArgoMcpTools
import nl.vdzon.robbertsassistent.mcp.McpTools
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock

class ArgoControlTest {
    private val mapper = jacksonObjectMapper()
    private fun client() = ArgoClient(mapper, ApiHttpTransport(""), mock(AppSecrets::class.java), "https://argo.example.test", "test,platform", "test")
    @Test fun `argo uitvoer verbergt manifestinhoud en detecteert gewijzigde configuratie`() {
        val client = client()
        val app = mapper.readTree("""{"metadata":{"name":"test"},"spec":{"source":{"repoURL":"https://github.com/example/repo","targetRevision":"main"},"secret":"never-return-this"},"status":{"health":{"status":"Healthy"},"sync":{"status":"Synced","revision":"sha"},"operationState":{"phase":"Succeeded"}}}""")
        val summary = client.summary(app)
        assertEquals("Healthy", summary["health"])
        assertFalse(mapper.writeValueAsString(summary).contains("never-return-this"))
        val hash = client.sourceHash(app)
        (app.path("spec").path("source") as com.fasterxml.jackson.databind.node.ObjectNode).put("targetRevision", "other")
        assertNotEquals(hash, client.sourceHash(app))
        assertThrows(IllegalArgumentException::class.java) { client.application("../secrets") }
        assertThrows(IllegalArgumentException::class.java) { client.sync("platform", "a".repeat(40), hash) }
        assertThrows(IllegalArgumentException::class.java) { client.sync("test", "main", hash) }
    }
    @Test fun `argo mutaties vereisen de volledige revisie en idempotentiesleutel`() {
        val tools = McpTools(listOf(ArgoMcpTools(mapper, client())), mapper)
        val sync = tools.find("argocd_sync")!!
        val args = mapper.readTree("""{"application":"test","revision":"${"a".repeat(40)}","expectedSourceHash":"${"b".repeat(64)}","requestId":"deploy-once"}""")
        assertTrue(tools.validate(sync, args))
        (args as com.fasterxml.jackson.databind.node.ObjectNode).put("force", true)
        assertFalse(tools.validate(sync, args))
    }
}
