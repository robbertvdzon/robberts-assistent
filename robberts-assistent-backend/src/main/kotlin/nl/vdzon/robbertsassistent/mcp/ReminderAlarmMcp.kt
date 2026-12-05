package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.reminders.RemindersService
import nl.vdzon.robbertsassistent.alarms.AlarmsService
import nl.vdzon.robbertsassistent.scheduling.Recurrence
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.time.Instant

@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class ReminderAlarmMcp(private val mapper: ObjectMapper, private val reminders: RemindersService, private val alarms: AlarmsService) : McpToolProvider {
    override fun tools(): List<McpAction> = listOf("reminders", "alarms").flatMap { prefix ->
        val alarm = prefix == "alarms"
        val fields = arrayOf("message" to mapper.mcpString("Tekst", 1000), "at" to mapper.mcpString("Absoluut ISO-8601-tijdstip met offset; tijdzone Nederland is Europe/Amsterdam", 40),
            "recurrence" to mapper.mcpSchema("unit" to mapper.createObjectNode().put("type", "string").also { it.set<JsonNode>("enum", mapper.valueToTree(listOf("DAYS", "WEEKS", "MONTHS", "YEARS"))) },
                "interval" to mapper.createObjectNode().put("type", "integer").put("minimum", 1).put("maximum", 365), required = listOf("unit", "interval")))
        listOf(
            McpAction("${prefix}_list", "$prefix:read", "Lees de volledige ids, tijdstippen en herhaling van ${if (alarm) "alarmen" else "reminders"}. Geen AI.", mapper.mcpSchema(), execute = { _, _ -> McpOutput.json(mapper, if (alarm) alarms.list() else reminders.list()) }),
            McpAction("${prefix}_create", "$prefix:write", "Maak rechtstreeks ${if (alarm) "een alarm; de telefoon moet het synchroniseren" else "een reminder"}. Gebruik at met een expliciete tijdzone/offset.", mapper.mcpSchema(*fields, required = listOf("message", "at")), write = true, execute = { a, _ ->
                val message = a.path("message").asText().also { require(it.isNotBlank()) }
                val at = Instant.parse(a.path("at").asText()).also { require(it.isAfter(Instant.now())) }
                val recurrence = a.get("recurrence")?.let { mapper.treeToValue(it, Recurrence::class.java) }
                McpOutput.json(mapper, if (alarm) alarms.create(message, at, recurrence) else reminders.create(message, at, recurrence))
            }),
            McpAction("${prefix}_update", "$prefix:write", "Wijzig tekst, tijdstip en herhaling via het volledige id. Weglaten recurrence maakt eenmalig.",
                mapper.mcpSchema(*fields, "id" to mapper.mcpString("Volledig bestaand id", 128), required = listOf("id", "message", "at")), write = true, execute = { a, _ ->
                    val message = a.path("message").asText().also { require(it.isNotBlank()) }
                    val at = Instant.parse(a.path("at").asText()).also { require(it.isAfter(Instant.now())) }
                    val recurrence = a.get("recurrence")?.let { mapper.treeToValue(it, Recurrence::class.java) }
                    McpOutput.json(mapper, if (alarm) alarms.update(a.path("id").asText(), message, at, recurrence) else reminders.update(a.path("id").asText(), message, at, recurrence))
                }),
            McpAction("${prefix}_delete", "$prefix:write", "Verwijder op expliciet verzoek via het volledige id, nooit een ambigu id-prefix.", mapper.mcpSchema("id" to mapper.mcpString("Volledig id uit de lijst", 128), required = listOf("id")), write = true, execute = { a, _ ->
                val id = a.path("id").asText()
                if (alarm) { require(alarms.list().any { it.id == id }); alarms.delete(id) }
                else { require(reminders.list().any { it.id == id }); reminders.delete(id) }
                McpOutput.json(mapper, mapOf("deleted" to true, "id" to id))
            }),
        )
    }
}
