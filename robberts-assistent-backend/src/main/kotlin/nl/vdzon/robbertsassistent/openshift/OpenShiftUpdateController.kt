package nl.vdzon.robbertsassistent.openshift

import nl.vdzon.robbertsassistent.auth.AuthService
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

/**
 * Laat de app zien welke platform-updates klaarstaan en of er een update loopt (Health check).
 * Bewust alleen lezen: Robbert voert een update zelf uit, de backend heeft daar geen recht voor.
 */
@RestController
class OpenShiftUpdateController(private val authService: AuthService, private val client: OpenShiftClient) {
    @GetMapping("/api/v1/openshift/update")
    fun status(@RequestHeader("Authorization", required = false) authorization: String?): ClusterUpdateStatus {
        authService.requireAuthorization(authorization)
        return client.updateStatus()
    }
}
