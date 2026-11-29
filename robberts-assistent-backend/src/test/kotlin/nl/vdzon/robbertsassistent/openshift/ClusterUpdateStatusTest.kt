package nl.vdzon.robbertsassistent.openshift

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClusterUpdateStatusTest {

    private val objectMapper = jacksonObjectMapper()

    @Test
    fun `beschikbare updates staan nieuwste eerst en getallen tellen als getal`() {
        val clusterVersion = objectMapper.readTree(
            """
            {"status": {
              "desired": {"version": "4.21.0-okd-scos.11"},
              "availableUpdates": [
                {"version": "4.22.0-okd-scos.9", "image": "img9"},
                {"version": "4.22.0-okd-scos.10", "image": "img10"},
                {"version": "4.22.0-okd-scos.2", "image": "img2"}
              ],
              "conditions": [{"type": "Progressing", "status": "False", "message": "Cluster version is 4.21.0-okd-scos.11"}]
            }}
            """.trimIndent(),
        )

        val status = KubernetesApiOpenShiftClient.parseUpdateStatus(clusterVersion)

        assertEquals("4.21.0-okd-scos.11", status.currentVersion)
        assertEquals(listOf("4.22.0-okd-scos.10", "4.22.0-okd-scos.9", "4.22.0-okd-scos.2"), status.availableVersions)
        assertFalse(status.updating)
        assertNull(status.progressMessage)
        assertNull(status.blockedReason)
    }

    @Test
    fun `een lopende update toont doel en voortgang`() {
        val clusterVersion = objectMapper.readTree(
            """
            {"status": {
              "desired": {"version": "4.22.0-okd-scos.10"},
              "history": [
                {"state": "Partial", "version": "4.22.0-okd-scos.10"},
                {"state": "Completed", "version": "4.21.0-okd-scos.11"}
              ],
              "conditions": [
                {"type": "Progressing", "status": "True", "message": "Working towards 4.22.0-okd-scos.10: 120 of 900 done"},
                {"type": "Upgradeable", "status": "False", "message": "Admin-ack nodig"}
              ]
            }}
            """.trimIndent(),
        )

        val status = KubernetesApiOpenShiftClient.parseUpdateStatus(clusterVersion)

        assertTrue(status.updating)
        assertEquals("4.21.0-okd-scos.11", status.currentVersion)
        assertEquals("4.22.0-okd-scos.10", status.targetVersion)
        assertEquals("Working towards 4.22.0-okd-scos.10: 120 of 900 done", status.progressMessage)
        assertEquals("Admin-ack nodig", status.blockedReason)
        assertTrue(status.availableVersions.isEmpty())
    }

    @Test
    fun `de stub biedt geen update aan en start er ook geen`() {
        val stub = StubOpenShiftClient()

        assertTrue(stub.updateStatus().availableVersions.isEmpty())
        assertTrue(stub.startUpdate("4.22.0").error != null)
    }
}
