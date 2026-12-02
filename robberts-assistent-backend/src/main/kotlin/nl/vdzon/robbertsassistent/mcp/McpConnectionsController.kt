package nl.vdzon.robbertsassistent.mcp

import nl.vdzon.robbertsassistent.auth.AuthService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import org.springframework.web.server.ResponseStatusException

/** Alleen de normale app-sessie van de eigenaar kan verbindingen beheren; nooit een MCP-token. */
@RestController
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class McpConnectionsController(private val auth: AuthService, private val settings: McpSettings, private val authorizations: McpAuthorizationStore) {
    private fun owner(header: String?) {
        if (auth.requireAuthorization(header) != settings.owner) throw ResponseStatusException(HttpStatus.FORBIDDEN)
    }
    @GetMapping("/api/v1/mcp/connections")
    fun list(@RequestHeader("Authorization", required = false) header: String?): ResponseEntity<Any> {
        owner(header)
        try {
            val result = authorizations.connections(settings.owner).filter { it.accessToken?.isActive == true || it.refreshToken?.isActive == true }
                .map { mapOf("id" to it.id, "scopes" to it.authorizedScopes, "expiresAt" to it.getAttribute<Any>("mcpExpiresAt"), "client" to "ChatGPT") }
            return ResponseEntity.ok().header("Cache-Control", "no-store").body(mapOf("connections" to result))
        } finally { authorizations.clearRequest() }
    }
    @DeleteMapping("/api/v1/mcp/connections/{id}")
    fun revoke(@RequestHeader("Authorization", required = false) header: String?, @PathVariable id: String): ResponseEntity<Any> {
        owner(header)
        if (!id.matches(Regex("[A-Za-z0-9_-]{1,128}"))) throw ResponseStatusException(HttpStatus.BAD_REQUEST)
        try {
            val grant = authorizations.findById(id) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
            if (grant.principalName != settings.owner) throw ResponseStatusException(HttpStatus.NOT_FOUND)
            authorizations.remove(grant)
            return ResponseEntity.ok().header("Cache-Control", "no-store").body(mapOf("revoked" to true))
        } finally { authorizations.clearRequest() }
    }
}
