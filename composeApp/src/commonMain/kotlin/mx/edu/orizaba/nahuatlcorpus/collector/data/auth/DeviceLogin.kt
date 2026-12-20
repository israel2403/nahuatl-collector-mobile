package mx.edu.orizaba.nahuatlcorpus.collector.data.auth

import kotlin.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString

interface DeviceSigner {
    val deviceId: String
    val name: String
    val publicKey: ByteArray
    fun sign(message: ByteArray): ByteArray
}

internal fun proofMessage(deviceId: String, email: String, signedAt: String) =
    "tepetl-device-login\n$deviceId\n$email\n$signedAt".encodeToByteArray()

internal const val CROCKFORD = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

internal fun normalizeReleaseCode(input: String) = buildString {
    for (char in input) {
        if (char.isWhitespace() || char == '-') continue
        append(when (val upper = char.uppercaseChar()) {
            'O' -> '0'
            'I', 'L' -> '1'
            else -> upper
        })
    }
}

internal fun releaseCode(secret: ByteArray, deviceId: String, hour: Long): String {
    require(secret.size == 32)
    val digest = "tepetl-release-code\n$deviceId\n$hour".encodeUtf8().hmacSha256(secret.toByteString())
    var bits = 0L
    for (i in 0..4) bits = (bits shl 8) or (digest[i].toLong() and 255L)
    return buildString {
        for (shift in 35 downTo 0 step 5) append(CROCKFORD[((bits shr shift) and 31L).toInt()])
    }
}

sealed interface LoginFailure {
    data class Other(val error: ApiFailure) : LoginFailure
    data class DeviceInUse(val name: String?, val lastSeenAt: Instant?, val pendingUploads: Int) : LoginFailure {
        override fun toString() = "DeviceInUse[redacted]"
    }
}

internal fun deviceInUse(meta: JsonObject?): LoginFailure.DeviceInUse {
    fun string(key: String) = (meta?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
    return LoginFailure.DeviceInUse(
        string("deviceName")?.takeIf { it.isNotBlank() },
        string("lastSeenAt")?.let { Instant.parseOrNull(it) },
        (meta?.get("pendingUploads") as? JsonPrimitive)?.intOrNull?.coerceAtLeast(0) ?: 0,
    )
}
