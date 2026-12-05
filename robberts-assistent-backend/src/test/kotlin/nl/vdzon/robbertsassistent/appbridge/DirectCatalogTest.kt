package nl.vdzon.robbertsassistent.appbridge

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import nl.vdzon.robbertsassistent.assistant.ai.*
import nl.vdzon.robbertsassistent.config.AppSecrets
import nl.vdzon.robbertsassistent.homecontrol.HomeMcpTools
import nl.vdzon.robbertsassistent.mcp.*
import nl.vdzon.robbertsassistent.nativecontrol.NativeSessionClient
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock

class DirectCatalogTest {
    private inline fun <reified T> fake(): T = mock(T::class.java)
    private val mapper = jacksonObjectMapper()
    private val disconnected = object : DelegatedAppClient {
        override val configured = false
        override fun request(method: String, path: String, body: com.fasterxml.jackson.databind.JsonNode?): com.fasterxml.jackson.databind.JsonNode = error("Geen netwerk in catalogustest")
    }
    @Test fun `alle directe adapters hebben unieke valide schema's en bestaande OAuth scopes`() {
        val direct = DirectServiceTools(mapper, fake(), fake<NutritionTools>(), fake<DiaryTools>(), fake<CalendarTools>(), fake<DocsTools>(), fake<WatchTools>(),
            fake<AutomowerTools>(), fake<PushTools>(), fake<WindTools>(), fake<WeatherTools>(), fake<TideTools>(), fake<AirQualityTools>(), fake<WasteTools>(), fake<NewsTools>(), fake<StravaTools>(), fake<ZonneplanTools>())
        val providers = listOf(direct, HkhMcpTools(mapper, disconnected), FeedMcpTools(mapper, disconnected), ProductMcpTools(mapper, disconnected),
            HomeMcpTools(mapper, fake(), "light.*,switch.test", "light.turn_on"), FactoryMcpTools(mapper, fake()), ReminderAlarmMcp(mapper, fake(), fake()),
            NativeMcpTools(mapper, NativeSessionClient(mapper, fake<AppSecrets>(), "{}", "", "", "")), GitHubMcpTools(mapper, fake()),
            HealthMcpTools(mapper,fake(),fake(),fake(),fake(),McpPhotoFiles()), ArgoMcpTools(mapper,fake()))
        val catalog = McpTools(providers, mapper)
        assertTrue(catalog.actions.size > 50)
        catalog.actions.forEach { action ->
            assertTrue(action.scope in McpScopes.descriptions, "Onbekende scope voor ${action.name}: ${action.scope}")
            assertFalse(action.schema.path("additionalProperties").asBoolean(true), action.name)
            if(action.write) assertTrue(action.schema.path("required").any { it.asText() == "requestId" }, action.name)
        }
        assertTrue(catalog.catalog().any { it["name"] == "hkh_usage" && it["available"] == false })
    }
    @Test fun `categoriebeheer bewaart het normale arraycontract en weigert een verouderde lijst`() {
        val current=mapper.readTree("""[{"id":"overig","name":"Overig","enabled":true,"extraInstructions":"","isSystem":true}]""")
        var writes=0
        val client=object:DelegatedAppClient {
            override val configured=true
            override fun request(method:String,path:String,body:com.fasterxml.jackson.databind.JsonNode?):com.fasterxml.jackson.databind.JsonNode {
                assertEquals("/api/settings",path)
                if(method=="PUT") { writes++;assertTrue(body!!.isArray);assertEquals("Overig",body[0].path("name").asText()) }
                return current
            }
        }
        val tool=McpTools(listOf(FeedMcpTools(mapper,client)),mapper).find("feed_categories_save")!!
        val args=mapper.createObjectNode().put("requestId","categories-once").put("expectedSnapshotHash",McpAuthorizationStore.hash(mapper.writeValueAsString(current))).also { it.set<com.fasterxml.jackson.databind.JsonNode>("categories",current) }
        tool.execute(args,"owner");assertEquals(1,writes)
        args.put("expectedSnapshotHash","wrong")
        assertThrows(IllegalArgumentException::class.java) { tool.execute(args,"owner") }
        assertEquals(1,writes)
    }
    @Test fun `native tools tonen ontbrekende aansluiting en vereisen een stabiele schrijfsleutel`() {
        val client = NativeSessionClient(mapper, fake<AppSecrets>(), "{}", "", "", "")
        val catalog = McpTools(listOf(NativeMcpTools(mapper, client)), mapper)
        val start = catalog.find("sessions_start")!!
        val args = mapper.readTree("""{"engine":"codex","project":"agent-runtime","message":"Bouw de functie","requestId":"native-one"}""")
        assertTrue(catalog.validate(start, args)); assertFalse(start.available())
        assertFalse(catalog.validate(start, mapper.readTree("""{"engine":"unknown","project":"x","message":"x","requestId":"one"}""")))
        assertFalse(catalog.validate(start, mapper.readTree("""{"engine":"codex","project":"x","message":"x"}""")))
        assertFalse(catalog.validate(start, mapper.readTree("""{"engine":"codex","project":"x","message":"x","requestId":"one","shell":"x"}""")))
        assertTrue(catalog.find("sessions_hosts")!!.available()); assertTrue(client.hosts().isEmpty())
    }
    @Test fun `native client staat uitsluitend vaste https hosts toe`() {
        for (url in listOf("http://host", "https://user:pass@host", "https://host/path", "https://host?q=x", "file:///tmp/x")) {
            assertThrows(IllegalStateException::class.java) { NativeSessionClient(mapper, fake<AppSecrets>(), mapper.writeValueAsString(mapOf("server" to url)), "", "", "") }
        }
    }
    @Test fun `productmutatie behoudt versie en draagt dezelfde idempotentiesleutel over`() {
        var receivedPath = ""; var receivedBody: com.fasterxml.jackson.databind.JsonNode? = null
        val client = object : DelegatedAppClient {
            override val configured = true
            override fun request(method: String, path: String, body: com.fasterxml.jackson.databind.JsonNode?): com.fasterxml.jackson.databind.JsonNode {
                assertEquals("POST", method); receivedPath = path; receivedBody = body; return mapper.createObjectNode()
            }
        }
        val tools = McpTools(listOf(ProductMcpTools(mapper, client)), mapper)
        val action = tools.find("products_question_answer")!!
        val args = mapper.readTree("""{"id":"question-1","answer":"Akkoord","expectedVersion":3,"requestId":"stable"}""")
        assertTrue(tools.validate(action, args)); action.execute(args, "owner")
        assertEquals("/api/products/questions/question-1/answer-directly", receivedPath)
        assertEquals("stable", receivedBody!!.path("idempotencyKey").asText())
        assertEquals(3, receivedBody!!.path("expectedVersion").asInt())
        assertFalse(receivedBody!!.has("id")); assertFalse(receivedBody!!.has("requestId"))
        assertThrows(IllegalArgumentException::class.java) { action.execute(mapper.readTree("""{"id":"../auth","answer":"x","expectedVersion":3,"requestId":"bad"}"""), "owner") }
    }
    @Test fun `delegatie weigert onveilige basisurl en ontbrekende toestemming`() {
        assertThrows(IllegalArgumentException::class.java) { GoogleDelegatedAppClient(AppDelegation("http://example.test", "", "", "", ""), mapper) }
        assertThrows(IllegalArgumentException::class.java) { GoogleDelegatedAppClient(AppDelegation("https://user:password@example.test", "", "", "", ""), mapper) }
        val client = GoogleDelegatedAppClient(AppDelegation("https://example.test", "", "", "", ""), mapper)
        assertFalse(client.configured)
        assertThrows(IllegalArgumentException::class.java) { client.request("GET", "/api/products") }
    }
    @Test fun `homebediening begrenst apparaten en verwijdert secrets uit antwoorden`() {
        val home = HomeMcpTools(mapper, fake(), "light.*,switch.test", "light.turn_on")
        assertTrue(home.allowedEntity("light.keuken")); assertTrue(home.allowedEntity("switch.test"))
        assertFalse(home.allowedEntity("switch.other")); assertFalse(home.allowedEntity("lock.voordeur")); assertFalse(home.allowedEntity("light.keuken/../../x"))
        val safe = home.sanitize(mapper.readTree("""{"state":"on","attributes":{"friendly_name":"Keuken","access_token":"secret","nested":{"password":"secret"}}}"""))
        assertFalse(safe.toString().contains("secret")); assertEquals("Keuken", safe.path("attributes").path("friendly_name").asText())
    }
}
