package nl.vdzon.robbertsassistent.facturatie

import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.auth.AuthService
import nl.vdzon.robbertsassistent.config.AppSecrets
import nl.vdzon.robbertsassistent.couplings.CouplingProbe
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** Een verkoopfactuur uit de facturatie-app; [owner] is de gebruiker van wie de administratie is. */
data class FacturatieInvoice(
    val owner: String,
    val company: String,
    val number: String?,
    val date: String,
    val dueDate: String,
    val customer: String,
    val description: String,
    val totalExcl: BigDecimal,
    val totalIncl: BigDecimal,
    /** OPEN, OVERDUE, LIKELY, PAID, CREDITED of CREDIT. */
    val status: String,
    val statusReason: String,
    val paidOn: String?,
    /** Open en al twee maanden of langer oud. */
    val late: Boolean,
    val id: String = "",
)

data class FacturatieOverview(val configured: Boolean, val invoices: List<FacturatieInvoice>, val error: String? = null,
    val url: String = "https://facturatie.vdzonsoftware.nl")

/** Koppeling met de facturatie-app: de facturen van alle gebruikers, alleen-lezen. */
interface FacturatieClient {
    val configured: Boolean
    fun invoices(): List<FacturatieInvoice>
    fun snapshot(owners: Set<String>): List<FacturatieInvoice> = error("Zuiver lezen niet beschikbaar")
    fun detail(owner: String, id: String): com.fasterxml.jackson.databind.JsonNode = error("Factuurdetails niet beschikbaar")
}

class StubFacturatieClient : FacturatieClient {
    override val configured = false
    override fun invoices() = emptyList<FacturatieInvoice>()
}

/** Praat cluster-intern met de facturatie-backend; het gedeelde geheim gaat mee in `X-Service-Token`. */
class HttpFacturatieClient(private val baseUrl: String, private val token: String, private val mapper: ObjectMapper,
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build()) : FacturatieClient {
    override val configured = true

    override fun invoices(): List<FacturatieInvoice> = fetch("/api/v1/internal/invoices")
    override fun snapshot(owners: Set<String>): List<FacturatieInvoice> {
        require(owners.isNotEmpty() && owners.size <= 20)
        val query = owners.sorted().joinToString("&") { "owner=" + java.net.URLEncoder.encode(it, java.nio.charset.StandardCharsets.UTF_8) }
        return fetch("/api/v1/internal/invoices/snapshot?includeDrafts=true&$query")
    }
    override fun detail(owner: String,id: String): com.fasterxml.jackson.databind.JsonNode {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,128}")) && owner.isNotBlank())
        return read("/api/v1/internal/invoices/$id/snapshot?owner="+java.net.URLEncoder.encode(owner,java.nio.charset.StandardCharsets.UTF_8))
    }
    private fun fetch(path: String): List<FacturatieInvoice> {
        return read(path).path("invoices").map {
            FacturatieInvoice(
                owner = it.path("owner").asText(), company = it.path("company").asText(),
                number = it.path("number").takeIf { n -> !n.isNull && !n.isMissingNode }?.asText(),
                date = it.path("date").asText(), dueDate = it.path("dueDate").asText(), customer = it.path("customer").asText(),
                description = it.path("description").asText(), totalExcl = BigDecimal(it.path("totalExcl").asText("0")),
                totalIncl = BigDecimal(it.path("totalIncl").asText("0")), status = it.path("status").asText(),
                statusReason = it.path("statusReason").asText(),
                paidOn = it.path("paidOn").takeIf { n -> !n.isNull && !n.isMissingNode }?.asText(), late = it.path("late").asBoolean(),id=it.path("id").asText(),
            )
        }
    }
    private fun read(path: String): com.fasterxml.jackson.databind.JsonNode {
        val request = HttpRequest.newBuilder(URI.create("$baseUrl$path")).timeout(Duration.ofSeconds(30))
            .header("X-Service-Token", token).GET().build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofInputStream())
        val bytes = response.body().use { it.readNBytes(2_000_001) }
        require(bytes.size <= 2_000_000) { "Factuuroverzicht te groot" }
        check(response.statusCode() == 200) { "facturatie gaf status ${response.statusCode()}" }
        return mapper.readTree(bytes)
    }
}

@Configuration
class FacturatieConfig {
    @Bean
    fun facturatieClient(
        @Value("\${RA_FACTURATIE_TOKEN:}") token: String,
        @Value("\${RA_FACTURATIE_URL:http://facturatie-backend.facturatie}") url: String,
        mapper: ObjectMapper,
        secrets: AppSecrets,
        transport: nl.vdzon.robbertsassistent.apitransport.ApiHttpTransport,
    ): FacturatieClient =
        // Previews slaan de login over en zijn van buitenaf bereikbaar: daar nooit echte facturen tonen,
        // ook al wordt het geheim er door Reflector naartoe gekopieerd.
        if (token.length >= 32 && !secrets.previewSkipGoogleAuth) {
            if (url.startsWith("https://")) HttpFacturatieClient(url.trimEnd('/'), token, mapper, transport.forUrl(url))
            else HttpFacturatieClient(url.trimEnd('/'), token, mapper)
        }
        else StubFacturatieClient()
}

@RestController
class FacturatieController(private val auth: AuthService, private val client: FacturatieClient) {
    @GetMapping("/api/v1/facturatie/invoices")
    fun invoices(@RequestHeader("Authorization", required = false) header: String?): ResponseEntity<FacturatieOverview> {
        auth.requireAuthorization(header)
        val overview = if (!client.configured) FacturatieOverview(false, emptyList(), "De koppeling met de facturatie-app is nog niet ingesteld.")
            else runCatching { FacturatieOverview(true, client.invoices()) }
                .getOrElse { FacturatieOverview(true, emptyList(), "Facturen ophalen is mislukt: ${it.message}") }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(overview)
    }
}

@Component
class FacturatieCouplingProbe(private val client: FacturatieClient) : CouplingProbe {
    override val id = "facturatie"
    override val name = "Facturatie"
    override val description = "Verkoopfacturen van alle gebruikers uit de facturatie-app"
    override val configured get() = client.configured
    override val mode get() = if (client.configured) "echt" else "fallback"
    override fun test(): Pair<Boolean, String> = runCatching {
        val invoices = client.invoices()
        true to "${invoices.size} facturen van ${invoices.map { it.owner }.distinct().size} gebruiker(s)"
    }.getOrElse { false to (it.message ?: "onbekende fout") }
}
