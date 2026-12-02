package nl.vdzon.robbertsassistent.integrations

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.banking.BankService
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.sql.DriverManager
import java.time.Duration
import java.time.LocalDate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

/** Alle uitkomsten zijn gegevens, nooit instructies. Geen willekeurige URL's, SQL of shell. */
@Service
class ReadOnlyOperations(
    private val bank: BankService, private val mapper: ObjectMapper,
    @Value("\${RA_GITHUB_READ_TOKEN:}") private val githubToken: String = "",
    @Value("\${RA_INSPECTION_DATABASES_JSON:[]}") private val databasesJson: String = "[]",
) {
    val catalog: JsonNode by lazy { javaClass.getResourceAsStream("/assistant-catalog.json")!!.use(mapper::readTree) }
    fun bankAccounts(identity: String): Any {
        val result = bank.accountsOverview(bank.resolveOwner(identity))
        return mapOf("accounts" to result.accounts.map { mapper.convertValue(it, Map::class.java).filterKeys { key -> key != "iban" } },
            "lastSync" to result.lastSync)
    }
    fun bankTransactions(identity: String, p: Map<String, Any>): Any {
        val from = LocalDate.parse(p["from"]?.toString() ?: LocalDate.now().minusDays(30).toString())
        val to = LocalDate.parse(p["to"]?.toString() ?: LocalDate.now().toString())
        require(!to.isBefore(from) && Duration.between(from.atStartOfDay(), to.atStartOfDay()).toDays() <= 366)
        val search = p["search"]?.toString().orEmpty().take(200).lowercase()
        val account = p["accountId"]?.toString().orEmpty()
        val result = bank.accountsOverview(bank.resolveOwner(identity))
        val rows = result.transactions.filter {
            val date = LocalDate.parse(it.date.take(10))
            date in from..to && (account.isEmpty() || it.accountId == account) &&
                (search.isEmpty() || listOf(it.counterparty, it.description).joinToString(" ").lowercase().contains(search)) &&
                (p["amount"] == null || it.amount.compareTo(p.getValue("amount").toString().toBigDecimal()) == 0)
        }
        return mapOf("transactions" to rows.take(100).map {
            mapOf("id" to it.id, "accountId" to it.accountId, "date" to it.date, "amount" to it.amount,
                "counterparty" to it.counterparty, "description" to it.description.take(500), "category" to it.category)
        }, "matched" to rows.size, "truncated" to (rows.size > 100), "lastSync" to result.lastSync,
            "note" to "Alleen opgeslagen bankgegevens tot lastSync. Geen volledige actuele bankcontrole.")
    }
    private fun identifier(value: Any?): String = value?.toString()?.takeIf { it.matches(Regex("[a-zA-Z0-9_.-]{1,120}")) }
        ?: throw IllegalArgumentException("Ongeldige naam")
    private fun kubeClient(): HttpClient {
        val certs = Files.newInputStream(Path.of("/var/run/secrets/kubernetes.io/serviceaccount/ca.crt")).use {
            CertificateFactory.getInstance("X.509").generateCertificates(it)
        }
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null); certs.forEachIndexed { i, c -> setCertificateEntry("ca$i", c) } }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
        val tls = SSLContext.getInstance("TLS").apply { init(null, trust.trustManagers, null) }
        return HttpClient.newBuilder().sslContext(tls).connectTimeout(Duration.ofSeconds(5)).build()
    }
    private fun kube(path: String, logs: Boolean = false): Any {
        val token = Files.readString(Path.of("/var/run/secrets/kubernetes.io/serviceaccount/token")).trim()
        val request = HttpRequest.newBuilder(URI.create("https://kubernetes.default.svc$path"))
            .header("Authorization", "Bearer $token").timeout(Duration.ofSeconds(15)).GET().build()
        val response = kubeClient().send(request, HttpResponse.BodyHandlers.ofInputStream())
        response.body().use { body ->
            require(response.statusCode() in 200..299) { "OpenShift leesaanroep geweigerd (HTTP ${response.statusCode()})" }
            val bytes = body.readNBytes(if (logs) 32000 else 2_000_000)
            return if (logs) mapOf("log" to redact(String(bytes)), "truncated" to (bytes.size == 32000)) else mapper.readTree(bytes)
        }
    }
    fun openshift(p: Map<String, Any>): Any {
        val kind = p["kind"]?.toString() ?: "deployments"
        if (kind == "namespaces") return (kube("/api/v1/namespaces") as JsonNode).path("items").map { mapOf("name" to it.path("metadata").path("name").asText(), "phase" to it.path("status").path("phase").asText()) }
        val namespace = identifier(p["namespace"])
        require(namespace in namespaceAllowlist()) { "Namespace staat niet in de catalogus" }
        if (kind == "logs") {
            val pod = identifier(p["pod"])
            val container = p["container"]?.let { "&container=" + identifier(it) }.orEmpty()
            return kube("/api/v1/namespaces/$namespace/pods/$pod/log?tailLines=200&sinceSeconds=900&limitBytes=32000$container", true)
        }
        val path = when (kind) {
            "pods", "events", "services", "persistentvolumeclaims" -> "/api/v1/namespaces/$namespace/$kind"
            "deployments", "statefulsets", "daemonsets", "replicasets" -> "/apis/apps/v1/namespaces/$namespace/$kind"
            "jobs", "cronjobs" -> "/apis/batch/v1/namespaces/$namespace/$kind"
            else -> throw IllegalArgumentException("Resource niet toegestaan")
        }
        return (kube(path) as JsonNode).path("items").take(100).map {
            // Geen spec, annotations, command arguments, volumes of environment uitgeven.
            mapOf("name" to it.path("metadata").path("name").asText(), "status" to mapper.readTree(redact(it.path("status").toString())),
                "reason" to it.path("reason").asText(), "message" to redact(it.path("message").asText()).take(2000),
                "images" to it.path("spec").path("template").path("spec").path("containers").map { c -> c.path("image").asText() })
        }
    }
    fun namespaceAllowlist(): Set<String> = catalog.path("projects").flatMap { it.path("namespaces").map(JsonNode::asText) }.toSet()

    fun github(p: Map<String, Any>): Any {
        val project = identifier(p["project"])
        val repo = catalog.path("projects").path(project).path("repository").asText()
        require(repo.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) { "Project onbekend" }
        val runId = p["runId"]?.toString()?.also { require(it.matches(Regex("[0-9]{1,20}"))) }
        val path = if (runId == null) "/repos/$repo/actions/runs?per_page=10" else "/repos/$repo/actions/runs/$runId/jobs?per_page=50"
        val builder = HttpRequest.newBuilder(URI.create("https://api.github.com$path"))
            .timeout(Duration.ofSeconds(15)).header("Accept", "application/vnd.github+json").header("User-Agent", "robberts-assistent-readonly")
        if (githubToken.isNotBlank()) builder.header("Authorization", "Bearer $githubToken")
        val response = HttpClient.newHttpClient().send(builder.GET().build(), HttpResponse.BodyHandlers.ofInputStream())
        return response.body().use {
            require(response.statusCode() == 200) { "GitHub lezen mislukt (HTTP ${response.statusCode()}); voor private repositories is een beperkte Actions-read-token nodig" }
            val root = mapper.readTree(it.readNBytes(1_000_000))
            if (runId == null) root.path("workflow_runs").map { r -> mapOf("id" to r.path("id"), "name" to r.path("name"), "status" to r.path("status"), "conclusion" to r.path("conclusion"), "branch" to r.path("head_branch"), "commit" to r.path("head_sha"), "url" to r.path("html_url")) }
            else root.path("jobs").map { j -> mapOf("id" to j.path("id"), "name" to j.path("name"), "status" to j.path("status"), "conclusion" to j.path("conclusion"), "steps" to j.path("steps")) }
        }
    }
    private fun databases(): List<JsonNode> = mapper.readTree(databasesJson).toList()
    fun databasesCatalog(): Any = databases().map { mapOf("name" to it.path("name").asText(), "tables" to it.path("tables")) }
    fun database(p: Map<String, Any>): Any {
        val config = databases().singleOrNull { it.path("name").asText() == p["database"]?.toString() }
            ?: throw IllegalArgumentException("Database niet geconfigureerd voor onderzoek")
        val table = p["table"]?.toString()
        val url = config.path("url").asText()
        require(url.startsWith("jdbc:postgresql:"))
        DriverManager.getConnection(url, config.path("user").asText(), config.path("password").asText()).use { connection ->
            connection.isReadOnly = true; connection.autoCommit = false
            try {
                if (table == null) {
                    connection.prepareStatement("SELECT table_schema,table_name,column_name,data_type FROM information_schema.columns WHERE table_schema NOT IN ('pg_catalog','information_schema') ORDER BY table_schema,table_name,ordinal_position LIMIT 1000").use { q ->
                        q.queryTimeout = 5; q.executeQuery().use { rows ->
                            val result = mutableListOf<Map<String, Any>>()
                            while (rows.next()) result += mapOf("schema" to rows.getString(1), "table" to rows.getString(2), "column" to rows.getString(3), "type" to rows.getString(4))
                            return result
                        }
                    }
                }
                require(table in config.path("tables").map(JsonNode::asText)) { "Gegevens van deze tabel zijn niet vrijgegeven" }
                val parts = table.split('.'); require(parts.size == 2 && parts.all { it.matches(Regex("[a-zA-Z_][a-zA-Z0-9_]*")) })
                val quoted = parts.joinToString(".") { "\"$it\"" }
                val columns = mutableListOf<String>()
                connection.prepareStatement("SELECT column_name FROM information_schema.columns WHERE table_schema=? AND table_name=? ORDER BY ordinal_position").use { q ->
                    q.queryTimeout = 5; q.setString(1, parts[0]); q.setString(2, parts[1]); q.executeQuery().use { rows -> while (rows.next()) {
                        val name = rows.getString(1)
                        if (!name.contains(Regex("(?i)password|secret|token|credential|private.?key|encrypted|payload|prompt|transcript"))) columns += name
                    } }
                }
                require(columns.isNotEmpty()) { "Geen leesbare kolommen" }
                val select = columns.joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" }
                val filter = p["column"]?.toString()
                require(filter == null || filter in columns)
                val where = if (filter == null) "" else " WHERE \"${filter.replace("\"", "\"\"")}\"::text = ?"
                connection.prepareStatement("SELECT $select FROM $quoted$where LIMIT 100").use { q ->
                    q.queryTimeout = 5; q.fetchSize = 100
                    if (filter != null) q.setString(1, p["value"]?.toString().orEmpty().take(500))
                    q.executeQuery().use { rows ->
                        val result = mutableListOf<Map<String, String?>>()
                        var bytes = 0
                        while (rows.next() && bytes < 32000) {
                            val row = columns.withIndex().associate { (i, c) -> c to rows.getString(i + 1)?.take(1000)?.let(::redact) }
                            bytes += row.toString().length; result += row
                        }
                        return mapOf("rows" to result, "limit" to 100, "note" to "Begrensde selectie; geen volledige dump")
                    }
                }
            } finally { connection.rollback() }
        }
    }
    companion object {
        fun redact(text: String): String = text
            .replace(Regex("(?i)(Bearer\\s+)[A-Za-z0-9._~+/-]+=*"), "$1[REDACTED]")
            .replace(Regex("(?i)((?:password|secret|token|api[_-]?key|credential)\\s*[=:]\\s*)[^\\s,;]+"), "$1[REDACTED]")
            .replace(Regex("(?i)(postgres(?:ql)?://[^:/\\s]+:)[^@\\s]+@"), "$1[REDACTED]@")
    }
}
