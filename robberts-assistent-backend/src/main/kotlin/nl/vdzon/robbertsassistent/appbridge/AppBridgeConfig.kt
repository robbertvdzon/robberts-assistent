package nl.vdzon.robbertsassistent.appbridge

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import nl.vdzon.robbertsassistent.apitransport.ApiHttpTransport

@Configuration
class AppBridgeConfig(private val transport: ApiHttpTransport) {
    private fun client(prefix: String, url: String, env: Environment, mapper: ObjectMapper, cookies: Boolean = false): DelegatedAppClient {
        // Alleen na expliciete inrichting: dezelfde bestaande Google-client/identiteit mag worden gedeeld.
        val shared = env.getProperty("${prefix}_USE_SHARED_GOOGLE_DELEGATION", Boolean::class.java, false)
        fun setting(suffix: String, sharedKey: String) = env.getProperty("${prefix}_$suffix")?.takeIf { it.isNotBlank() }
            ?: if (shared) env.getProperty(sharedKey, "") else ""
        val base = env.getProperty("${prefix}_URL", url)
        return GoogleDelegatedAppClient(AppDelegation(base, setting("OAUTH_CLIENT_ID", "RA_GOOGLE_CLIENT_ID"),
            setting("OAUTH_CLIENT_SECRET", "RA_SOFTWAREFACTORY_CLIENT_SECRET"), setting("OAUTH_REFRESH_TOKEN", "RA_SOFTWAREFACTORY_REFRESH_TOKEN"),
            env.getProperty("${prefix}_OWNER_EMAIL", ""), cookies, env.getProperty("${prefix}_ORIGIN", "")), mapper, transport.forUrl(base), transport.publicClient)
    }
    @Bean("hkhDelegation") fun hkh(env: Environment, mapper: ObjectMapper) = client("RA_HKH", "https://hkh.vdzonsoftware.nl", env, mapper)
    @Bean("feedDelegation") fun feed(env: Environment, mapper: ObjectMapper) = client("RA_PERSONAL_NEWS_FEED", "https://news.vdzonsoftware.nl", env, mapper)
    @Bean("productDelegation") fun products(env: Environment, mapper: ObjectMapper) = client("RA_PRODUCT_FACTORY", "https://product-factory-api.vdzonsoftware.nl", env, mapper, true)
}
