package mx.edu.orizaba.nahuatlcorpus.collector.data.auth

import kotlin.test.Test
import kotlin.test.assertEquals

internal class FakeSigner : DeviceSigner {
    override val deviceId = "00000000-0000-4000-8000-000000000001"
    override val name = "Test phone"
    override val publicKey = byteArrayOf(-1, -2)
    var signed: String? = null
    override fun sign(message: ByteArray): ByteArray {
        signed = message.decodeToString()
        return byteArrayOf(-5)
    }
}

class DeviceLoginTest {
    @Test
    fun proofUsesExactEmailAndLfWithoutTrailingNewline() {
        assertEquals("tepetl-device-login\nid\nAna@Example.org\n2026-01-01T00:00:00Z",
            proofMessage("id", "Ana@Example.org", "2026-01-01T00:00:00Z").decodeToString())
    }

    @Test
    fun knownHourlyCode() {
        assertEquals("MEBDSXEJ", releaseCode(ByteArray(32) { it.toByte() }, FakeSigner().deviceId, 491592))
    }

    @Test
    fun acceptsGroupedLowercaseAndCrockfordAliases() {
        assertEquals("011ABC90", normalizeReleaseCode(" oIlA-bc9 O "))
    }
}
