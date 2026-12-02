package nl.vdzon.robbertsassistent.mcp

import com.google.cloud.Timestamp
import nl.vdzon.robbertsassistent.firebase.FirebaseProvider
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2Token
import org.springframework.security.oauth2.server.authorization.*
import org.springframework.stereotype.Component
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Alleen geauthenticeerde ciphertext wordt gedeserialiseerd; geen netwerk-/modelinvoer. */
class McpStateCipher(key: ByteArray) {
    private val key = SecretKeySpec(key, "AES")
    fun encrypt(value: Serializable): String {
        val bytes = ByteArrayOutputStream().also { out -> ObjectOutputStream(out).use { it.writeObject(value) } }.toByteArray()
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        cipher.updateAAD("ra-mcp-oauth-v1".toByteArray())
        return Base64.getEncoder().encodeToString(nonce + cipher.doFinal(bytes))
    }
    fun decrypt(value: String): Any {
        val bytes = Base64.getDecoder().decode(value)
        require(bytes.size in 29..1_000_000)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        cipher.updateAAD("ra-mcp-oauth-v1".toByteArray())
        val plain = cipher.doFinal(bytes.copyOfRange(12, bytes.size))
        return ObjectInputStream(ByteArrayInputStream(plain)).use {
            // Spring bewaart de vaste issuer-claim als java.net.URL. Dit is serverstaat,
            // met AEAD geauthenticeerd vóór deserialisatie; geen client-bestand of JSON.
            it.setObjectInputFilter(ObjectInputFilter.Config.createFilter("maxdepth=50;maxrefs=20000;maxbytes=1000000;java.lang.*;java.util.**;java.time.*;java.math.*;java.net.URL;org.springframework.security.**;!*"))
            it.readObject()
        }
    }
}

data class McpStoredState(val value: String, val revision: Long)
interface McpStateStore {
    fun get(id: String): McpStoredState?
    fun find(index: String): McpStoredState?
    fun save(id: String, expectedRevision: Long?, value: String, indexes: Set<String>, expires: Instant)
    fun remove(id: String)
    fun list(): List<McpStoredState>
}

/** Tokenindexen bevatten uitsluitend hashes; writes gebruiken een transactionele revisiecheck. */
@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class FirestoreMcpStateStore(private val firebase: FirebaseProvider) : McpStateStore {
    private fun records() = firebase.firestore().collection("mcp-oauth-state")
    private fun indexes() = firebase.firestore().collection("mcp-oauth-index")
    override fun get(id: String): McpStoredState? {
        val doc = records().document(id).get().get()
        if (!doc.exists() || (doc.getTimestamp("expiresAt")?.toDate()?.toInstant() ?: Instant.EPOCH) <= Instant.now()) return null
        return McpStoredState(doc.getString("value")!!, doc.getLong("revision")!!)
    }
    override fun find(index: String): McpStoredState? = indexes().document(index).get().get().getString("id")?.let(::get)
    override fun list(): List<McpStoredState> = records().whereGreaterThan("expiresAt", Timestamp.now()).limit(100).get().get().documents
        .map { McpStoredState(it.getString("value")!!, it.getLong("revision")!!) }
    override fun save(id: String, expectedRevision: Long?, value: String, indexes: Set<String>, expires: Instant) {
        firebase.firestore().runTransaction { tx ->
            val ref = records().document(id)
            val old = tx.get(ref).get()
            if (old.getLong("revision") != expectedRevision) throw OAuth2AuthenticationException(OAuth2Error("invalid_grant"))
            @Suppress("UNCHECKED_CAST")
            val previous = (old.get("indexes") as? List<String>).orEmpty()
            previous.filter { it !in indexes }.forEach { tx.delete(this.indexes().document(it)) }
            val expiry = Timestamp.ofTimeSecondsAndNanos(expires.epochSecond, expires.nano)
            tx.set(ref, mapOf("value" to value, "revision" to ((expectedRevision ?: 0) + 1), "indexes" to indexes.toList(), "expiresAt" to expiry))
            indexes.forEach { tx.set(this.indexes().document(it), mapOf("id" to id, "expiresAt" to expiry)) }
        }.get()
    }
    override fun remove(id: String) {
        firebase.firestore().runTransaction { tx ->
            val ref = records().document(id)
            val old = tx.get(ref).get()
            @Suppress("UNCHECKED_CAST")
            (old.get("indexes") as? List<String>).orEmpty().forEach { tx.delete(indexes().document(it)) }
            tx.delete(ref)
        }.get()
    }
}

/** Spring verwerkt PKCE/redirect/client/expiry; deze adapter bewaart de protocolstaat duurzaam. */
class McpAuthorizationStore(private val store: McpStateStore, private val cipher: McpStateCipher) : OAuth2AuthorizationService {
    private val revisions = ThreadLocal.withInitial { mutableMapOf<String, Long>() }
    fun clearRequest() = revisions.remove()
    private fun decode(record: McpStoredState?): OAuth2Authorization? {
        if (record == null) return null
        // Verkeerde sleutel, beschadigde staat of incompatibele upgrade: opnieuw koppelen,
        // nooit een ruwe deserialisatie-/crypto-exception aan de client doorgeven.
        return runCatching { cipher.decrypt(record.value) as OAuth2Authorization }.getOrNull()
            ?.also { revisions.get()[it.id] = record.revision }
    }
    override fun findById(id: String) = decode(store.get(id))?.takeIf { it.id == id }
    override fun findByToken(token: String, tokenType: OAuth2TokenType?) = decode(store.find(hash(token)))
        ?.takeIf { it.getToken<OAuth2Token>(token) != null || it.getAttribute<String>("state") == token }
    override fun save(authorization: OAuth2Authorization) {
        val tokens = listOfNotNull<OAuth2Token>(authorization.accessToken?.token, authorization.refreshToken?.token,
            authorization.getToken(OAuth2AuthorizationCode::class.java)?.token)
        val indexes = tokens.map { hash(it.tokenValue) }.toMutableSet()
        authorization.getAttribute<String>("state")?.let { indexes.add(hash(it)) }
        val deadline = authorization.getAttribute<Instant>("mcpExpiresAt") ?: Instant.now().plusSeconds(7 * 86400)
        val persisted = OAuth2Authorization.from(authorization).attribute("mcpExpiresAt", deadline).build()
        val expiry = minOf(deadline, tokens.mapNotNull { it.expiresAt }.maxOrNull() ?: Instant.now().plusSeconds(600))
        val revision = revisions.get()[authorization.id]
        try { store.save(authorization.id, revision, cipher.encrypt(persisted), indexes, expiry) }
        catch (e: Exception) { throw OAuth2AuthenticationException(OAuth2Error("invalid_grant")) }
        revisions.get()[authorization.id] = (revision ?: 0) + 1
    }
    override fun remove(authorization: OAuth2Authorization) { store.remove(authorization.id); revisions.get().remove(authorization.id) }
    fun connections(owner: String): List<OAuth2Authorization> = store.list().mapNotNull { decode(it) }.filter { it.principalName == owner }
    companion object {
        fun hash(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
