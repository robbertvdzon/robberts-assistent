package nl.vdzon.robbertsassistent.auth

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import nl.vdzon.robbertsassistent.config.AppSecrets
import nl.vdzon.robbertsassistent.assistant.AssistantController
import nl.vdzon.robbertsassistent.assistant.AssistantService
import nl.vdzon.robbertsassistent.assistant.AssistantChatJobs
import nl.vdzon.robbertsassistent.assistant.PhotoStorage
import org.mockito.Mockito
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import kotlin.test.*

class DesktopPairingTest {
    private val clientId = "test-client-id.apps.googleusercontent.com"
    private val google = TestGoogleTokens()
    private val secrets = AppSecrets(
        rememberSecret = "desktop-pairing-test-key", googleClientId = clientId,
        allowedEmails = setOf("robbert@vdzon.com"),
    )
    private val auth = AuthService(secrets, google.verifier(clientId))
    private val pairing = DesktopPairing()
    private val controller = DesktopPairingController(pairing, auth, secrets, jacksonObjectMapper())

    @Test
    fun `desktop token works for chat but not ordinary API authorization`() {
        val session = auth.desktopSession("robbert@vdzon.com")
        assertEquals("robbert@vdzon.com", auth.requireAssistantAuthorization("Bearer ${session.token}"))
        assertFailsWith<ResponseStatusException> { auth.requireAuthorization("Bearer ${session.token}") }
        // De normale app-sessie blijft op de chat werken.
        val normal = auth.loginWithGoogle(google.idToken("robbert@vdzon.com", clientId))
        assertEquals("robbert@vdzon.com", auth.requireAssistantAuthorization("Bearer ${normal.token}"))
    }

    @Test
    fun `HTTP chat list accepts scoped session but memory and deletion remain closed`() {
        val service = Mockito.mock(AssistantService::class.java)
        val jobs = Mockito.mock(AssistantChatJobs::class.java)
        val photos = Mockito.mock(PhotoStorage::class.java)
        val mvc = MockMvcBuilders.standaloneSetup(AssistantController(auth, service, jobs, photos)).build()
        val header = "Bearer ${auth.desktopSession("robbert@vdzon.com").token}"
        mvc.perform(get("/api/v1/assistant/conversations").header("Authorization", header))
            .andExpect(status().isOk)
        mvc.perform(get("/api/v1/assistant/memory").header("Authorization", header))
            .andExpect(status().isUnauthorized)
        mvc.perform(delete("/api/v1/assistant/conversations/example").header("Authorization", header))
            .andExpect(status().isUnauthorized)
        mvc.perform(get("/api/v1/assistant/conversations"))
            .andExpect(status().isUnauthorized)
        Mockito.verify(service).listConversations(false, null, 0)
        Mockito.verifyNoMoreInteractions(service)
    }

    @Test
    fun `desktop scope cannot be removed or changed`() {
        val session = auth.desktopSession("robbert@vdzon.com")
        val raw = String(Base64.getUrlDecoder().decode(session.token))
        for (tampered in listOf(raw.replace(":assistant-chat", ""), raw.replace("assistant-chat", "admin"))) {
            val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(tampered.toByteArray())
            assertFailsWith<ResponseStatusException> { auth.requireAuthorization("Bearer $encoded") }
            assertFailsWith<ResponseStatusException> { auth.requireAssistantAuthorization("Bearer $encoded") }
        }
    }

    @Test
    fun `unapproved request returns no session and visible code cannot poll`() {
        val started = pairing.start()
        assertNull(pairing.poll(started.deviceSecret))
        assertFailsWith<ResponseStatusException> { pairing.poll(started.code) }
        assertNotEquals(started.code, started.deviceSecret)
    }

    @Test
    fun `Google approval issues scoped credential exactly once`() {
        val started = controller.start(MockHttpServletResponse())
        val response = MockHttpServletResponse()
        controller.approve(null, DesktopApproveRequest(started.code, google.idToken("robbert@vdzon.com", clientId)), response)
        assertEquals("no-store", response.getHeader("Cache-Control"))
        val result = controller.poll(DesktopPairRequest(started.deviceSecret), MockHttpServletResponse())
        assertEquals("CONNECTED", result["status"])
        assertEquals("robbert@vdzon.com", auth.requireAssistantAuthorization("Bearer ${result["token"]}"))
        assertFailsWith<ResponseStatusException> { auth.requireAuthorization("Bearer ${result["token"]}") }
        assertFailsWith<ResponseStatusException> { pairing.poll(started.deviceSecret) }
    }

    @Test
    fun `ordinary session can approve but desktop session cannot pair another device`() {
        val started = pairing.start()
        val normal = auth.loginWithGoogle(google.idToken("robbert@vdzon.com", clientId))
        controller.approve("Bearer ${normal.token}", DesktopApproveRequest(started.code), MockHttpServletResponse())
        val desktop = pairing.poll(started.deviceSecret)!!
        val other = pairing.start()
        assertFailsWith<ResponseStatusException> {
            controller.approve("Bearer ${desktop.token}", DesktopApproveRequest(other.code), MockHttpServletResponse())
        }
        assertNull(pairing.poll(other.deviceSecret))
    }

    @Test
    fun `missing authentication or foreign Google account never grants access`() {
        val started = pairing.start()
        assertFailsWith<ResponseStatusException> {
            controller.approve(null, DesktopApproveRequest(started.code), MockHttpServletResponse())
        }
        assertFailsWith<ResponseStatusException> {
            controller.approve(null, DesktopApproveRequest(started.code, google.idToken("other@example.org", clientId)), MockHttpServletResponse())
        }
        assertNull(pairing.poll(started.deviceSecret))
    }

    @Test
    fun `request expires and duplicate approval cannot replace identity`() {
        val now = Instant.parse("2026-12-02T18:00:00Z")
        pairing.clock = Clock.fixed(now, ZoneOffset.UTC)
        val started = pairing.start()
        pairing.approve(started.code) { auth.desktopSession("robbert@vdzon.com") }
        assertFailsWith<ResponseStatusException> {
            pairing.approve(started.code) { error("must not execute") }
        }
        pairing.clock = Clock.fixed(now.plusSeconds(600), ZoneOffset.UTC)
        assertFailsWith<ResponseStatusException> { pairing.poll(started.deviceSecret) }
        assertFailsWith<ResponseStatusException> { pairing.approve(started.code) { error("must not execute") } }
    }

    @Test
    fun `pending requests are bounded and expire to free capacity`() {
        val now = Instant.parse("2026-12-02T18:00:00Z")
        pairing.clock = Clock.fixed(now, ZoneOffset.UTC)
        repeat(100) { pairing.start() }
        assertFailsWith<ResponseStatusException> { pairing.start() }
        pairing.clock = Clock.fixed(now.plusSeconds(600), ZoneOffset.UTC)
        assertNotNull(pairing.start())
    }

    @Test
    fun `pairing page does not embed credentials and refuses framing or caching`() {
        val response = MockHttpServletResponse()
        val page = controller.page(response)
        assertContains(page, clientId)
        assertFalse(page.contains(secrets.rememberSecret))
        assertEquals("no-store", response.getHeader("Cache-Control"))
        assertEquals("no-referrer", response.getHeader("Referrer-Policy"))
        assertEquals("DENY", response.getHeader("X-Frame-Options"))
    }
}
