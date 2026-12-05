package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.gardenchat.*
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.UUID

/** Fotochat als gegevensopslag. Bevat bewust geen ChatClient of GardenChatService. */
@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class GardenChatMcp(private val mapper: ObjectMapper, private val conversations: ConversationRepository, private val photos: PhotoStorage, private val files: McpPhotoFiles) : McpToolProvider {
    private val persistent get() = conversations is FirestoreConversationRepository && photos is FirebaseStoragePhotoStorage
    private fun text(label: String, max: Int = 8000) = mapper.mcpString(label, max)
    private fun id(a: JsonNode, field: String = "id") = a.path(field).asText().also { require(it.matches(Regex("[A-Za-z0-9_-]{1,128}"))) }
    override fun tools(): List<McpAction> {
        val file = mapper.mcpSchema("download_url" to text("Tijdelijke ChatGPT-bestandslink", 16000), "file_id" to text("ChatGPT-bestands-id", 200),
            "mime_type" to text("MIME-type", 100), "file_name" to text("Naam", 250), required = listOf("download_url", "file_id"))
        return listOf(
            McpAction("garden_chats_list", "garden:read", "Lees de laatste 50 opgeslagen moestuin/fotochats, zonder een model te starten. Gebruik nextAfterId voor vervolgpagina's.", mapper.mcpSchema("afterId" to text("Laatste id van vorige pagina", 128)), execute = { a, _ ->
                val rows = conversations.list(51, if (a.has("afterId")) id(a, "afterId") else null); val page = rows.take(50)
                McpOutput.json(mapper, mapOf("chats" to page.map { mapOf("id" to it.id, "createdAt" to it.createdAt, "messageCount" to it.messages.size) }, "nextAfterId" to if(rows.size > 50) page.last().id else null))
            }),
            McpAction("garden_chat_read", "garden:read", "Lees 40 berichten uit een bestaande fotochat. nextOffset voor vervolg. Er wordt geen moestuin-AI aangeroepen.", mapper.mcpSchema("id" to text("Chat-id", 128), "offset" to mapper.createObjectNode().put("type", "integer").put("minimum", 0).put("maximum", 100000), required = listOf("id")), execute = { a, _ ->
                val chat = conversations.findById(id(a)) ?: error("Chat niet gevonden")
                val offset = a.path("offset").asInt(0); val page = chat.messages.drop(offset).take(40)
                McpOutput.json(mapper, mapOf("id" to chat.id, "messages" to page, "nextOffset" to if(offset + page.size < chat.messages.size) offset + page.size else null))
            }),
            McpAction("garden_chat_create", "garden:write", "Maak een leeg fotochatgesprek voor rechtstreeks opslaan. Geen extra model.", mapper.mcpSchema(), write = true, execute = { _, _ -> McpOutput.json(mapper, conversations.create()) }),
            McpAction("garden_chat_append", "garden:write", "Bewaar tekst en eventueel de originele gebruikersfoto in een bestaande fotochat. role=user voor Robberts bericht, role=assistant voor jouw eigen antwoord. Dit start geen ander model. Gebruik voor de bakgeschiedenis garden_bed_entry_add.",
                mapper.mcpSchema("id" to text("Chat-id", 128), "role" to text("user of assistant", 20).also { it.set<JsonNode>("enum", mapper.valueToTree(listOf("user", "assistant"))) }, "text" to text("Berichttekst"), "file" to file, required = listOf("id", "role")), write = true, fileParams = listOf("file"), execute = { a, _ ->
                    val chat = conversations.findById(id(a)) ?: error("Chat niet gevonden")
                    val role = a.path("role").asText().also { require(it in setOf("user", "assistant")) }
                    val content = a.path("text").asText(); require(content.isNotBlank() || a.has("file"))
                    val imageIds = if (a.has("file")) { require(role == "user"); val upload = files.download(a.path("file")); listOf(photos.store(upload.bytes, upload.contentType)) } else emptyList()
                    val message = GardenMessage(UUID.randomUUID().toString(), role, content, imageIds, Instant.now())
                    conversations.save(chat.copy(messages = listOf(message)))
                    McpOutput.json(mapper, mapOf("saved" to true, "chatId" to chat.id, "message" to message))
                }),
            McpAction("garden_chat_photo_read", "garden:read", "Bekijk een foto uit een opgegeven fotochat als beeld. Geen extra model.", mapper.mcpSchema("id" to text("Chat-id", 128), "photoId" to text("Foto-id uit dit gesprek", 128), required = listOf("id", "photoId")), execute = { a, _ ->
                val chat = conversations.findById(id(a)) ?: error("Chat niet gevonden"); val photoId = id(a, "photoId")
                require(chat.messages.any { photoId in it.imageIds }); val stored = photos.load(photoId) ?: error("Foto niet gevonden")
                McpOutput.image(files.preview(stored), "image/jpeg")
            }),
        ).map { it.copy(available = { persistent }) }
    }
}
