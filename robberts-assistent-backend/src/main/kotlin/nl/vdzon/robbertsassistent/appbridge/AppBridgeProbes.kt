package nl.vdzon.robbertsassistent.appbridge

import nl.vdzon.robbertsassistent.couplings.CouplingProbe
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.beans.factory.annotation.Qualifier

@Configuration
class AppBridgeProbes {
    private fun probe(key: String, label: String, client: DelegatedAppClient, path: String) = object : CouplingProbe {
        override val id = key
        override val name = label
        override val description = "Rechtstreekse app-API met eigen Google-delegatie en bestaande gebruikersrechten."
        override val configured get() = client.configured
        override val mode get() = if (configured) "echt" else "niet ingesteld"
        override fun test(): Pair<Boolean, String> = if (!configured) false to "Google-delegatie nog niet ingesteld" else runCatching {
            client.request("GET", path); true to "Authenticatie en lees-API bereikbaar"
        }.getOrElse { false to "Authenticatie of lees-API niet bevestigd" }
    }
    @Bean fun hkhProbe(@Qualifier("hkhDelegation") client: DelegatedAppClient) = probe("hkh-admin", "HKH beheer en workflowlogging", client, "/api/admin/dashboard")
    @Bean fun feedProbe(@Qualifier("feedDelegation") client: DelegatedAppClient) = probe("personal-news-feed", "Personal News Feed", client, "/api/settings")
    @Bean fun productsProbe(@Qualifier("productDelegation") client: DelegatedAppClient) = probe("product-factory", "Product Factory", client, "/api/products")
}
