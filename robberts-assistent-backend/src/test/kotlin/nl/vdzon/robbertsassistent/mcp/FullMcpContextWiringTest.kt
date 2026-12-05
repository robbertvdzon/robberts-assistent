package nl.vdzon.robbertsassistent.mcp

import nl.vdzon.robbertsassistent.RobbertsAssistentBackendApplication
import nl.vdzon.robbertsassistent.config.AppSecrets
import nl.vdzon.robbertsassistent.firebase.FirebaseProvider
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.bean.override.convention.TestBean

/** Volledige beanwiring met synthetische configuratie; geen productiecredentials of externe opslag. */
@SpringBootTest(classes=[RobbertsAssistentBackendApplication::class],properties=[
    "RA_MCP_ENABLED=true", "RA_MCP_PUBLIC_URL=https://assistant.example.test", "RA_MCP_OWNER=owner@example.test",
    "RA_MCP_CLIENT_SECRET_HASH={bcrypt}synthetic-test-only", "RA_MCP_CALLBACK_URL=https://chatgpt.com/connector/oauth/test",
    "RA_MCP_STORAGE_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", "RA_NATIVE_HOSTS_JSON={}",
    "RA_HKH_USE_SHARED_GOOGLE_DELEGATION=false", "RA_PERSONAL_NEWS_FEED_USE_SHARED_GOOGLE_DELEGATION=false",
    "RA_PRODUCT_FACTORY_USE_SHARED_GOOGLE_DELEGATION=false", "RA_ARGO_URL=", "RA_ARGO_APPLICATIONS=", "RA_ARGO_SYNC_APPLICATIONS=",
    "RA_DIRECT_CONTROL_EMAILS=owner@example.test", "RA_FACTURATIE_TOKEN=",
])
class FullMcpContextWiringTest {
    @TestBean(methodName="isolatedSecrets") private lateinit var appSecrets: AppSecrets
    @TestBean(methodName="isolatedFirebase") private lateinit var firebaseProvider: FirebaseProvider
    @Autowired private lateinit var tools: McpTools
    @Autowired private lateinit var mapper: com.fasterxml.jackson.databind.ObjectMapper

    @Test fun `alle directe adapters starten samen zonder circulaire afhankelijkheid`() {
        assertTrue(tools.actions.size>100)
        for(name in listOf("sessions_start","argocd_sync","github_runs","feed_article_read","checkin_record_at","nutrition_meal_confirm")) assertNotNull(tools.find(name),name)
        assertFalse(tools.find("sessions_start")!!.available())
        assertFalse(tools.find("argocd_sync")!!.available())
        // Reviewbaar contractartifact; beschikbaarheid in deze synthetische context is geen productieclaim.
        java.nio.file.Files.writeString(java.nio.file.Path.of("target/direct-mcp-catalog.json"),mapper.writeValueAsString(
            tools.actions.map { mapOf("name" to it.name,"scope" to it.scope,"write" to it.write,"description" to it.description) }))
    }
    companion object {
        @JvmStatic fun isolatedSecrets() = AppSecrets("synthetic-remember-secret-32-characters", "synthetic-client",setOf("owner@example.test"),
            mockAi=true, firebaseProjectId="test-only",firebaseCredentialsJson="{}")
        @JvmStatic fun isolatedFirebase(): FirebaseProvider = Mockito.mock(FirebaseProvider::class.java,Mockito.RETURNS_DEEP_STUBS)
    }
}
