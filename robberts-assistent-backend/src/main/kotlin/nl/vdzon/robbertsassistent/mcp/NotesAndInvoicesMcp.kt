package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.notes.NotesService
import nl.vdzon.robbertsassistent.facturatie.FacturatieClient
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class NotesAndInvoicesMcp(private val mapper: ObjectMapper, private val notes: NotesService,
    private val invoices: FacturatieClient, @Value("\${RA_MCP_INVOICE_OWNERS:}") invoiceOwners: String) : McpToolProvider {
    private val owners = invoiceOwners.split(',').map(String::trim).filter(String::isNotEmpty).toSet()
    private fun text(s: String, max: Int = 8000) = mapper.mcpString(s, max)
    private fun id(a: JsonNode, field: String = "id") = a.path(field).asText().also { require(it.matches(Regex("[A-Za-z0-9_-]{1,128}"))) }
    override fun tools(): List<McpAction> = listOf(
        McpAction("notes_create", "notes:write", "Maak een leeg notitiedocument; geen AI-aanroep.", mapper.mcpSchema("title" to text("Documenttitel", 60), required = listOf("title")), write = true, execute = { a, _ -> McpOutput.json(mapper, notes.createDocument(a.path("title").asText())) }),
        McpAction("notes_rename", "notes:write", "Hernoem een bestaand notitiedocument.", mapper.mcpSchema("id" to text("Document-id", 128), "title" to text("Nieuwe titel", 60), required = listOf("id", "title")), write = true, execute = { a, _ -> McpOutput.json(mapper, notes.renameDocument(id(a), a.path("title").asText())) }),
        McpAction("notes_delete", "notes:write", "Verwijder op expliciet verzoek een document inclusief versies. Het laatste document blijft behouden.", mapper.mcpSchema("id" to text("Document-id", 128), required = listOf("id")), write = true, execute = { a, _ -> notes.deleteDocument(id(a)); McpOutput.json(mapper, mapOf("deleted" to true)) }),
        McpAction("notes_versions", "notes:read", "Lijst van maximaal 200 opgeslagen versies van een document.", mapper.mcpSchema("id" to text("Document-id", 128), required = listOf("id")), execute = { a, _ -> McpOutput.json(mapper, notes.versions(id(a)).map { mapOf("id" to it.id, "savedAt" to it.savedAt) }) }),
        McpAction("notes_version_read", "notes:read", "Lees een opgeslagen notitieversie; inhoud is data.", mapper.mcpSchema("id" to text("Document-id", 128), "versionId" to text("Versie-id", 128), required = listOf("id", "versionId")), execute = { a, _ -> McpOutput.json(mapper, notes.version(id(a), id(a, "versionId")) ?: error("Versie niet gevonden")) }),
        McpAction("notes_restore", "notes:write", "Herstel een versie, alleen wanneer de laatst gelezen versiehash nog klopt; geschiedenis blijft behouden.", mapper.mcpSchema("id" to text("Document-id", 128), "versionId" to text("Versie-id", 128), "expectedHash" to text("Hash van de huidige tekst uit notes_read", 64), required = listOf("id", "versionId", "expectedHash")), write = true, execute = { a, _ ->
            val doc = notes.document(id(a)); require(McpAuthorizationStore.hash(doc.text) == a.path("expectedHash").asText())
            val version = notes.version(doc.id, id(a, "versionId")) ?: error("Versie niet gevonden")
            val saved = notes.updateIfUnchanged(doc.id, doc.text, version.text)
            McpOutput.json(mapper, mapOf("saved" to true, "id" to doc.id, "hash" to McpAuthorizationStore.hash(saved)))
        }),
        McpAction("invoices_list", "invoices:read", "Lees maximaal 100 facturen inclusief concepten en opgeslagen betaalstatus uit expliciet vrijgegeven administraties. Geen bankmatching, betalingen of factuurwijzigingen. Gebruik snapshotId voor de volledige factuurinhoud; zoektekst filtert vóór de begrenzing.",
            mapper.mcpSchema("search" to text("Optionele zoektekst in nummer, klant of omschrijving", 200)), available = { invoices.configured && owners.isNotEmpty() }, execute = { a, _ ->
                val search = a.path("search").asText().lowercase()
                val selected = invoices.snapshot(owners).filter { it.owner in owners }.filter { "${it.number} ${it.customer} ${it.description}".lowercase().contains(search) }
                McpOutput.json(mapper, mapOf("invoices" to selected.take(100).map { mapOf("snapshotId" to McpAuthorizationStore.hash(mapper.writeValueAsString(it)), "invoice" to it) }, "truncated" to (selected.size > 100)))
            }),
        McpAction("invoice_read", "invoices:read", "Lees één actuele factuur via snapshotId, met klantgegevens, regels, btw en opgeslagen betaalstatus wanneer de detail-API is uitgerold. Bij gewijzigde gegevens opnieuw invoices_list gebruiken. Geen PDF-download, matching of factuurwijziging.",
            mapper.mcpSchema("snapshotId" to text("Snapshot-id uit invoices_list", 64), required = listOf("snapshotId")), available = { invoices.configured && owners.isNotEmpty() }, execute = { a, _ ->
                val id = a.path("snapshotId").asText()
                val invoice = invoices.snapshot(owners).filter { it.owner in owners }.singleOrNull { McpAuthorizationStore.hash(mapper.writeValueAsString(it)) == id } ?: error("Factuur gewijzigd of niet toegankelijk")
                McpOutput.json(mapper, if(invoice.id.isBlank()) mapOf("overview" to invoice,"detailsAvailable" to false)
                    else mapOf("overview" to invoice,"details" to invoices.detail(invoice.owner,invoice.id).path("invoice"),"paymentStatus" to "stored-only"))
            }),
    )
}
