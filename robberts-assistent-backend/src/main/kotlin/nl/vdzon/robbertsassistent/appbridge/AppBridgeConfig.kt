package nl.vdzon.robbertsassistent.appbridge

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment

@Configuration
class AppBridgeConfig {
    private fun client(prefix: String, url: String, env: Environment, mapper: ObjectMapper, cookies: Boolean = false): DelegatedAppClient =
        GoogleDelegatedAppClient(AppDelegation(env.getProperty("${prefix}_URL", url), env.getProperty("${prefix}_OAUTH_CLIENT_ID", ""),
            env.getProperty("${prefix}_OAUTH_CLIENT_SECRET", ""), env.getProperty("${prefix}_OAUTH_REFRESH_TOKEN", ""),
            env.getProperty("${prefix}_OWNER_EMAIL", ""), cookies), mapper)
    @Bean("hkhDelegation") fun hkh(env: Environment, mapper: ObjectMapper) = client("RA_HKH", "https://hkh.vdzonsoftware.nl", env, mapper)
    @Bean("feedDelegation") fun feed(env: Environment, mapper: ObjectMapper) = client("RA_PERSONAL_NEWS_FEED", "https://news.vdzonsoftware.nl", env, mapper)
    @Bean("productDelegation") fun products(env: Environment, mapper: ObjectMapper) = client("RA_PRODUCT_FACTORY", "https://product-factory-api.vdzonsoftware.nl", env, mapper, true)
}
