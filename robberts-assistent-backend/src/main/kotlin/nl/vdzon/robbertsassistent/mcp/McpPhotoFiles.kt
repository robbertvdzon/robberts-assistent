package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import nl.vdzon.robbertsassistent.gardenchat.PhotoUpload
import nl.vdzon.robbertsassistent.gardenchat.StoredPhoto
import org.springframework.stereotype.Component
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import javax.imageio.ImageIO

/** Alleen tijdelijke ChatGPT-bestandslinks; geen algemene URL-fetch of redirects. */
@Component
class McpPhotoFiles {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build()
    fun download(file: JsonNode): PhotoUpload {
        require(file.path("file_id").asText().matches(Regex("[A-Za-z0-9_-]{1,200}")))
        val uri = URI(file.path("download_url").asText())
        requireAllowed(uri)
        val response = http.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30)).GET().build(), HttpResponse.BodyHandlers.ofInputStream())
        response.body().use { body ->
            check(response.statusCode() == 200) { "Bestand niet beschikbaar" }
            val bytes = body.readNBytes(MAX_BYTES + 1)
            require(bytes.size in 1..MAX_BYTES) { "Foto te groot" }
            val mime = inspect(bytes)
            return PhotoUpload(bytes, mime)
        }
    }
    fun requireAllowed(uri: URI) {
        val host = uri.host?.lowercase().orEmpty()
        require(uri.scheme == "https" && uri.port in setOf(-1, 443) && uri.rawUserInfo == null && uri.rawFragment == null &&
            (host == "files.oaiusercontent.com" || host.endsWith(".oaiusercontent.com"))) { "Geen toegestane ChatGPT-bestandslink" }
    }
    fun inspect(bytes: ByteArray): String = ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { input ->
        val readers = ImageIO.getImageReaders(input)
        require(readers.hasNext()) { "Gebruik een JPEG- of PNG-foto" }
        val reader = readers.next()
        try {
            reader.input = input
            val format = reader.formatName.lowercase()
            require(format in setOf("jpeg", "jpg", "png"))
            require(reader.getWidth(0).toLong() * reader.getHeight(0) in 1..64_000_000L)
            if (format == "png") "image/png" else "image/jpeg"
        } finally { reader.dispose() }
    }
    /** Referentiebeeld begrensd decoderen; de originele foto blijft ongewijzigd opgeslagen. */
    fun preview(photo: StoredPhoto): ByteArray = ImageIO.createImageInputStream(ByteArrayInputStream(photo.bytes)).use { input ->
        val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: error("Ongeldige foto")
        try {
            reader.input = input
            val width = reader.getWidth(0); val height = reader.getHeight(0)
            require(width.toLong() * height in 1..64_000_000L)
            val param = reader.defaultReadParam
            val step = ((maxOf(width, height) + 799) / 800).coerceAtLeast(1)
            param.setSourceSubsampling(step, step, 0, 0)
            val image = reader.read(0, param)
            val rgb = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB)
            rgb.createGraphics().also { it.drawImage(image, 0, 0, java.awt.Color.WHITE, null); it.dispose() }
            ByteArrayOutputStream().also { check(ImageIO.write(rgb, "jpeg", it)) }.toByteArray().also { require(it.size < 2_000_000) }
        } finally { reader.dispose() }
    }
    companion object { const val MAX_BYTES = 16 * 1024 * 1024 }
}
