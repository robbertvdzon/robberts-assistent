package nl.vdzon.robbertsassistent.openshift

import nl.vdzon.robbertsassistent.auth.AuthService
import org.slf4j.LoggerFactory
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

data class StartUpdateRequest(val version: String = "")

/**
 * Platform-updates van de cluster bekijken en starten vanuit de app (Health check). Starten kan
 * alleen naar een versie die de cluster zelf aanbiedt; de cluster voert de update daarna zelf uit.
 * Op deze single-node cluster herstart daarbij de node, dus alle apps zijn tijdens de update een
 * tijd onbereikbaar — de app vraagt daarom eerst om bevestiging.
 */
@RestController
class OpenShiftUpdateController(private val authService: AuthService, private val client: OpenShiftClient) {
    private val logger = LoggerFactory.getLogger(javaClass)

    @GetMapping("/api/v1/openshift/update")
    fun status(@RequestHeader("Authorization", required = false) authorization: String?): ClusterUpdateStatus {
        authService.requireAuthorization(authorization)
        return client.updateStatus()
    }

    @PostMapping("/api/v1/openshift/update")
    fun start(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @RequestBody request: StartUpdateRequest,
    ): ClusterUpdateStatus {
        val user = authService.requireAuthorization(authorization)
        val result = client.startUpdate(request.version.trim())
        logger.info("OpenShift-update naar {} gevraagd door {}: {}", request.version, user, result.error ?: "gestart")
        return result
    }
}
