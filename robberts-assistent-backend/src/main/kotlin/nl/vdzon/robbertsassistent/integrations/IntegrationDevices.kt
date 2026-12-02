package nl.vdzon.robbertsassistent.integrations

import nl.vdzon.robbertsassistent.firebase.FirebaseProvider
import nl.vdzon.robbertsassistent.auth.DesktopDeviceRegistry
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** Bewaart alleen hashes van tokens; intrekken werkt op iedere backendreplica en na herstart. */
@Component
class IntegrationDevices(private val firebase: FirebaseProvider) : DesktopDeviceRegistry {
    private val memory = ConcurrentHashMap<String, Map<String, Any>>()
    fun id(token: String) = MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
    override fun register(token: String, identity: String, scope: String) {
        val record = mapOf("identity" to identity, "scope" to scope, "createdAt" to Instant.now().toString(), "revoked" to false)
        if (firebase.isConfigured) firebase.firestore().collection("assistant-devices").document(id(token)).set(record).get()
        else memory[id(token)] = record
    }
    override fun accepts(token: String): Boolean = record(id(token))?.get("revoked") == false
    private fun record(id: String): Map<String, Any>? = if (firebase.isConfigured)
        firebase.firestore().collection("assistant-devices").document(id).get().get().data else memory[id]
    fun list(identity: String): List<Map<String, Any>> = if (firebase.isConfigured)
        firebase.firestore().collection("assistant-devices").whereEqualTo("identity", identity).get().get().documents
            .map { it.data + ("id" to it.id) }
        else memory.filterValues { it["identity"] == identity }.map { (id, value) -> value + ("id" to id) }
    fun revoke(identity: String, id: String) {
        require(id.matches(Regex("[a-f0-9]{64}")))
        require(record(id)?.get("identity") == identity) { "Onbekende verbinding" }
        if (firebase.isConfigured) firebase.firestore().collection("assistant-devices").document(id).update("revoked", true).get()
        else memory.computeIfPresent(id) { _, value -> value + ("revoked" to true) }
    }
}
