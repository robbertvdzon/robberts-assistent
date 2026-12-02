package nl.vdzon.robbertsassistent.auth

import nl.vdzon.robbertsassistent.config.AppSecrets
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Service
class AuthService(
    private val secrets: AppSecrets,
    private val googleVerifier: GoogleIdTokenVerifier,
    private val desktopDevices: DesktopDeviceRegistry? = null,
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    /**
     * Ruilt een Google ID-token in voor een eigen sessie-token. Het token wordt eerst door de
     * [GoogleIdTokenVerifier]-seam gevalideerd (signature/audience/issuer/expiry); vervolgens moet
     * het e-mailadres geverifieerd én op de allowlist staan. De sessie-identiteit wordt het
     * e-mailadres.
     */
    fun loginWithGoogle(idToken: String): LoginResponse {
        val identity = try {
            googleVerifier.verify(idToken)
        } catch (ex: ResponseStatusException) {
            logger.warn("Google-login geweigerd: {}", ex.reason)
            throw ex
        }
        if (!identity.emailVerified) {
            logger.warn("Google-login geweigerd voor {}: e-mailadres niet geverifieerd", identity.email)
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google-e-mailadres is niet geverifieerd")
        }
        val email = identity.email.lowercase()
        if (email !in secrets.allowedEmails) {
            logger.warn("Google-login geweigerd voor {}: niet op de allowlist", email)
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "E-mailadres niet toegestaan")
        }
        val expiresAt = Instant.now().plusSeconds(60L * 60L * 24L * 30L).epochSecond
        return LoginResponse(token = token(email, expiresAt), username = email)
    }

    /**
     * Valideert het Bearer-sessie-token en geeft de identiteit (het allowlisted e-mailadres) terug.
     * Gooit HTTP 401 bij een ontbrekend, ongeldig, verlopen of niet-allowlisted token.
     *
     * Uitzondering: in branch-preview-omgevingen ([AppSecrets.previewSkipGoogleAuth]) wordt de
     * login volledig overgeslagen, zodat de tester-agent zonder Google-account kan inloggen. Moet
     * in productie altijd uit staan (afgedwongen via [AppSecrets], niet hier).
     */
    fun loginForAgent(email: String): LoginResponse {
        if (email !in secrets.allowedEmails) throw ResponseStatusException(HttpStatus.FORBIDDEN, "Identity is not allowed")
        val expiresAt = Instant.now().plusSeconds(3600).epochSecond
        return LoginResponse(token = token(email, expiresAt), username = email)
    }

    /** Een desktopsessie is alleen geldig op de expliciet opengestelde chat-endpoints. */
    fun desktopSession(email: String, scope: String = "assistant-chat"): LoginResponse {
        if (email !in secrets.allowedEmails) throw ResponseStatusException(HttpStatus.FORBIDDEN)
        require(scope in setOf("assistant-chat", "assistant-access", "desktop-worker"))
        val payload = "$email:${Instant.now().plusSeconds(30L * 24L * 3600L).epochSecond}:$scope"
        val result = LoginResponse(
            token = Base64.getUrlEncoder().withoutPadding().encodeToString("$payload:${hmac(payload)}".toByteArray()),
            username = email,
        )
        desktopDevices?.register(result.token, email, scope)
        return result
    }

    fun requireAssistantAuthorization(header: String?): String = requireScopedAuthorization(header, setOf("assistant-chat", "assistant-access"), true)
    fun requireIntegrationAuthorization(header: String?): String = requireScopedAuthorization(header, setOf("assistant-access"), true)
    fun requireDesktopWorkerAuthorization(header: String?): String = requireScopedAuthorization(header, setOf("desktop-worker"), false)

    private fun requireScopedAuthorization(header: String?, scopes: Set<String>, allowNormal: Boolean): String {
        val raw = runCatching {
            String(Base64.getUrlDecoder().decode(header?.removePrefix("Bearer ") ?: ""))
        }.getOrNull()
        val parts = raw?.split(":").orEmpty()
        if (parts.size != 4) {
            if (allowNormal) return requireAuthorization(header)
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED)
        }
        if (header?.startsWith("Bearer ") != true || parts[2] !in scopes ||
            parts[0] !in secrets.allowedEmails ||
            (parts[1].toLongOrNull() ?: 0) <= Instant.now().epochSecond ||
            !constantTimeEquals(parts[3], hmac(parts.take(3).joinToString(":"))) ||
            (desktopDevices != null && !desktopDevices.accepts(header.removePrefix("Bearer ")))) {
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid assistant session")
        }
        return parts[0]
    }

    fun requireAuthorization(header: String?): String {
        if (secrets.previewSkipGoogleAuth) {
            return PREVIEW_IDENTITY
        }
        if (header == null || !header.startsWith("Bearer ")) {
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing bearer token")
        }
        val token = header.removePrefix("Bearer ").trim()
        val parts = runCatching {
            String(Base64.getUrlDecoder().decode(token)).split(":", limit = 3)
        }.getOrElse {
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid bearer token")
        }
        if (parts.size != 3) {
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid bearer token")
        }
        val email = parts[0]
        val expiresAt = parts[1].toLongOrNull() ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid bearer token")
        val signature = parts[2]
        val expected = hmac("$email:$expiresAt")
        if (email !in secrets.allowedEmails || !constantTimeEquals(signature, expected) || expiresAt < Instant.now().epochSecond) {
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid bearer token")
        }
        return email
    }

    /**
     * Vergelijkt twee strings in constante tijd om timing-side-channels te voorkomen
     * (een aanvaller mag een HMAC-signature niet byte-voor-byte kunnen raden aan de hand van de
     * responstijd). [MessageDigest.isEqual] is op moderne JDK's timing-safe.
     */
    private fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(StandardCharsets.UTF_8), b.toByteArray(StandardCharsets.UTF_8))

    private fun token(identity: String, expiresAt: Long): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString("$identity:$expiresAt:${hmac("$identity:$expiresAt")}".toByteArray())

    private fun hmac(value: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secrets.rememberSecret.toByteArray(), "HmacSHA256"))
        return mac.doFinal(value.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val PREVIEW_IDENTITY = "preview@robberts-assistent.local"
    }
}
