package nl.vdzon.robbertsassistent.argocd

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.apitransport.ApiHttpTransport
import nl.vdzon.robbertsassistent.config.AppSecrets
import nl.vdzon.robbertsassistent.couplings.CouplingProbe
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64

/** Alleen status en gerichte syncacties; nooit manifests, credentials of Application-specs teruggeven. */
@Component
class ArgoClient(private val mapper: ObjectMapper, private val transport: ApiHttpTransport, secrets: AppSecrets,
    @Value("\${RA_ARGO_URL:}") private val base: String,
    @Value("\${RA_ARGO_APPLICATIONS:}") applications: String,
    @Value("\${RA_ARGO_SYNC_APPLICATIONS:}") syncApplications: String,
) : CouplingProbe {
    private fun names(value: String) = value.split(',').map(String::trim).filter(String::isNotBlank).toSet().also { names ->
        require(names.all { it.matches(Regex("[a-z0-9][a-z0-9-]{0,80}")) })
    }
    private val allowed = names(applications)
    private val syncAllowed = names(syncApplications).also { require(allowed.containsAll(it)) }
    private val preview = secrets.previewSkipGoogleAuth
    init { if(base.isNotBlank()) { val uri = URI(base); require(uri.scheme == "https" && uri.host != null && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null && uri.path.orEmpty() in setOf("", "/")) } }
    override val id = "argocd-control"
    override val name = "Argo CD-bediening"
    override val description = "Status en expliciete synchronisatie via een eigen API-account; geen clusterbeheer of manifestbewerking."
    override val configured get() = !preview && base.isNotBlank() && allowed.isNotEmpty()
    override val mode get() = if(configured) "eigen Argo API-account" else "niet ingesteld"

    private fun token(): String {
        // De operator roteert dit ene accounttoken. Geen lijst-/leesrechten op andere Secrets.
        val serviceToken = Files.readString(Path.of("/var/run/secrets/kubernetes.io/serviceaccount/token")).trim()
        val request = HttpRequest.newBuilder(URI("https://kubernetes.default.svc/api/v1/namespaces/argocd/secrets/robberts-assistent-local-user"))
            .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer $serviceToken").GET().build()
        val response = transport.kubernetesClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
        val bytes = response.body().use { it.readNBytes(65537) }
        check(response.statusCode() == 200 && bytes.size <= 65536) { "Eigen Argo-accounttoken niet beschikbaar" }
        val encoded = mapper.readTree(bytes).path("data").path("apiToken").asText().also { require(it.isNotBlank()) }
        return String(Base64.getDecoder().decode(encoded)).trim().also { require(it.isNotBlank() && it.length <= 16000) }
    }
    private fun request(method: String, path: String, body: Any? = null): JsonNode {
        check(configured)
        val builder = HttpRequest.newBuilder(URI(base.trimEnd('/') + "/api/v1/" + path)).timeout(Duration.ofSeconds(20))
            .header("Authorization", "Bearer ${token()}").header("Content-Type", "application/json")
        val response = transport.forUrl(base).send(builder.method(method, body?.let { HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(it)) } ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofInputStream())
        val bytes = response.body().use { it.readNBytes(2_000_001) }
        check(response.statusCode() in 200..299 && bytes.size <= 2_000_000) { "Argo-aanroep niet bevestigd (HTTP ${response.statusCode()}); lees eerst de toestand" }
        return if(bytes.isEmpty()) mapper.createObjectNode() else mapper.readTree(bytes)
    }
    fun application(name: String): JsonNode {
        require(name in allowed) { "Argo-applicatie niet vrijgegeven" }
        return request("GET", "applications/$name")
    }
    fun summary(root: JsonNode): Map<String, Any> {
        val name = root.path("metadata").path("name").asText()
        return mapOf("name" to name, "health" to root.path("status").path("health").path("status").asText(),
            "sync" to root.path("status").path("sync").path("status").asText(), "revision" to root.path("status").path("sync").path("revision").asText(),
            "operationPhase" to root.path("status").path("operationState").path("phase").asText(),
            "operationStartedAt" to root.path("status").path("operationState").path("startedAt").asText(),
            "sourceHash" to sourceHash(root), "syncAllowed" to (name in syncAllowed))
    }
    fun sourceHash(root: JsonNode): String = MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(root.path("spec"))).joinToString("") { "%02x".format(it) }
    fun list(): Any = allowed.sorted().map { name -> runCatching { summary(application(name)) }.getOrElse { mapOf("name" to name, "unconfirmed" to true) } }
    fun sync(name: String, revision: String, expectedSourceHash: String): Any {
        require(name in syncAllowed && revision.matches(Regex("[a-f0-9]{40}"))) { "Sync vereist vrijgegeven app en volledige commit-SHA" }
        val current = application(name)
        require(!current.path("spec").has("sources") && !current.has("operation")) { "Meervoudige bron of reeds aangevraagde operatie: sync niet gestart" }
        require(sourceHash(current) == expectedSourceHash) { "Applicatieconfiguratie gewijzigd; lees opnieuw" }
        require(current.path("status").path("operationState").path("phase").asText() !in setOf("Running", "Terminating")) { "Er loopt al een Argo-operatie" }
        request("POST", "applications/$name/sync", mapOf("revision" to revision, "prune" to false, "dryRun" to false, "strategy" to mapOf("apply" to mapOf("force" to false))))
        return mapOf("accepted" to true, "application" to name, "requestedRevision" to revision, "note" to "Ontvangst; volg status en daadwerkelijke live revisie afzonderlijk")
    }
    override fun test(): Pair<Boolean, String> = runCatching { application(allowed.sorted().first()); true to "Eigen account kan een vrijgegeven applicatiestatus lezen" }.getOrElse { false to "Argo-leesverbinding niet bevestigd" }
}
