package nl.vdzon.robbertsassistent.integrations

import com.fasterxml.jackson.databind.ObjectMapper
import nl.vdzon.robbertsassistent.auth.AuthService
import nl.vdzon.robbertsassistent.firebase.FirebaseProvider
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.*
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.time.Instant
import java.time.Clock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class DesktopTask(
    val id: String = "", val owner: String = "", val engine: String = "", val project: String = "",
    val message: String = "", val operation: String = "START", val sessionId: String = "",
    val status: String = "QUEUED", val createdAt: String = "", val updatedAt: String = "",
    val workerId: String = "", val leaseId: String = "", val leaseUntil: Long = 0,
    val nativeSessionId: String = "", val result: String = "", val exitCode: Int? = null,
)
data class WorkerClaim(val workerId: String)
data class WorkerReport(val taskId: String, val leaseId: String, val status: String,
    val nativeSessionId: String = "", val result: String = "", val exitCode: Int? = null)

/** Registratie voor directe lokale CLI-sessies, nadrukkelijk geen Agent Runtime-job. */
@Service
class DesktopTasks(private val firebase: FirebaseProvider, private val mapper: ObjectMapper) {
    private val memory = ConcurrentHashMap<String, DesktopTask>()
    internal var clock: Clock = Clock.systemUTC()
    private fun collection() = firebase.firestore().collection("assistant-desktop-tasks")
    private fun decode(json: String?) = json?.let { mapper.readValue(it, DesktopTask::class.java) }
    private fun save(task: DesktopTask): DesktopTask {
        if (firebase.isConfigured) collection().document(task.id).set(mapOf("owner" to task.owner, "json" to mapper.writeValueAsString(task))).get()
        else memory[task.id] = task
        return task
    }
    fun list(owner: String): List<DesktopTask> = (if (firebase.isConfigured)
        collection().whereEqualTo("owner", owner).get().get().documents.mapNotNull { decode(it.getString("json")) }
        else memory.values.filter { it.owner == owner }).sortedByDescending { it.createdAt }.take(100)
    fun get(owner: String, id: String): DesktopTask {
        require(id.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        val task = if (firebase.isConfigured) decode(collection().document(id).get().get().getString("json")) else memory[id]
        return task?.takeIf { it.owner == owner } ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Opdracht onbekend")
    }
    @Synchronized fun submit(owner: String, engine: String, project: String, message: String,
        operation: String = "START", targetId: String = ""): DesktopTask {
        require(engine in setOf("codex", "claude")) { "Kies codex of claude" }
        require(project.matches(Regex("[a-zA-Z0-9_.-]{1,100}")))
        require(operation in setOf("START", "RESUME", "STOP"))
        require(message.length <= 32000 && (message.isNotBlank() || operation == "STOP"))
        require(list(owner).count { it.status in setOf("QUEUED", "RUNNING", "CLAIMED") } < 10) { "Er lopen al tien opdrachten" }
        val original = if (operation != "START") get(owner, targetId) else null
        require(original == null || (original.engine == engine && original.project == project))
        val id = UUID.randomUUID().toString()
        val now = Instant.now().toString()
        return save(DesktopTask(id, owner, engine, project, message, operation, original?.sessionId ?: id,
            createdAt = now, updatedAt = now))
    }
    private fun eligible(t: DesktopTask) = t.status in setOf("QUEUED", "CLAIMED", "RUNNING") && t.leaseUntil < clock.instant().epochSecond
    private fun leased(t: DesktopTask, worker: String) = t.copy(status = "CLAIMED", workerId = worker,
        leaseId = UUID.randomUUID().toString(), leaseUntil = clock.instant().epochSecond + 120, updatedAt = clock.instant().toString())
    @Synchronized fun claim(owner: String, worker: String): DesktopTask? {
        require(worker.matches(Regex("[a-zA-Z0-9_.-]{1,100}")))
        val candidate = list(owner).filter(::eligible).minByOrNull { it.createdAt } ?: return null
        if (!firebase.isConfigured) return save(leased(candidate, worker))
        val doc = collection().document(candidate.id)
        return firebase.firestore().runTransaction<DesktopTask?> { tx ->
            val current = decode(tx.get(doc).get().getString("json")) ?: return@runTransaction null
            if (!eligible(current)) return@runTransaction null
            leased(current, worker).also { tx.set(doc, mapOf("owner" to owner, "json" to mapper.writeValueAsString(it))) }
        }.get()
    }
    @Synchronized fun report(owner: String, report: WorkerReport): DesktopTask {
        require(report.status in setOf("RUNNING", "TURN_COMPLETED", "FAILED", "STOPPED", "INTERRUPTED"))
        fun apply(t: DesktopTask): DesktopTask {
            if (t.leaseId != report.leaseId || t.leaseUntil < clock.instant().epochSecond)
                throw ResponseStatusException(HttpStatus.CONFLICT, "Lease verlopen")
            if (t.status !in setOf("CLAIMED", "RUNNING")) {
                if (t.status == report.status && t.nativeSessionId == report.nativeSessionId &&
                    t.result == report.result.take(16000) && t.exitCode == report.exitCode) return t
                throw ResponseStatusException(HttpStatus.CONFLICT, "Afgeronde opdracht kan niet worden herschreven")
            }
            return t.copy(status = report.status, nativeSessionId = report.nativeSessionId.take(160),
                result = report.result.take(16000), exitCode = report.exitCode, updatedAt = Instant.now().toString(),
                leaseUntil = clock.instant().epochSecond + 120)
        }
        val current = get(owner, report.taskId)
        if (!firebase.isConfigured) return save(apply(current))
        val doc = collection().document(current.id)
        return firebase.firestore().runTransaction<DesktopTask> { tx ->
            val fresh = decode(tx.get(doc).get().getString("json")) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
            require(fresh.owner == owner)
            apply(fresh).also { tx.set(doc, mapOf("owner" to owner, "json" to mapper.writeValueAsString(it))) }
        }.get()
    }
}

@RestController
class DesktopWorkerController(private val auth: AuthService, private val tasks: DesktopTasks) {
    @PostMapping("/api/v1/assistant/desktop-worker/claim")
    fun claim(@RequestHeader("Authorization", required = false) header: String?, @RequestBody request: WorkerClaim): Map<String, Any?> =
        mapOf("task" to tasks.claim(auth.requireDesktopWorkerAuthorization(header), request.workerId))
    @PostMapping("/api/v1/assistant/desktop-worker/report")
    fun report(@RequestHeader("Authorization", required = false) header: String?, @RequestBody request: WorkerReport): Map<String, Boolean> {
        tasks.report(auth.requireDesktopWorkerAuthorization(header), request)
        return mapOf("saved" to true)
    }
}
