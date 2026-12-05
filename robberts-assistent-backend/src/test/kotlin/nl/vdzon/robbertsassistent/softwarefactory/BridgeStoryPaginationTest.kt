package nl.vdzon.robbertsassistent.softwarefactory

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.*

class BridgeStoryPaginationTest {
    @Suppress("UNCHECKED_CAST")
    @Test
    fun `bestaande assistentfunctie verzamelt compacte paginas en weigert herhaalde cursor`() {
        val google = mock(HttpClient::class.java)
        val response = mock(HttpResponse::class.java) as HttpResponse<String>
        `when`(response.statusCode()).thenReturn(200)
        `when`(response.body()).thenReturn("""{"id_token":"synthetic-only"}""")
        `when`(google.send(any(HttpRequest::class.java), any<HttpResponse.BodyHandler<String>>())).thenReturn(response)
        val seen = mutableListOf<String>()
        var repeatCursor = false
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val uri = exchange.requestURI.toString();seen += uri
            val json = when {
                uri.endsWith("/auth/google") -> """{"token":"synthetic-session"}"""
                uri.endsWith("?after=hkh-autopilot-1") -> """{"issues":[{"key":"hkh-autopilot-2","summary":"Twee","issueType":"STORY","fields":{}}],"mergedStoryKeys":["hkh-autopilot-2"],"nextCursor":${if(repeatCursor) "\"hkh-autopilot-1\"" else "null"}}"""
                else -> """{"issues":[{"key":"hkh-autopilot-1","summary":"Een","issueType":"STORY","fields":{}}],"nextCursor":"hkh-autopilot-1"}"""
            }
            val bytes=json.toByteArray();exchange.sendResponseHeaders(200,bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val client = BridgeSoftwareFactoryClient("id", "secret", "refresh", HttpClient.newHttpClient(), "http://127.0.0.1:${server.address.port}", google)
            val result=client.stories()
            assertNull(result.error)
            assertEquals(listOf("hkh-autopilot-1","hkh-autopilot-2"),result.stories.map { it.key })
            assertTrue(result.stories[1].merged)
            assertTrue(seen.contains("/api/v1/stories/assistant-page?after=hkh-autopilot-1"))
            repeatCursor=true
            assertEquals("Ongeldige storypaginering",client.stories().error)
            assertThrows(IllegalArgumentException::class.java) { client.request("GET","/api/v1/stories?arbitrary=true") }
        } finally { server.stop(0) }
    }
}
