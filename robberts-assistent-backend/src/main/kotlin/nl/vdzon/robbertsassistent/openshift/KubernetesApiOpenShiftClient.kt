package nl.vdzon.robbertsassistent.openshift

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.time.Duration
import java.time.Instant
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

/**
 * Echte implementatie: praat met de Kubernetes-API-server via de in-cluster ServiceAccount van de
 * pod zelf — token + CA-cert worden door Kubernetes automatisch op elke pod gemount, dus geen los
 * secret nodig. Leest het token bij elke aanroep opnieuw in (kubelet roteert het projected
 * token-bestand in place, dus cachen zou op termijn een verlopen token gebruiken).
 *
 * Vereist RBAC (ServiceAccount + ClusterRole met `get`/`list` op `clusterversions` en
 * `clusteroperators` in `config.openshift.io`) die nog niet in de cluster bestaat — zie
 * `docs/nightly-checks.md`. Tot die tijd geeft elke aanroep een nette 403-gebaseerde foutmelding
 * terug (geen crash) via [clusterHealth]'s `error`-veld.
 */
class KubernetesApiOpenShiftClient(
    private val tokenFile: Path = Path.of(TOKEN_PATH),
    private val caCertFile: Path = Path.of(CA_CERT_PATH),
    private val apiServerUrl: String = defaultApiServerUrl(),
    private val nodeMetricsUrl: String = NODE_METRICS_URL,
) : OpenShiftClient {

    private val objectMapper = jacksonObjectMapper()
    private val httpClient: HttpClient by lazy {
        HttpClient.newBuilder().sslContext(buildSslContext(caCertFile)).build()
    }

    override fun clusterHealth(): ClusterHealthResult =
        runCatching {
            val clusterVersion = get(CLUSTER_VERSION_PATH)
            val clusterOperators = get("/apis/config.openshift.io/v1/clusteroperators")
            parseClusterHealth(clusterVersion, clusterOperators).copy(nodeMetrics = fetchNodeMetrics())
        }.getOrElse { ClusterHealthResult(false, null, false, emptyList(), it.message ?: "Onbekende fout") }

    override fun updateStatus(): ClusterUpdateStatus =
        runCatching { parseUpdateStatus(get(CLUSTER_VERSION_PATH)) }
            .getOrElse { ClusterUpdateStatus(error = it.message ?: "Onbekende fout") }

    override fun startUpdate(version: String): ClusterUpdateStatus =
        runCatching {
            val current = parseUpdateStatus(get(CLUSTER_VERSION_PATH))
            if (current.updating) return current.copy(error = "Er loopt al een update naar ${current.targetVersion}.")
            if (version !in current.availableVersions) {
                return current.copy(error = "Versie $version staat niet bij de beschikbare updates.")
            }
            // Zelfde opdracht als `oc adm upgrade --to`: versie plus het bijbehorende image uit de
            // lijst van de cluster zelf. De overige velden gaan expliciet leeg, zodat er niets van
            // een eerdere (handmatige) update blijft staan.
            val image = get(CLUSTER_VERSION_PATH).path("status").path("availableUpdates")
                .firstOrNull { it.path("version").asText() == version }?.path("image")?.asText(null)
            val desiredUpdate = mapOf("version" to version, "image" to image, "architecture" to null, "force" to false)
            val body = objectMapper.writeValueAsString(mapOf("spec" to mapOf("desiredUpdate" to desiredUpdate)))
            parseUpdateStatus(send(CLUSTER_VERSION_PATH, "PATCH", body, "application/merge-patch+json"))
                // De cluster heeft de opdracht aangenomen; de voortgang volgt bij de volgende keer lezen.
                .let { if (it.updating) it else it.copy(updating = true, targetVersion = version, progressMessage = "Update naar $version is gestart.") }
        }.getOrElse { ClusterUpdateStatus(error = it.message ?: "Onbekende fout") }

    /**
     * Best-effort: dit endpoint (`node-metrics`, apart van de Kubernetes-API zelf) kan nog niet
     * bestaan of tijdelijk onbereikbaar zijn — een mislukking hier mag [clusterHealth] nooit laten
     * falen, alleen dit ene veld leeg laten.
     */
    private fun fetchNodeMetrics(): NodeMetrics? = runCatching {
        val request = HttpRequest.newBuilder(URI.create(nodeMetricsUrl))
            .header("Accept", "application/json")
            .timeout(Duration.ofSeconds(5))
            .GET()
            .build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) return@runCatching null
        parseNodeMetrics(objectMapper.readTree(response.body()))
    }.getOrNull()

    private fun get(path: String): JsonNode = send(path, "GET", null, null)

    private fun send(path: String, method: String, body: String?, contentType: String?): JsonNode {
        val token = Files.readString(tokenFile).trim()
        val builder = HttpRequest.newBuilder(URI.create("$apiServerUrl$path"))
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .timeout(Duration.ofSeconds(10))
        contentType?.let { builder.header("Content-Type", it) }
        val publisher = body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()
        val response = httpClient.send(builder.method(method, publisher).build(), HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            error("Kubernetes-API gaf HTTP ${response.statusCode()} terug voor $path.")
        }
        return objectMapper.readTree(response.body())
    }

    /**
     * `ca.crt` is een BUNDEL (op dit cluster 6 certificaten achter elkaar), geen los certificaat —
     * `generateCertificate` (enkelvoud) leest stilzwijgend alleen het eerste en negeert de rest,
     * wat hier voor het eerst (zodra de echte client actief werd) een PKIX-fout gaf ("unable to
     * find valid certification path") omdat de daadwerkelijke ondertekenaar van de
     * apiserver-certificaatketen verderop in de bundel bleek te staan. `generateCertificates`
     * (meervoud) leest ze allemaal.
     */
    private fun buildSslContext(caCertFile: Path): SSLContext {
        val certs = Files.newInputStream(caCertFile).use { CertificateFactory.getInstance("X.509").generateCertificates(it) }
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            certs.forEachIndexed { index, cert -> setCertificateEntry("kube-ca-$index", cert) }
        }
        val trustManagerFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }
        return SSLContext.getInstance("TLS").apply { init(null, trustManagerFactory.trustManagers, null) }
    }

    internal companion object {
        const val TOKEN_PATH = "/var/run/secrets/kubernetes.io/serviceaccount/token"
        const val CA_CERT_PATH = "/var/run/secrets/kubernetes.io/serviceaccount/ca.crt"

        /**
         * Vaste in-cluster DNS-naam van het `node-metrics`-Deployment/-Service
         * (`robberts-infrastructure/manifests/node-metrics`) — geen secret, dus geen AppSecrets-veld
         * nodig; gewoon een interne ClusterIP-Service in een eigen namespace.
         */
        const val NODE_METRICS_URL = "http://node-metrics.node-metrics.svc.cluster.local:8080/metrics.json"

        /** Kubernetes zet deze env-vars automatisch op elke pod. */
        fun defaultApiServerUrl(): String {
            val host = System.getenv("KUBERNETES_SERVICE_HOST") ?: "kubernetes.default.svc"
            val port = System.getenv("KUBERNETES_SERVICE_PORT_HTTPS") ?: System.getenv("KUBERNETES_SERVICE_PORT") ?: "443"
            return "https://$host:$port"
        }

        const val CLUSTER_VERSION_PATH = "/apis/config.openshift.io/v1/clusterversions/version"

        /** Leest uit de ClusterVersion welke updates klaarstaan en of er een update loopt. */
        internal fun parseUpdateStatus(clusterVersion: JsonNode): ClusterUpdateStatus {
            val status = clusterVersion.path("status")
            fun condition(type: String) = status.path("conditions").firstOrNull { it.path("type").asText() == type }
            val progressing = condition("Progressing")
            val updating = progressing?.path("status")?.asText() == "True"
            val upgradeable = condition("Upgradeable")
            // De update waar de cluster naartoe werkt; tijdens een update wijkt die af van de laatst voltooide.
            val desired = status.path("desired").path("version").asText(null)
            val completed = status.path("history")
                .firstOrNull { it.path("state").asText() == "Completed" }?.path("version")?.asText(null)
            return ClusterUpdateStatus(
                currentVersion = if (updating) completed ?: desired else desired,
                availableVersions = status.path("availableUpdates")
                    .mapNotNull { it.path("version").asText().takeIf(String::isNotBlank) }
                    .sortedWith(VERSION_ORDER.reversed()),
                updating = updating,
                targetVersion = desired.takeIf { updating },
                progressMessage = progressing?.path("message")?.asText(null).takeIf { updating },
                blockedReason = upgradeable?.takeIf { it.path("status").asText() == "False" }?.path("message")?.asText(null),
            )
        }

        /** Zet de ruwe ClusterVersion- + ClusterOperators-JSON om naar [ClusterHealthResult]. */
        internal fun parseClusterHealth(clusterVersion: JsonNode, clusterOperators: JsonNode): ClusterHealthResult {
            val version = clusterVersion.path("status").path("desired").path("version").asText(null)
            val availableUpdates = clusterVersion.path("status").path("availableUpdates")
            val updateAvailable = availableUpdates.isArray && availableUpdates.size() > 0
            val updateVersions = if (availableUpdates.isArray) {
                availableUpdates.mapNotNull { it.path("version").asText().takeIf(String::isNotBlank) }
            } else {
                emptyList()
            }

            val degraded = clusterOperators.path("items").mapNotNull { operator ->
                val isDegraded = operator.path("status").path("conditions")
                    .any { it.path("type").asText() == "Degraded" && it.path("status").asText() == "True" }
                operator.path("metadata").path("name").asText().takeIf { isDegraded }
            }

            return ClusterHealthResult(
                healthy = degraded.isEmpty(),
                clusterVersion = version,
                updateAvailable = updateAvailable,
                degradedOperators = degraded,
                availableUpdateVersions = updateVersions,
            )
        }

        /**
         * Zet de ruwe node-metrics-JSON (`node-metrics.node-metrics.svc.cluster.local:8080/metrics.json`,
         * zie `robberts-infrastructure/manifests/node-metrics/configmap-server.yaml`) om naar
         * [NodeMetrics]. Elke sectie is er ofwel als de echte velden, ofwel als `{"error": "..."}`
         * (de node-metrics-server vangt een mislukte uitlezing zelf al per sectie af) — beide vormen
         * passen in [MemoryUsage]/[DiskUsage] omdat daar alle velden nullable zijn.
         */
        internal fun parseNodeMetrics(root: JsonNode): NodeMetrics {
            val mapper = jacksonObjectMapper()
            return NodeMetrics(
                memory = root.get("memory")?.let { mapper.treeToValue(it, MemoryUsage::class.java) },
                ssd = root.get("ssd")?.let { mapper.treeToValue(it, DiskUsage::class.java) },
                externalHdd = root.get("externalHdd")?.let { mapper.treeToValue(it, DiskUsage::class.java) },
                timeMachine = root.get("timeMachine")?.let { parseTimeMachine(it) },
            )
        }

        /**
         * `timeMachine` heeft, anders dan de andere secties, twee mogelijke JSON-vormen: een array
         * bij succes (`read_time_machine()`'s lijst), of `{"error": "..."}` als het hele
         * `timemachine`-pad niet uit te lezen was (zelfde `safe()`-wrapper als de andere secties,
         * maar dan om een lijst i.p.v. een object heen).
         */
        private fun parseTimeMachine(node: JsonNode): TimeMachineStatus =
            if (node.isArray) {
                TimeMachineStatus(
                    backups = node.map { item ->
                        TimeMachineBackup(
                            name = item.path("name").asText(""),
                            sizeGb = item.get("sizeGb")?.takeIf { it.isNumber }?.asDouble(),
                            lastModified = item.get("lastModified")?.takeIf { it.isTextual }
                                ?.asText()?.let { runCatching { Instant.parse(it) }.getOrNull() },
                            error = item.get("error")?.asText(),
                        )
                    },
                )
            } else {
                TimeMachineStatus(error = node.path("error").asText("onbekende fout"))
            }
    }
}
