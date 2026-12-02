package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.config.AppSecrets
import nl.vdzon.robbertsassistent.integrations.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*

class LegacyDesktopGuardTest {
    private val reads = mock(ReadOnlyOperations::class.java).also { `when`(it.catalog).thenReturn(ObjectMapper().createObjectNode()) }
    private val tasks = mock(DesktopTasks::class.java)
    private val service = AssistantFunctions(reads, tasks, mock(IntegrationDevices::class.java), mock(AppSecrets::class.java))
    @Test fun `niet actieve desktoprunner wordt niet als mogelijkheid aangeboden`() {
        val functions = service.capabilities()["functions"] as Map<*, *>
        assertTrue(functions.keys.none { it.toString().startsWith("sessions.") })
        assertTrue("bank.accounts" in functions)
    }
    @Test fun `geen schijnbaar gestarte opdracht zonder runner`() {
        assertThrows(IllegalArgumentException::class.java) {
            service.execute(AssistantAccess("owner@example.test", true), FunctionRequest("sessions.start", mapOf("engine" to "codex")))
        }
        verifyNoInteractions(tasks)
    }
}
