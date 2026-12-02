package nl.vdzon.robbertsassistent.mcp

import nl.vdzon.robbertsassistent.config.AppSecrets
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import java.net.URI
import java.util.Base64

/** Afzonderlijke identiteit en credentials; geen normaal app-token of AI/debug-token. */
@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class McpSettings(env: Environment, secrets: AppSecrets) {
    val base = env.getRequiredProperty("RA_MCP_PUBLIC_URL").trimEnd('/')
    val resource = "$base/mcp"
    val owner = env.getRequiredProperty("RA_MCP_OWNER").lowercase()
    val clientId = "robberts-assistent-chatgpt"
    val clientSecretHash = env.getRequiredProperty("RA_MCP_CLIENT_SECRET_HASH")
    val callback = env.getRequiredProperty("RA_MCP_CALLBACK_URL")
    val storageKey = Base64.getDecoder().decode(env.getRequiredProperty("RA_MCP_STORAGE_KEY"))
    val scopes = setOf("notes:read", "notes:write", "bank:read", "chat:read", "chat:write")
    init {
        val uri = URI(base)
        require(uri.scheme == "https" && uri.host != null && uri.rawPath.orEmpty().isEmpty() && uri.rawQuery == null && uri.rawUserInfo == null && uri.rawFragment == null)
        val redirect = URI(callback)
        require(redirect.scheme == "https" && redirect.host in setOf("chatgpt.com", "chat.openai.com") && redirect.rawUserInfo == null && redirect.rawFragment == null && redirect.port in setOf(-1, 443))
        require(owner in secrets.allowedEmails && !secrets.previewSkipGoogleAuth) { "MCP vereist een echte toegestane eigenaar; preview-auth is uitgesloten" }
        require(storageKey.size == 32 && clientSecretHash.startsWith("{bcrypt}"))
        require(secrets.firebaseConfigured) { "MCP vereist duurzame Firestore-opslag" }
    }
}
