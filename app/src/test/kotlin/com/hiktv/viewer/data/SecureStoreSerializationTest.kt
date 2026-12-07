package com.hiktv.viewer.data

import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Test

/** serializeDevices/parseDevices round-trip, isolated from Android I/O. */
class SecureStoreSerializationTest {

    private val sampleChannel = Channel(
        id = 3,
        name = "Front gate",
        online = true,
        mainCodec = "H.265",
        subCodec = "H.265",
        hasAudio = true,
        smartCodecEnabled = true,
    )

    @Test
    fun `round-trips gridQuality and idleTimeoutMinutes`() {
        val device = Device(
            id = "10.0.0.50:80",
            host = "10.0.0.50",
            username = "live",
            password = "hunter2pass",
            channels = persistentListOf(sampleChannel),
            gridQuality = GridQuality.Low,
            idleTimeoutMinutes = 10,
        )

        val restored = parseDevices(serializeDevices(listOf(device))).single()

        assertEquals(GridQuality.Low, restored.gridQuality)
        assertEquals(10, restored.idleTimeoutMinutes)
        assertEquals(device, restored)
    }

    @Test
    fun `a device saved before gridQuality existed loads with today's defaults`() {
        // The exact v2 payload shape written by the app before this round -
        // no gridQuality or idleTimeoutMinutes key at all.
        val legacyJson = """
            [{"id":"10.0.0.50:80","host":"10.0.0.50","port":80,"rtspPort":554,
              "username":"live","password":"hunter2pass","useHttps":false,
              "model":"DS-7108HGHI-M1","channels":[]}]
        """.trimIndent()

        val restored = parseDevices(legacyJson).single()

        assertEquals(GridQuality.High, restored.gridQuality)
        assertEquals(0, restored.idleTimeoutMinutes)
    }

    @Test
    fun `an unrecognized gridQuality value falls back to High rather than throwing`() {
        val json = """
            [{"id":"d","host":"h","port":80,"rtspPort":554,"username":"","password":"",
              "useHttps":false,"model":"","channels":[],"gridQuality":"Ultra"}]
        """.trimIndent()

        assertEquals(GridQuality.High, parseDevices(json).single().gridQuality)
    }
}
