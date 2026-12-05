package nl.vdzon.robbertsassistent.softwarefactory

import nl.vdzon.robbertsassistent.config.AppSecrets
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.beans.factory.annotation.Value
import nl.vdzon.robbertsassistent.apitransport.ApiHttpTransport

/**
 * Kiest de Software Factory-client: de echte [BridgeSoftwareFactoryClient] zodra
 * `RA_SOFTWAREFACTORY_CLIENT_SECRET` + `_REFRESH_TOKEN` geconfigureerd zijn, anders de stub.
 * Zelfde stub-fallback-patroon als [nl.vdzon.robbertsassistent.google.GoogleClientsConfig].
 */
@Configuration
class SoftwareFactoryClientConfig {
    private val logger = LoggerFactory.getLogger(javaClass)

    @Bean
    fun softwareFactoryClient(secrets: AppSecrets, transport: ApiHttpTransport,
        @Value("\${RA_SOFTWAREFACTORY_URL:http://software-factory-backend.software-factory}") baseUrl: String): SoftwareFactoryClient {
        val clientSecret = secrets.softwareFactoryGoogleClientSecret
        val refreshToken = secrets.softwareFactoryGoogleRefreshToken
        return if (!clientSecret.isNullOrBlank() && !refreshToken.isNullOrBlank()) {
            logger.info("Software Factory: echte bridge-client actief")
            val http = if (baseUrl.startsWith("https://")) transport.forUrl(baseUrl) else transport.publicClient
            BridgeSoftwareFactoryClient(secrets.googleClientId, clientSecret, refreshToken, http, baseUrl.trimEnd('/'), transport.publicClient)
        } else {
            logger.info("Software Factory: stub (geen RA_SOFTWAREFACTORY_CLIENT_SECRET/_REFRESH_TOKEN config)")
            StubSoftwareFactoryClient()
        }
    }
}
