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
    val defaultVariant: String? = null,
    val deviceReleaseSecret: String? = null,
) {
    fun toSession(): Session = Session(accountId, fullname, email, roles, defaultVariant)

    override fun toString(): String = "StoredSession(accountId=$accountId, roles=$roles)"

}

@Serializable
data class StoredAccounts(
    val current: String?,
    val sessions: Map<String, StoredSession>,
    /** Account-wide Retry-After, or Long.MAX_VALUE until the next successful sign-in. */
    val grantPauses: Map<String, Long> = emptyMap(),
) {
    override fun toString(): String = "StoredAccounts[redacted]"

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        internal val empty = StoredAccounts(null, emptyMap())

        fun encode(accounts: StoredAccounts): String = json.encodeToString(serializer(), accounts)

        /** The previous format stored a single session at the root of the same encrypted file. */
        fun decode(text: String, onLegacy: (StoredAccounts) -> Unit = {}): StoredAccounts? =
            decodeOrNull<StoredAccounts>(text)?.takeIf { accounts ->
                accounts.sessions.all { (id, session) -> id == session.accountId }
            } ?: decodeOrNull<StoredSession>(text)?.let { StoredAccounts(it.accountId, mapOf(it.accountId to it)).also(onLegacy) }

        private inline fun <reified T> decodeOrNull(text: String): T? = try {
            json.decodeFromString<T>(text)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

/**
 * Keeps accounts across restarts. Implementations must encrypt at rest and exclude tokens from
 * backups. Calls are blocking and fast.
 */
interface TokenStore {
    fun load(): StoredAccounts?
    fun save(accounts: StoredAccounts)
}
