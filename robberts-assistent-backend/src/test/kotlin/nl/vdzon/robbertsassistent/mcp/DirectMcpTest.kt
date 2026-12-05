package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import nl.vdzon.robbertsassistent.gardenchat.StoredPhoto
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO

class DirectMcpTest {
    private val mapper = jacksonObjectMapper()
    private val cipher = McpStateCipher(ByteArray(32) { 42 })
    @Test fun `factuurdetail krijgt uitsluitend eigenaar en id uit de vrijgegeven snapshot`() {
        val own=nl.vdzon.robbertsassistent.facturatie.FacturatieInvoice("owner","Test","2026001","2026-12-05","2027-01-05","Testklant","Test",java.math.BigDecimal.ONE,java.math.BigDecimal.ONE,"OPEN","",null,false,"invoice-1")
        val other=own.copy(owner="other",id="private")
        var calls=0
        val client=object:nl.vdzon.robbertsassistent.facturatie.FacturatieClient {
            override val configured=true
            override fun invoices()=error("MCP mag de oude matchende leesroute niet gebruiken")
            override fun snapshot(owners:Set<String>)=listOf(own,other)
            override fun detail(owner:String,id:String):com.fasterxml.jackson.databind.JsonNode {
                assertEquals("owner",owner);assertEquals("invoice-1",id);calls++
                return mapper.readTree("""{"invoice":{"lines":[{"description":"Testregel"}]}}""")
            }
        }
        val tool=McpTools(listOf(NotesAndInvoicesMcp(mapper,org.mockito.Mockito.mock(nl.vdzon.robbertsassistent.notes.NotesService::class.java),client,"owner")),mapper).find("invoice_read")!!
        fun args(invoice:nl.vdzon.robbertsassistent.facturatie.FacturatieInvoice)=mapper.createObjectNode().put("snapshotId",McpAuthorizationStore.hash(mapper.writeValueAsString(invoice)))
        assertTrue(tool.execute(args(own),"owner").content.toString().contains("Testregel"))
        assertThrows(IllegalStateException::class.java) { tool.execute(args(other),"owner") }
        assertEquals(1,calls)
    }
    private fun action(counter: AtomicInteger) = McpAction("test_write", "notes:write", "Test", mapper.mcpSchema(), write = true) { _, _ ->
        McpOutput.json(mapper, mapOf("number" to counter.incrementAndGet()))
    }
    @Test fun `retry over instanties geeft opgeslagen antwoord zonder tweede mutatie`() {
        val store = InMemoryMcpOperationStore(); val count = AtomicInteger(); val tool = action(count)
        val args = mapper.readTree("""{"requestId":"same","text":"a"}""")
        val first = McpOperations(store, cipher, mapper).execute(tool, args, "owner")
        assertEquals(first, McpOperations(store, cipher, mapper).execute(tool, args, "owner"))
        assertEquals(1, count.get())
        assertThrows(IllegalArgumentException::class.java) {
            McpOperations(store, cipher, mapper).execute(tool, mapper.readTree("""{"requestId":"same","text":"b"}"""), "owner")
        }
        McpOperations(store, cipher, mapper).execute(tool, args, "other-owner")
        assertEquals(2, count.get())
    }
    @Test fun `onzekere mutatie wordt nooit herhaald`() {
        val count = AtomicInteger(); val store = InMemoryMcpOperationStore()
        val tool = action(count).copy(execute = { _, _ -> count.incrementAndGet(); error("verbinding weg na mutatie") })
        val operations = McpOperations(store, cipher, mapper); val args = mapper.readTree("""{"requestId":"uncertain"}""")
        assertThrows(IllegalStateException::class.java) { operations.execute(tool, args, "owner") }
        assertThrows(IllegalStateException::class.java) { operations.execute(tool, args, "owner") }
        assertEquals(1, count.get())
    }
    @Test fun `parallelle retries claimen maar eenmaal`() {
        val count = AtomicInteger(); val operations = McpOperations(InMemoryMcpOperationStore(), cipher, mapper)
        val args = mapper.readTree("""{"requestId":"parallel"}"""); val tool = action(count)
        val start = CountDownLatch(1); val pool = Executors.newFixedThreadPool(8)
        try {
            val tasks = (1..16).map { pool.submit { start.await(); runCatching { operations.execute(tool, args, "owner") } } }
            start.countDown(); tasks.forEach { it.get() }; assertEquals(1, count.get())
        } finally { pool.shutdownNow() }
    }
    @Test fun `nieuwe downloadlink voor hetzelfde bestand veroorzaakt geen nieuwe foto`() {
        val count = AtomicInteger(); val operations = McpOperations(InMemoryMcpOperationStore(), cipher, mapper); val tool = action(count)
        fun args(url: String, id: String = "file-1") = mapper.readTree("""{"requestId":"photo","file":{"file_id":"$id","download_url":"$url"}}""")
        val first = operations.execute(tool, args("https://files.oaiusercontent.com/a"), "owner")
        assertEquals(first, operations.execute(tool, args("https://files.oaiusercontent.com/b"), "owner"))
        assertThrows(IllegalArgumentException::class.java) { operations.execute(tool, args("https://files.oaiusercontent.com/b", "file-2"), "owner") }
        assertEquals(1, count.get())
    }
    @Test fun `schrijfschema vereist opdrachtid en weigert onbekende velden`() {
        val provider = object : McpToolProvider { override fun tools() = listOf(action(AtomicInteger())) }
        val tools = McpTools(listOf(provider), mapper); val tool = tools.find("test_write")!!
        assertTrue(tools.validate(tool, mapper.readTree("""{"requestId":"ok-1"}""")))
        listOf("{}", """{"requestId":""}""", """{"requestId":"a","unknown":true}""").forEach {
            assertFalse(tools.validate(tool, mapper.readTree(it)))
        }
    }
    @Test fun `foto-ophalen weigert willekeurige hosts redirects en andere protocollen`() {
        val files = McpPhotoFiles()
        listOf("http://files.oaiusercontent.com/a", "https://127.0.0.1/a", "https://files.oaiusercontent.com.evil.test/a",
            "https://files.oaiusercontent.com@evil.test/a", "file:///etc/passwd", "https://files.oaiusercontent.com:8443/a",
            "https://files.oaiusercontent.com/a#fragment").forEach { url ->
            assertThrows(IllegalArgumentException::class.java) { files.requireAllowed(URI(url)) }
        }
        files.requireAllowed(URI("https://files.oaiusercontent.com/a?signature=x"))
        assertThrows(IllegalArgumentException::class.java) { files.inspect("geen foto".toByteArray()) }
    }
    @Test fun `gelijktijdige bakfotoopslag bewaart alle entries en originele bytes`() {
        val repository = nl.vdzon.robbertsassistent.gardenchat.InMemoryGardenPlanRepository()
        val photos = nl.vdzon.robbertsassistent.gardenchat.InMemoryPhotoStorage()
        val plan = nl.vdzon.robbertsassistent.gardenchat.GardenPlanService(repository, photos)
        val bed = plan.createBed("Links", 0.1, 0.1, 0.2, 0.2)
        val image = BufferedImage(1600, 1000, BufferedImage.TYPE_INT_RGB)
        val bytes = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        val pool = Executors.newFixedThreadPool(4)
        try {
            (1..16).map { n -> pool.submit { plan.addEntry(bed.id, "Foto $n", listOf(nl.vdzon.robbertsassistent.gardenchat.PhotoUpload(bytes, "image/png")), null) } }.forEach { it.get() }
        } finally { pool.shutdownNow() }
        val entries = plan.bed(bed.id).entries
        assertEquals(16, entries.size)
        assertEquals(16, entries.map { it.id }.distinct().size)
        entries.forEach { assertArrayEquals(bytes, photos.load(it.photoIds.single())!!.bytes) }
        val preview = McpPhotoFiles().preview(StoredPhoto(bytes, "image/png"))
        val decoded = ImageIO.read(java.io.ByteArrayInputStream(preview))
        assertTrue(decoded.width <= 800 && decoded.height <= 800)
        assertEquals("image/png", McpPhotoFiles().inspect(bytes))
        assertThrows(nl.vdzon.robbertsassistent.gardenchat.BedNotFoundException::class.java) {
            plan.addEntry("unknown", "test", emptyList(), null)
        }
    }

}
