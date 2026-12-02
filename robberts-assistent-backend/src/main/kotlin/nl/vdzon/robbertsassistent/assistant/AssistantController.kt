package nl.vdzon.robbertsassistent.assistant

import nl.vdzon.robbertsassistent.auth.AuthService
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.server.ResponseStatusException

/**
 * REST-API voor de persistente assistent-chat. De app stuurt een multipart-request met een
 * tekstbericht, optioneel een `conversationId` en nul of meer foto's; de backend slaat de foto's
 * op, laat de assistent (met tools) antwoorden, en geeft het antwoord + de bijgewerkte conversatie
 * terug. Alles auth-gated. Analoog aan `gardenchat.GardenChatController`.
 */
@RestController
class AssistantController(
    private val authService: AuthService,
    private val assistantService: AssistantService,
    private val chatJobs: AssistantChatJobs,
    @Qualifier("assistantPhotoStorage") private val photoStorage: PhotoStorage,
) {
    @PostMapping("/api/v1/assistant/chat", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun chat(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @RequestParam("message", required = false, defaultValue = "") message: String,
        @RequestParam("conversationId", required = false) conversationId: String?,
        @RequestParam("photos", required = false) photos: List<MultipartFile>?,
        // Praatmodus in de app: het antwoord wordt voorgelezen, dus vraagt de service om een kort
        // spreektaal-antwoord. Ontbrekend veld = false, zodat bestaande clients (o.a. de wind-app)
        // exact hetzelfde gedrag houden.
        @RequestParam("voice", required = false, defaultValue = "false") voice: Boolean,
    ): AssistantChatResponse {
        val identity = authService.requireAssistantAuthorization(authorization)
        val integrationAllowed = runCatching { authService.requireIntegrationAuthorization(authorization) }.isSuccess
        val uploads = (photos ?: emptyList())
            .filter { !it.isEmpty }
            .map { PhotoUpload(it.bytes, it.contentType ?: MediaType.IMAGE_JPEG_VALUE) }
        if (message.isBlank() && uploads.isEmpty()) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Stuur een bericht en/of minstens één foto")
        }
        val result = assistantService.chat(conversationId, message, uploads, voice, identity, integrationAllowed)
        return AssistantChatResponse(
            conversationId = result.conversationId,
            title = result.title,
            reply = result.reply,
            messages = result.messages.map { it.toDto() },
        )
    }

    /**
     * Asynchrone variant van [chat]: start de beurt op de achtergrond en geeft direct (202) een
     * `jobId` terug. De AI-aanroep via de Agent Runtime kan langer duren dan een request mag duren
     * (Cloudflare kapt na ~100 s af); de app haalt het antwoord op via [chatJob].
     */
    @PostMapping("/api/v1/assistant/chat/async", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun chatAsync(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @RequestParam("message", required = false, defaultValue = "") message: String,
        @RequestParam("conversationId", required = false) conversationId: String?,
        @RequestParam("photos", required = false) photos: List<MultipartFile>?,
        @RequestParam("voice", required = false, defaultValue = "false") voice: Boolean,
    ): ResponseEntity<AssistantChatJobStarted> {
        val identity = authService.requireAssistantAuthorization(authorization)
        val integrationAllowed = runCatching { authService.requireIntegrationAuthorization(authorization) }.isSuccess
        // De bytes nu inlezen: de tijdelijke multipart-bestanden verdwijnen zodra dit request klaar is.
        val uploads = (photos ?: emptyList())
            .filter { !it.isEmpty }
            .map { PhotoUpload(it.bytes, it.contentType ?: MediaType.IMAGE_JPEG_VALUE) }
        if (message.isBlank() && uploads.isEmpty()) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Stuur een bericht en/of minstens één foto")
        }
        val jobId = chatJobs.submit(conversationId, message, uploads, voice, identity, integrationAllowed)
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(AssistantChatJobStarted(jobId))
    }

    @GetMapping("/api/v1/assistant/chat/jobs/{jobId}")
    fun chatJob(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @PathVariable jobId: String,
    ): AssistantChatJobResponse {
        authService.requireAssistantAuthorization(authorization)
        val job = chatJobs.get(jobId)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Chat-beurt niet gevonden (mogelijk herstart)")
        val result = job.result
        return AssistantChatJobResponse(
            jobId = job.id,
            status = job.status.name,
            conversationId = result?.conversationId,
            title = result?.title,
            reply = result?.reply,
            messages = result?.messages?.map { it.toDto() } ?: emptyList(),
            error = job.error,
        )
    }

    @GetMapping("/api/v1/assistant/conversations")
    fun conversations(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @RequestParam(required = false, defaultValue = "false") includeArchived: Boolean,
        @RequestParam(required = false) limit: Int?,
        @RequestParam(required = false, defaultValue = "0") offset: Int,
    ): List<ConversationSummaryDto> {
        authService.requireAssistantAuthorization(authorization)
        return assistantService.listConversations(includeArchived, limit, offset).map { it.toSummaryDto() }
    }

    @PatchMapping("/api/v1/assistant/conversations/{id}/archive")
    fun archive(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @PathVariable id: String,
    ): ConversationSummaryDto {
        authService.requireAuthorization(authorization)
        val conversation = assistantService.archiveConversation(id)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Gesprek niet gevonden")
        return conversation.toSummaryDto()
    }

    @PatchMapping("/api/v1/assistant/conversations/{id}/unarchive")
    fun unarchive(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @PathVariable id: String,
    ): ConversationSummaryDto {
        authService.requireAuthorization(authorization)
        val conversation = assistantService.unarchiveConversation(id)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Gesprek niet gevonden")
        return conversation.toSummaryDto()
    }

    @DeleteMapping("/api/v1/assistant/conversations/{id}")
    fun delete(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @PathVariable id: String,
    ): ResponseEntity<Void> {
        authService.requireAuthorization(authorization)
        val deleted = assistantService.deleteConversation(id)
        if (!deleted) throw ResponseStatusException(HttpStatus.NOT_FOUND, "Gesprek niet gevonden")
        return ResponseEntity.noContent().build()
    }

    @GetMapping("/api/v1/assistant/conversations/{id}")
    fun conversation(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @PathVariable id: String,
    ): AssistantConversationResponse {
        authService.requireAssistantAuthorization(authorization)
        val conversation = assistantService.conversation(id)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Gesprek niet gevonden")
        return AssistantConversationResponse(
            conversationId = conversation.id,
            title = conversation.title?.takeIf { it.isNotBlank() } ?: "Nieuw gesprek",
            messages = conversation.messages.map { it.toDto() },
        )
    }

    @GetMapping("/api/v1/assistant/memory")
    fun getMemory(
        @RequestHeader("Authorization", required = false) authorization: String?,
    ): MemoryResponse {
        authService.requireAuthorization(authorization)
        return MemoryResponse(text = assistantService.currentMemory())
    }

    @PutMapping("/api/v1/assistant/memory")
    fun updateMemory(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @RequestBody body: MemoryUpdateRequest,
    ): MemoryResponse {
        authService.requireAuthorization(authorization)
        return MemoryResponse(text = assistantService.saveMemory(body.text))
    }

    @GetMapping("/api/v1/assistant/photos/{id}")
    fun photo(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @PathVariable id: String,
    ): ResponseEntity<ByteArray> {
        authService.requireAuthorization(authorization)
        val stored = photoStorage.load(id)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Foto niet gevonden")
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(stored.contentType))
            .body(stored.bytes)
    }
}
