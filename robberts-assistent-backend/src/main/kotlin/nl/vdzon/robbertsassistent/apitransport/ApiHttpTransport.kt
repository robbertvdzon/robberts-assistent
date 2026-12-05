package nl.vdzon.robbertsassistent.apitransport

import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.net.URI
import java.net.http.HttpClient
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.time.Duration
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

/** Publieke OAuth blijft via publieke CA's lopen; interne approutes gebruiken de eigen ingress-CA. */
@Component
class ApiHttpTransport(@Value("\${RA_INTERNAL_API_CA_CERTIFICATE:}") private val caPath: String) {
    val publicClient: HttpClient = builder().build()
    private val internalClient: HttpClient by lazy {
        require(caPath.isNotBlank()) { "Interne API-CA ontbreekt" }
        certificateClient(caPath)
    }
    val kubernetesClient: HttpClient by lazy { certificateClient("/var/run/secrets/kubernetes.io/serviceaccount/ca.crt") }
    private fun certificateClient(path: String): HttpClient {
        val trust = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        Files.newInputStream(Path.of(path)).use { input ->
            val certificates = CertificateFactory.getInstance("X.509").generateCertificates(input)
            require(certificates.isNotEmpty())
            certificates.forEachIndexed { index, certificate -> trust.setCertificateEntry("ca$index", certificate) }
        }
        val managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trust) }
        val context = SSLContext.getInstance("TLS").apply { init(null, managers.trustManagers, null) }
        return builder().sslContext(context).build()
    }
    fun forUrl(url: String): HttpClient {
        val uri = URI(url)
        require(uri.scheme == "https" && uri.host != null && uri.rawUserInfo == null)
        return if (uri.host.endsWith(".apps.sno.lab.vdzon.com")) internalClient else publicClient
    }
    private fun builder() = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER)
}
