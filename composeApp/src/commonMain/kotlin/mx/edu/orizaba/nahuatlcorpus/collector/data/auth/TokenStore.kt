package mx.edu.orizaba.nahuatlcorpus.collector.data.auth

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Role

/** Everything needed to restore a session offline: the profile and both tokens with their expiry. */
@Serializable
data class StoredSession(
    val accountId: String,
    val fullname: String,
    val email: String,
    val roles: Set<Role>,
    val accessToken: String,
    val accessExpiresAtMs: Long,
    val refreshToken: String,
    val refreshExpiresAtMs: Long,
) {
    fun toSession(): Session = Session(accountId, fullname, email, roles)

    override fun toString(): String = "StoredSession(accountId=$accountId, roles=$roles)"

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun encode(session: StoredSession): String = json.encodeToString(serializer(), session)

        /** Null for unreadable data (corrupt or written by an incompatible version). */
        fun decode(text: String): StoredSession? = try {
            json.decodeFromString(serializer(), text)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

/**
 * Keeps the session across restarts. Implementations must encrypt at rest (Android: a key in the
 * Android Keystore) and must not leak the tokens to backups. Calls are blocking and fast.
 */
interface TokenStore {
    fun load(): StoredSession?

    fun save(session: StoredSession)

    fun clear()
}
