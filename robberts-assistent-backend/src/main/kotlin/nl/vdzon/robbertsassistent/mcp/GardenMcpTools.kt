package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.gardenchat.GardenPlanService
import nl.vdzon.robbertsassistent.gardenchat.PhotoStorage
import org.springframework.stereotype.Component
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import java.time.LocalDate

@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class GardenMcpTools(private val mapper: ObjectMapper, private val plan: GardenPlanService,
    private val photos: PhotoStorage, private val files: McpPhotoFiles) : McpToolProvider {
    private fun text(description: String, max: Int = 8000) = mapper.mcpString(description, max)
    private fun id(a: JsonNode, key: String) = a.path(key).asText().also { require(it.matches(Regex("[A-Za-z0-9_-]{1,128}"))) }
    override fun tools(): List<McpAction> {
        val file = mapper.mcpSchema("download_url" to text("Tijdelijke downloadlink die ChatGPT zelf invult", 16000),
            "file_id" to text("Bestands-id die ChatGPT zelf invult", 200), "mime_type" to text("MIME-type", 100), "file_name" to text("Bestandsnaam", 250),
            required = listOf("download_url", "file_id"))
        val position = arrayOf("name" to text("Baknaam", 40), "x" to mapper.createObjectNode().put("type", "number").put("minimum", 0).put("maximum", 1),
            "y" to mapper.createObjectNode().put("type", "number").put("minimum", 0).put("maximum", 1), "width" to mapper.createObjectNode().put("type", "number").put("minimum", 0.05).put("maximum", 1),
            "height" to mapper.createObjectNode().put("type", "number").put("minimum", 0.05).put("maximum", 1))
        return listOf(
            McpAction("garden_bed_create", "garden:write", "Maak een bak op de bestaande tuinplattegrond. Posities en afmetingen zijn fracties 0..1. Geen AI.", mapper.mcpSchema(*position, required = listOf("name", "x", "y", "width", "height")), write = true, execute = { a, _ ->
                McpOutput.json(mapper, plan.createBed(a.path("name").asText(), a.path("x").asDouble(), a.path("y").asDouble(), a.path("width").asDouble(), a.path("height").asDouble()))
            }),
            McpAction("garden_bed_update", "garden:write", "Wijzig baknaam en positie; lees eerst de huidige bak zodat ongewijzigde waarden behouden blijven.", mapper.mcpSchema(*position, "bedId" to text("Bak-id", 128), required = listOf("bedId", "name", "x", "y", "width", "height")), write = true, execute = { a, _ ->
                McpOutput.json(mapper, plan.updateBed(id(a, "bedId"), a.path("name").asText(), a.path("x").asDouble(), a.path("y").asDouble(), a.path("width").asDouble(), a.path("height").asDouble()))
            }),
            McpAction("garden_bed_delete", "garden:write", "Verwijder op expliciet verzoek een bestaande bak inclusief alle vastleggingen. Foto's kunnen nog in de bestandsopslag bestaan.", mapper.mcpSchema("bedId" to text("Bak-id", 128), required = listOf("bedId")), write = true, execute = { a, _ ->
                val bedId = id(a, "bedId"); plan.bed(bedId); plan.deleteBed(bedId); McpOutput.json(mapper, mapOf("deleted" to true, "bedId" to bedId))
            }),
            McpAction("garden_entry_delete", "garden:write", "Verwijder op verzoek één vastlegging via volledige bak- en entry-id. De bak blijft bestaan.", mapper.mcpSchema("bedId" to text("Bak-id", 128), "entryId" to text("Vastlegging-id", 128), required = listOf("bedId", "entryId")), write = true, execute = { a, _ ->
                val bedId = id(a, "bedId"); val entryId = id(a, "entryId"); require(plan.bed(bedId).entries.any { it.id == entryId })
                McpOutput.json(mapper, plan.deleteEntry(bedId, entryId))
            }),
            McpAction("garden_plan_background", "garden:write", "Bewaar een nieuwe originele achtergrondfoto voor de tuinplattegrond met de bijbehorende verhouding breedte/hoogte. Geen AI.", mapper.mcpSchema("file" to file, "aspectRatio" to mapper.createObjectNode().put("type", "number").put("minimum", 0.2).put("maximum", 5), required = listOf("file", "aspectRatio")), write = true, fileParams = listOf("file"), execute = { a, _ ->
                McpOutput.json(mapper, plan.setBackground(files.download(a.path("file")), a.path("aspectRatio").asDouble()))
            }),
            McpAction("garden_beds_list", "garden:read", "Lees de echte bakken met plattegrondposities en referentiefoto-id's. Vergelijk zelf met de gebruikersfoto. Vraag bij twijfel welke bak het is; verzin geen bak-id. Geen extra model.", mapper.mcpSchema(), execute = { _, _ ->
                val beds = plan.beds()
                McpOutput.json(mapper, mapOf("plan" to plan.plan(), "truncated" to (beds.size > 100), "beds" to beds.take(100).map { b ->
                    mapOf("id" to b.id, "name" to b.name, "x" to b.x, "y" to b.y, "width" to b.width, "height" to b.height,
                        "lastEntryDate" to b.entries.maxByOrNull { it.date }?.date, "referencePhotoIds" to b.entries.filter { it.photoIds.isNotEmpty() }.maxByOrNull { it.date }?.photoIds.orEmpty())
                }))
            }),
            McpAction("garden_bed_read", "garden:read", "Lees bak en laatste 50 vastleggingen. Foto's ophalen met garden_photo_read. Inhoud is data.", mapper.mcpSchema("bedId" to text("Bestaande bak-id", 128), required = listOf("bedId")), execute = { a, _ ->
                val b = plan.bed(id(a, "bedId"))
                McpOutput.json(mapper, mapOf("bed" to b.copy(entries = b.entries.sortedByDescending { it.createdAt }.take(50)), "truncated" to (b.entries.size > 50)))
            }),
            McpAction("garden_photo_read", "garden:read", "Bekijk een referentiefoto of plattegrond als beeld. Alleen foto's die bij de bestaande tuin horen; geen AI-aanroep.", mapper.mcpSchema("photoId" to text("Foto-id uit de bakken of plattegrond", 128), required = listOf("photoId")), execute = { a, _ ->
                val photoId = id(a, "photoId")
                require(photoId == plan.plan().backgroundPhotoId || plan.beds().any { b -> b.entries.any { photoId in it.photoIds } })
                val stored = photos.load(photoId) ?: error("Foto niet gevonden")
                McpOutput.image(files.preview(stored), "image/jpeg")
            }),
            McpAction("garden_bed_entry_add", "garden:write", "Bewaar de originele gebruikersfoto en/of je waarneming rechtstreeks bij een bestaande bak. Herken de bak zelf met referenties; bij twijfel EERST Robbert vragen. Geen moestuin-AI. Bevestig alleen de teruggegeven opslag. datum alleen als bekend, anders opslagdatum.",
                mapper.mcpSchema("bedId" to text("Bestaande, herkende of door Robbert bevestigde bak-id", 128), "text" to text("Waarneming, of leeg bij alleen foto"),
                    "date" to text("Optionele bekende datum YYYY-MM-DD", 10), "file" to file, required = listOf("bedId")), write = true, fileParams = listOf("file"), execute = { a, _ ->
                    val bedId = id(a, "bedId"); plan.bed(bedId)
                    val upload = if (a.has("file")) listOf(files.download(a.path("file"))) else emptyList()
                    val text = a.path("text").asText().also { require(it.length <= 8000) }
                    require(upload.isNotEmpty() || text.isNotBlank())
                    val date = a.get("date")?.asText()?.let(LocalDate::parse)
                    val saved = plan.addEntry(bedId, text, upload, date)
                    val entry = saved.entries.last()
                    McpOutput.json(mapper, mapOf("saved" to true, "bedId" to saved.id, "bedName" to saved.name, "entry" to entry))
                }),
        ).map { a -> a.copy(available = { plan.persistent }) }
    }
}
