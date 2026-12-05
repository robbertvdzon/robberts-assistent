package nl.vdzon.robbertsassistent.nativecontrol

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.config.AppSecrets
import nl.vdzon.robbertsassistent.couplings.CouplingProbe
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.time.Duration
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import javax.net.ssl.TrustManagerFactory

/** Alleen ingestelde hosts en native API-routes. Clientcredential blijft in de backend. */
@Component
class NativeSessionClient(private val mapper: ObjectMapper, secrets: AppSecrets,
    @Value("\${RA_NATIVE_HOSTS_JSON:{}}") hostsJson: String,
    @Value("\${RA_NATIVE_CLIENT_KEYSTORE:}") private val keyStorePath: String,
    @Value("\${RA_NATIVE_CLIENT_PASSWORD:}") private val keyStorePassword: String,
    @Value("\${RA_NATIVE_CA_CERTIFICATE:}") private val caPath: String,
) : CouplingProbe {
    private val hosts: Map<String, String> = runCatching {
        val root = mapper.readTree(hostsJson); require(root.isObject && root.size() <= 8)
        root.fields().asSequence().associate { (name, value) ->
            require(name.matches(Regex("[a-z][a-z0-9_-]{1,63}")) && value.isTextual)
            val uri = URI(value.asText())
            require(uri.scheme == "https" && uri.host != null && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null && uri.path.orEmpty() in setOf("", "/"))
            name to value.asText().trimEnd('/')
        }
    }.getOrElse { error("Ongeldige native hostconfiguratie") }
    private val preview = secrets.previewSkipGoogleAuth
    override val id = "native-agents"
    override val name = "Native Codex en Claude"
    override val description = "Beveiligde REST-koppeling met echte native sessies op ingestelde Macs; geen Runtime-bouwjobs."
    override val configured get() = !preview && hosts.isNotEmpty() && keyStorePath.isNotBlank() && keyStorePassword.isNotBlank() && caPath.isNotBlank()
    override val mode get() = if(configured) "wederzijdse TLS" else "niet ingesteld"
    fun hosts() = if (configured) hosts.keys.sorted() else emptyList()
    private val http: HttpClient by lazy {
        val password = keyStorePassword.toCharArray()
        val keys = KeyStore.getInstance("PKCS12").apply { Files.newInputStream(Path.of(keyStorePath)).use { load(it, password) } }
        val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, password) }
        val trust = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        Files.newInputStream(Path.of(caPath)).use { input -> CertificateFactory.getInstance("X.509").generateCertificates(input).forEachIndexed { index, certificate -> trust.setCertificateEntry("ca$index", certificate) } }
        val tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trust) }
        val tls = SSLContext.getInstance("TLS").apply { init(km.keyManagers, tm.trustManagers, null) }
        HttpClient.newBuilder().sslContext(tls).sslParameters(SSLParameters().also { it.endpointIdentificationAlgorithm = "HTTPS" })
            .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build()
    }
    fun request(host: String?, method: String, path: String, body: JsonNode? = null): JsonNode {
        check(configured) { "Native agents niet aangesloten" }
        val selected = host ?: hosts.keys.singleOrNull() ?: error("Kies expliciet een native host")
        val base = hosts[selected] ?: error("Native host niet vrijgegeven")
        require(path.startsWith("/native/v1/") && !path.contains("..") && !path.contains('#') && !path.contains('\\'))
        require(method in setOf("GET", "POST"))
        val request = HttpRequest.newBuilder(URI(base + path)).timeout(Duration.ofSeconds(35)).header("Content-Type", "application/json")
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(it)) } ?: HttpRequest.BodyPublishers.noBody()).build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofInputStream())
        val bytes = response.body().use { it.readNBytes(2_000_001) }
        require(bytes.size <= 2_000_000) { "Native antwoord te groot" }
        check(response.statusCode() in 200..299) { "Native API gaf HTTP ${response.statusCode()}; controleer de sessiestatus vóór een nieuwe schrijfactie" }
        val data = mapper.readTree(bytes)
        if (path == "/native/v1/capabilities") require(data.path("hostId").asText() == selected) { "Onverwachte native hostidentiteit" }
        return data
    }
    override fun test(): Pair<Boolean, String> {
        if (!configured) return false to "Native host en clientcertificaat nog niet ingesteld"
        val results = hosts().map { host -> runCatching { request(host, "GET", "/native/v1/capabilities"); true }.getOrDefault(false) }
        return results.all { it } to "${results.count { it }}/${results.size} hosts via wederzijdse TLS bereikbaar; dit bewijst nog geen geldige providerlogin of modelbeurt"
    }
}
