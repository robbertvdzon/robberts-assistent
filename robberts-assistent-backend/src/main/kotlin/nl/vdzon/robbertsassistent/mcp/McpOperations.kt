package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.google.cloud.Timestamp
import nl.vdzon.robbertsassistent.firebase.FirebaseProvider
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.time.Instant

/** Schrijfacties worden geclaimd vóór uitvoering. Onzekere uitvoer wordt nooit automatisch herhaald. */
data class McpOperation(val fingerprint: String, val state: String, val response: String? = null)
interface McpOperationStore {
    /** null betekent: deze caller heeft de claim. */
    fun claim(id: String, fingerprint: String): McpOperation?
    fun complete(id: String, fingerprint: String, response: String)
}
class InMemoryMcpOperationStore : McpOperationStore {
    private val values = mutableMapOf<String, McpOperation>()
    @Synchronized override fun claim(id: String, fingerprint: String): McpOperation? = values[id].also {
        if (it == null) values[id] = McpOperation(fingerprint, "PENDING")
    }
    @Synchronized override fun complete(id: String, fingerprint: String, response: String) {
        check(values[id] == McpOperation(fingerprint, "PENDING"))
        values[id] = McpOperation(fingerprint, "DONE", response)
    }
}
@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class FirestoreMcpOperationStore(private val firebase: FirebaseProvider) : McpOperationStore {
    private fun records() = firebase.firestore().collection("mcpOperations")
    override fun claim(id: String, fingerprint: String): McpOperation? = firebase.firestore().runTransaction { tx ->
        val ref = records().document(id); val old = tx.get(ref).get()
        if (old.exists()) McpOperation(old.getString("fingerprint")!!, old.getString("state")!!, old.getString("response"))
        else {
            tx.set(ref, mapOf("fingerprint" to fingerprint, "state" to "PENDING", "createdAt" to Timestamp.now(),
                "expiresAt" to Timestamp.ofTimeSecondsAndNanos(Instant.now().plusSeconds(30 * 86400).epochSecond, 0)))
            null
        }
    }.get()
    override fun complete(id: String, fingerprint: String, response: String) {
        firebase.firestore().runTransaction { tx ->
            val ref = records().document(id); val old = tx.get(ref).get()
            check(old.getString("fingerprint") == fingerprint && old.getString("state") == "PENDING")
            tx.update(ref, mapOf("state" to "DONE", "response" to response))
        }.get()
    }
}
@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class McpOperations(private val store: McpOperationStore, private val cipher: McpStateCipher, private val mapper: ObjectMapper) {
    fun execute(a: McpAction, args: JsonNode, identity: String): McpOutput {
        if (!a.write) return a.execute(args, identity)
        val requestId = args.path("requestId").asText().also { require(it.matches(Regex("[A-Za-z0-9_-]{1,120}"))) }
        val id = McpAuthorizationStore.hash("$identity:${a.name}:$requestId")
        val fingerprint = McpAuthorizationStore.hash(canonical(args).toString())
        val existing = store.claim(id, fingerprint)
        if (existing != null) {
            require(existing.fingerprint == fingerprint) { "requestId hoort al bij andere argumenten" }
            check(existing.state == "DONE") { "Uitkomst onzeker: controleer de status; niet opnieuw starten" }
            val envelope = mapper.readTree(cipher.decrypt(existing.response!!) as String)
            check(envelope.path("id").asText() == id && envelope.path("fingerprint").asText() == fingerprint)
            return mapper.treeToValue(envelope.path("output"), McpOutput::class.java)
        }
        // Bij een exception na een mogelijke externe schrijfactie blijft PENDING staan.
        val result = a.execute(args, identity)
        val envelope = mapper.writeValueAsString(mapOf("id" to id, "fingerprint" to fingerprint, "output" to result))
        require(envelope.toByteArray().size <= 512_000)
        store.complete(id, fingerprint, cipher.encrypt(envelope))
        return result
    }
    private fun canonical(node: JsonNode): JsonNode = when {
        node.isObject -> mapper.createObjectNode().also { out -> node.fieldNames().asSequence().sorted().forEach { key ->
            // Een vernieuwde tijdelijke download-URL is hetzelfde bestand, niet een nieuwe opdracht.
            if (!(key == "download_url" && node.has("file_id"))) out.set<JsonNode>(key, canonical(node.path(key)))
        } }
        node.isArray -> mapper.createArrayNode().also { out -> node.forEach { out.add(canonical(it)) } }
        else -> node
    }
}
