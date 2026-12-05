package nl.vdzon.robbertsassistent.integrations

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.ai.chat.model.ToolContext

class DirectActionToolsTest {
    @Test fun `alleen de expliciete operator krijgt directe bediening zonder extra router`() {
        var calls = 0
        val port = object : DirectActionPort {
            override fun catalog(domain: String?): Any { calls++; return listOf("sessions_read") }
            override fun execute(identity: String, name: String, arguments: Map<String, Any?>): Any {
                calls++; assertEquals("owner@example.test", identity); return mapOf("ok" to true)
            }
        }
        val tools = DirectActionTools(port, jacksonObjectMapper(), "owner@example.test")
        val owner = AssistantAccess("owner@example.test", true)
        val context = ToolContext(mapOf("assistantAccess" to owner))
        assertTrue(tools.discoverDirectActions("sessions", context).contains("sessions_read"))
        assertTrue(owner.sensitive)
        assertEquals("{\"ok\":true}", tools.executeDirectAction("sessions_read", emptyMap(), context))
        for (access in listOf(AssistantAccess("other@example.test", true), AssistantAccess("owner@example.test", false))) {
            assertThrows(IllegalArgumentException::class.java) { tools.discoverDirectActions("sessions", ToolContext(mapOf("assistantAccess" to access))) }
        }
        assertThrows(IllegalStateException::class.java) { tools.discoverDirectActions("sessions", ToolContext(emptyMap())) }
        assertEquals(2, calls)
    }
}
