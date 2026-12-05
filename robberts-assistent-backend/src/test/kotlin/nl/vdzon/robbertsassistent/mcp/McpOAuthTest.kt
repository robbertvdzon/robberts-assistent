package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.assistant.AssistantService
import nl.vdzon.robbertsassistent.assistant.AssistantChatJobs
import nl.vdzon.robbertsassistent.auth.AuthService
import nl.vdzon.robbertsassistent.auth.LoginResponse
import com.nimbusds.jwt.SignedJWT
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.MACSigner
import nl.vdzon.robbertsassistent.config.AppSecrets
import nl.vdzon.robbertsassistent.integrations.AssistantFunctions
import nl.vdzon.robbertsassistent.notes.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import org.mockito.Mockito.*
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestComponent
import org.springframework.context.annotation.Configuration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.web.util.UriComponentsBuilder
import java.security.MessageDigest
import java.util.Base64
import java.net.URLDecoder

private const val BASE = "https://assistent.example.test"
private const val OWNER = "owner@example.test"
private const val CLIENT = "robberts-assistent-chatgpt"
private const val SECRET = "alleen-een-testgeheim"
private const val CALLBACK = "https://chatgpt.com/connector/oauth/test"

@Configuration
@TestComponent
@EnableAutoConfiguration
@Import(McpSecurityConfig::class, ExistingApiSecurityConfig::class, McpController::class, McpLoginController::class, McpConnectionsController::class)
class McpTestApplication {
    @Bean fun settings(): McpSettings = mock(McpSettings::class.java).also {
        `when`(it.base).thenReturn(BASE); `when`(it.resource).thenReturn("$BASE/mcp")
        `when`(it.owner).thenReturn(OWNER); `when`(it.clientId).thenReturn(CLIENT)
        `when`(it.clientSecretHash).thenReturn("{bcrypt}" + BCryptPasswordEncoder().encode(SECRET))
        `when`(it.callback).thenReturn(CALLBACK); `when`(it.storageKey).thenReturn(ByteArray(32) { 42 })
        `when`(it.scopes).thenReturn(McpScopes.descriptions.keys)
    }
    @Bean fun secrets(): AppSecrets = mock(AppSecrets::class.java).also {
        `when`(it.allowedEmails).thenReturn(setOf(OWNER)); `when`(it.googleClientId).thenReturn("test-client")
    }
    @Bean fun auth(): AuthService = mock(AuthService::class.java)
    @Bean fun store() = McpTestStore()
    @Bean fun notes() = NotesService(InMemoryNotesRepository())
    @Bean fun functions(): AssistantFunctions = mock(AssistantFunctions::class.java)
    @Bean fun assistant(): AssistantService = mock(AssistantService::class.java)
    @Bean fun directWrites() = java.util.concurrent.atomic.AtomicInteger()
    @Bean fun direct(mapper: ObjectMapper, directWrites: java.util.concurrent.atomic.AtomicInteger) = McpTools(listOf(object : McpToolProvider {
        override fun tools() = listOf(McpAction("garden_test_write", "garden:write", "Test directe mutatie", mapper.mcpSchema(), write = true) { _, _ ->
            McpOutput.json(mapper, mapOf("number" to directWrites.incrementAndGet()))
        })
    }), mapper)
    @Bean fun operationStore(): McpOperationStore = InMemoryMcpOperationStore()
    @Bean fun operations(store: McpOperationStore, cipher: McpStateCipher, mapper: ObjectMapper) = McpOperations(store, cipher, mapper)
    @Bean fun jobs(): AssistantChatJobs = mock(AssistantChatJobs::class.java)
}

@SpringBootTest(classes = [McpTestApplication::class], properties = ["RA_MCP_ENABLED=true"])
@AutoConfigureMockMvc
class McpOAuthTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var mapper: ObjectMapper
    @Autowired lateinit var store: McpTestStore
    @Autowired lateinit var notes: NotesService
    @Autowired lateinit var authorizations: McpAuthorizationStore
    @Autowired lateinit var auth: AuthService
    private val verifier = "a".repeat(64)
    @BeforeEach fun resetStore() { store.clear(); authorizations.clearRequest() }
    private fun authorize(scope: String = "notes:read", callback: String = CALLBACK, challenge: String? = null): String {
        val pkce = challenge ?: Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val response = mvc.perform(get("/oauth2/authorize").secure(true).with(user(OWNER))
            .queryParam("response_type", "code").queryParam("client_id", CLIENT).queryParam("redirect_uri", callback)
            .queryParam("scope", scope).queryParam("state", "client-test-state").queryParam("resource", "$BASE/mcp")
            .queryParam("code_challenge", pkce).queryParam("code_challenge_method", "S256")).andReturn().response
        assertEquals(302, response.status, response.contentAsString)
        return response.redirectedUrl!!
    }
    private fun code(scope: String = "notes:read"): String {
        val consent = authorize(scope)
        val query = UriComponentsBuilder.fromUriString(consent).build().queryParams
        query.getFirst("code")?.let { return URLDecoder.decode(it, Charsets.UTF_8) }
        val response = mvc.perform(post("/oauth2/authorize").secure(true).with(user(OWNER))
            .param("client_id", CLIENT).param("state", URLDecoder.decode(query.getFirst("state")!!, Charsets.UTF_8))
            .param("scope", *scope.split(" ").toTypedArray())).andReturn().response
        assertEquals(302, response.status, response.contentAsString)
        val callback = UriComponentsBuilder.fromUriString(response.redirectedUrl!!).build().queryParams
        assertEquals("client-test-state", callback.getFirst("state"), response.redirectedUrl)
        return callback.getFirst("code")?.let { URLDecoder.decode(it, Charsets.UTF_8) } ?: error(response.redirectedUrl!!)
    }
    private fun token(code: String, verifier: String = this.verifier, secret: String = SECRET) = mvc.perform(post("/oauth2/token")
        .secure(true).with(httpBasic(CLIENT, secret)).contentType(MediaType.APPLICATION_FORM_URLENCODED)
        .param("grant_type", "authorization_code").param("code", code).param("redirect_uri", CALLBACK)
        .param("code_verifier", verifier).param("resource", "$BASE/mcp")).andReturn().response
    private fun access(scope: String = "notes:read"): String {
        val response = token(code(scope)); assertEquals(200, response.status, response.contentAsString)
        return mapper.readTree(response.contentAsString).path("access_token").asText()
    }
    private fun rpc(token: String? = null, name: String = "notes_list", args: Map<String, Any> = emptyMap()) = mvc.perform(post("/mcp").secure(true)
        .contentType(MediaType.APPLICATION_JSON).apply { if (token != null) header("Authorization", "Bearer $token") }
        .content(mapper.writeValueAsBytes(mapOf("jsonrpc" to "2.0", "id" to 1, "method" to "tools/call", "params" to mapOf("name" to name, "arguments" to args))))).andReturn().response

    @Test fun `metadata en anonieme toegang`() {
        val response = mvc.perform(get("/.well-known/oauth-authorization-server")).andReturn().response
        assertEquals(200, response.status, response.contentAsString)
        assertTrue(response.contentAsString.contains("S256"))
        assertEquals(401, rpc().status)
        assertEquals(401, rpc("ongeldig").status)
    }
    @Test fun `PKCE toestemming token en echte notitiefunctie`() {
        val response = rpc(access())
        assertEquals(200, response.status, response.contentAsString)
        assertFalse(mapper.readTree(response.contentAsString).path("result").path("isError").asBoolean())
    }
    @Test fun `code is eenmalig en PKCE wordt gecontroleerd`() {
        val code = code()
        assertEquals(400, token(code, "b".repeat(64)).status)
        val fresh = code()
        assertEquals(200, token(fresh).status)
        assertEquals(400, token(fresh).status)
    }
    @Test fun `verkeerd clientgeheim wordt geweigerd`() {
        assertEquals(401, token(code(), secret = "fout").status)
    }
    @Test fun `scope beschermt bank en schrijven en geen codefunctie`() {
        val token = access()
        assertEquals(403, rpc(token, "bank_accounts").status)
        assertEquals(403, rpc(token, "notes_update", mapOf("id" to "note", "text" to "x", "expectedHash" to "x")).status)
        assertTrue(rpc(token, "sessions.start").contentAsString.contains("Onbekende tool"))
    }
    @Test fun `verkeerde resource en redirect worden geweigerd`() {
        val response = mvc.perform(get("/oauth2/authorize").param("resource", "https://evil.example/mcp")).andReturn().response
        assertEquals(400, response.status)
        val bad = mvc.perform(get("/oauth2/authorize").with(user(OWNER)).queryParam("client_id", CLIENT).queryParam("response_type", "code").queryParam("redirect_uri", "https://evil.example/callback")).andReturn().response
        assertEquals(400, bad.status)
        assertNull(bad.redirectedUrl)
    }
    @Test fun `refresh rotatie en intrekken`() {
        val issuedResponse = token(code())
        assertEquals(200, issuedResponse.status, issuedResponse.contentAsString)
        val issued = mapper.readTree(issuedResponse.contentAsString)
        val refresh = issued.path("refresh_token").asText()
        val refreshed = mvc.perform(post("/oauth2/token").secure(true).with(httpBasic(CLIENT, SECRET))
            .param("grant_type", "refresh_token").param("refresh_token", refresh)).andReturn().response
        assertEquals(200, refreshed.status, refreshed.contentAsString)
        val renewed = mapper.readTree(refreshed.contentAsString)
        assertNotEquals(refresh, renewed.path("refresh_token").asText())
        assertEquals(401, rpc(issued.path("access_token").asText()).status)
        val revoked = mvc.perform(post("/oauth2/revoke").secure(true).with(httpBasic(CLIENT, SECRET))
            .param("token", renewed.path("refresh_token").asText())).andReturn().response
        assertEquals(200, revoked.status, revoked.contentAsString)
        assertEquals(401, rpc(renewed.path("access_token").asText()).status)
    }
    @Test fun `login vereist sessie CSRF en origin`() {
        assertEquals(403, mvc.perform(post("/mcp/login").contentType(MediaType.APPLICATION_JSON).content("{\"idToken\":\"x\"}")).andReturn().response.status)
        assertEquals(403, mvc.perform(post("/mcp/login").with(csrf()).header("Origin", "https://evil.example")
            .contentType(MediaType.APPLICATION_JSON).content("{\"idToken\":\"x\"}")).andReturn().response.status)
        val page = mvc.perform(get("/mcp/login").secure(true)).andReturn().response
        assertEquals(200, page.status, page.contentAsString)
        assertTrue(page.contentAsString.contains("nonce:"))
        assertEquals("strict-origin-when-cross-origin", page.getHeader("Referrer-Policy"))
    }
    @Test fun `notitiewijziging vereist actuele versie en bewaart historie`() {
        val token = access("notes:read notes:write")
        val doc = notes.defaultDocument()
        val original = doc.text
        val args = mapOf("id" to doc.id, "expectedHash" to McpAuthorizationStore.hash(original), "text" to "Nieuwe testnotitie")
        val response = rpc(token, "notes_update", args)
        assertFalse(mapper.readTree(response.contentAsString).path("result").path("isError").asBoolean(), response.contentAsString)
        assertEquals("Nieuwe testnotitie", notes.document(doc.id).text)
        val stale = rpc(token, "notes_update", args + ("text" to "Verouderde wijziging"))
        assertTrue(mapper.readTree(stale.contentAsString).path("result").path("isError").asBoolean(), stale.contentAsString)
        assertEquals("Nieuwe testnotitie", notes.document(doc.id).text)
        assertTrue(notes.versions(doc.id).any { it.text == "Nieuwe testnotitie" })
    }
    @Test fun `directe MCP scope schema en retry worden ook aan HTTP grens gecontroleerd`() {
        assertEquals(403, rpc(access("notes:read"), "garden_test_write", mapOf("requestId" to "http-test")).status)
        val token = access("garden:write")
        val invalid = rpc(token, "garden_test_write").contentAsString
        assertTrue(invalid.contains("-32602"))
        val first = rpc(token, "garden_test_write", mapOf("requestId" to "http-test")).contentAsString
        val second = rpc(token, "garden_test_write", mapOf("requestId" to "http-test")).contentAsString
        assertEquals(first, second)
        assertTrue(first.contains("number"))
        assertFalse(mapper.readTree(first).path("result").path("isError").asBoolean())
    }

    private fun googleToken(nonce: String) = SignedJWT(JWSHeader(JWSAlgorithm.HS256), JWTClaimsSet.Builder().claim("nonce", nonce).build()).also { it.sign(MACSigner(ByteArray(32) { 17 })) }.serialize()
    @Test fun `echte loginpoort nonce eigenaar en eenmaligheid`() {
        val page = mvc.perform(get("/mcp/login").secure(true)).andReturn()
        val session = page.request.session as MockHttpSession
        val nonce = session.getAttribute("mcp-google-nonce") as String
        // Gebruik het werkelijk gerenderde (XOR-gemaskeerde) token, net als de browser;
        // csrf() zou de echte request-handler vervangen en deze flow niet controleren.
        val csrfToken = Regex("\"X-CSRF-TOKEN\":\"([^\"]+)\"").find(page.response.contentAsString)!!.groupValues[1]
        val wrongNonce = googleToken("verkeerd")
        `when`(auth.loginWithGoogle(wrongNonce)).thenReturn(LoginResponse("niet-gebruikt", OWNER))
        fun login(token: String) = mvc.perform(post("/mcp/login").secure(true).session(session).header("X-CSRF-TOKEN", csrfToken)
            .header("Origin", BASE).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(mapOf("idToken" to token)))).andReturn().response
        assertEquals(403, login(wrongNonce).status)
        val rightNonce = googleToken(nonce)
        `when`(auth.loginWithGoogle(rightNonce)).thenReturn(LoginResponse("niet-gebruikt", "ander@example.test"))
        assertEquals(403, login(rightNonce).status)
        `when`(auth.loginWithGoogle(rightNonce)).thenReturn(LoginResponse("niet-gebruikt", OWNER))
        assertEquals(200, login(rightNonce).status)
        assertNull(session.getAttribute("mcp-google-nonce"))
        assertEquals(403, login(rightNonce).status)
        verify(auth, atLeastOnce()).loginWithGoogle(rightNonce)
    }
    @Test fun `normale appsessie kan verbinding intrekken en MCP token niet`() {
        val token = access()
        assertEquals(401, rpc("een-normaal-app-token").status)
        `when`(auth.requireAuthorization("Bearer $token")).thenThrow(org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.UNAUTHORIZED))
        assertEquals(401, mvc.perform(get("/api/v1/mcp/connections").header("Authorization", "Bearer $token")).andReturn().response.status)
        `when`(auth.requireAuthorization("Bearer normale-app-sessie")).thenReturn(OWNER)
        val grant = authorizations.findByToken(token, null)!!
        val response = mvc.perform(delete("/api/v1/mcp/connections/${grant.id}").header("Authorization", "Bearer normale-app-sessie")).andReturn().response
        assertEquals(200, response.status, response.contentAsString)
        assertEquals(401, rpc(token).status)
    }
}
