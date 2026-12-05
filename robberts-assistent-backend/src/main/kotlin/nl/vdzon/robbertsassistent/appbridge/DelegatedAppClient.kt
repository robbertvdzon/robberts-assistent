package nl.vdzon.robbertsassistent.appbridge

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.nimbusds.jwt.SignedJWT
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration
import java.time.Instant

/** Eigen Google-toestemming per app. Geen debuglogin, gebruikersimitatie of modelkeuze van een URL. */
interface DelegatedAppClient {
    val configured: Boolean
    fun request(method: String, path: String, body: JsonNode? = null): JsonNode
}
data class AppDelegation(val baseUrl: String, val clientId: String, val clientSecret: String, val refreshToken: String, val ownerEmail: String, val cookies: Boolean = false, val origin: String = "") {
    override fun toString() = "AppDelegation(baseUrl=$baseUrl, configured=${clientId.isNotBlank() && refreshToken.isNotBlank()}, credentials=[REDACTED])"
}
class GoogleDelegatedAppClient(private val config: AppDelegation, private val mapper: ObjectMapper,
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build(),
    private val googleHttp: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build()) : DelegatedAppClient {
    override val configured = listOf(config.clientId, config.clientSecret, config.refreshToken, config.ownerEmail).all { it.isNotBlank() }
    private data class Session(val token: String?, val cookie: String?, val csrf: String?, val until: Instant)
    @Volatile private var session: Session? = null
    init {
        val base = URI(config.baseUrl)
        require(base.scheme == "https" && base.host != null && base.rawUserInfo == null && base.rawQuery == null && base.rawFragment == null && base.path.orEmpty() in setOf("", "/"))
        if (config.origin.isNotBlank()) {
            val origin = URI(config.origin)
            require(origin.scheme == "https" && origin.host != null && origin.rawUserInfo == null && origin.rawQuery == null && origin.rawFragment == null && origin.path.isEmpty())
        }
    }
    override fun request(method: String, path: String, body: JsonNode?): JsonNode {
        require(configured)
        require(path.startsWith("/api/") && !path.contains("..") && !path.contains('#') && !path.contains('\\'))
        require(method in setOf("GET", "POST", "PUT", "PATCH", "DELETE"))
        val auth = login()
        val builder = HttpRequest.newBuilder(URI(config.baseUrl.trimEnd('/') + path)).timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json")
        if (config.origin.isNotBlank()) builder.header("Origin", config.origin)
        auth.token?.let { builder.header("Authorization", "Bearer $it") }
        auth.cookie?.let { builder.header("Cookie", it) }
        auth.csrf?.let { builder.header("X-PF-CSRF", it) }
        val (status, data) = send(builder.method(method, body?.let { HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(it)) } ?: HttpRequest.BodyPublishers.noBody()).build())
        if (status == 401) session = null
        check(status in 200..299) { "Applicatie gaf HTTP $status; uitkomst niet bevestigd" }
        return data
    }
    @Synchronized private fun login(): Session {
        session?.takeIf { it.until.isAfter(Instant.now()) }?.let { return it }
        val form = mapOf("client_id" to config.clientId, "client_secret" to config.clientSecret, "refresh_token" to config.refreshToken, "grant_type" to "refresh_token")
            .entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, UTF_8)}" }
        val (status, token) = send(HttpRequest.newBuilder(URI("https://oauth2.googleapis.com/token")).timeout(Duration.ofSeconds(15))
            .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build(), googleHttp)
        check(status == 200)
        val idToken = token.path("id_token").asText().also { require(it.isNotBlank()) }
        // Alleen ontvangen van de vaste Google-TLS-endpoint; de doelapp verifieert bovendien zelf de handtekening/audience.
        val claims = SignedJWT.parse(idToken).jwtClaimsSet
        require(claims.audience.contains(config.clientId) && claims.expirationTime.toInstant().isAfter(Instant.now()) &&
            claims.issuer in setOf("https://accounts.google.com", "accounts.google.com") && claims.getBooleanClaim("email_verified") == true &&
            claims.getStringClaim("email").equals(config.ownerEmail, ignoreCase = true))
        val login = HttpRequest.newBuilder(URI(config.baseUrl.trimEnd('/') + "/api/auth/google")).timeout(Duration.ofSeconds(15))
            .header("Content-Type", "application/json")
        if (config.origin.isNotBlank()) login.header("Origin", config.origin)
        val response = http.send(login.POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(mapOf("idToken" to idToken)))).build(), HttpResponse.BodyHandlers.ofInputStream())
        val data = response.body().use { input -> val bytes = input.readNBytes(2_000_001); require(bytes.size <= 2_000_000); mapper.readTree(bytes) }
        check(response.statusCode() in 200..299)
        val until = Instant.now().plusSeconds(1800)
        val result = if (config.cookies) {
            require(data.path("authenticated").asBoolean() && data.path("stakeholderEmail").asText().equals(config.ownerEmail, true) && !data.path("viewingAs").asBoolean())
            val cookies = response.headers().allValues("set-cookie").map { it.substringBefore(';') }
            require(cookies.isNotEmpty()); val csrf = data.path("csrfToken").asText().also { require(it.isNotBlank()) }
            Session(null, cookies.joinToString("; "), csrf, until)
        } else {
            val bearer = data.path("token").asText().also { require(it.isNotBlank()) }
            Session(bearer, null, null, until)
        }
        session = result
        return result
    }
    private fun send(request: HttpRequest, transport: HttpClient = http): Pair<Int, JsonNode> {
        val response = transport.send(request, HttpResponse.BodyHandlers.ofInputStream())
        val bytes = response.body().use { it.readNBytes(2_000_001) }
        require(bytes.size <= 2_000_000)
        // Geef authfouten nooit door met tokens, persoonsgegevens of HTML-inlogpagina's.
        val data = if (response.statusCode() in 200..299 && bytes.isNotEmpty()) mapper.readTree(bytes) else mapper.createObjectNode()
        return response.statusCode() to data
    }
}
