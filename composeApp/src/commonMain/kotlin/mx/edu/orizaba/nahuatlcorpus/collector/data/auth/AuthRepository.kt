package mx.edu.orizaba.nahuatlcorpus.collector.data.auth

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Role
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

/** The signed-in account (tokens stay inside the data layer, never in UI state). */
data class Session(val accountId: String, val fullname: String, val email: String, val roles: Set<Role>, val defaultVariant: String? = null)

internal enum class AccountProfile { CONTRIBUTOR, SPECIALIST }

internal fun Set<Role>.accountProfile(): AccountProfile? = when {
    Role.SPECIALIST in this -> AccountProfile.SPECIALIST
    Role.CONTRIBUTOR in this -> AccountProfile.CONTRIBUTOR
    else -> null
}

internal val Session.profile: AccountProfile? get() = roles.accountProfile()

/** Login state for the whole app. Implementation: identity-service sessions API + encrypted token storage. */
interface AuthRepository {
    /** Null when signed out; restored from storage at app start. */
    val session: StateFlow<Session?>

    val accounts: Flow<List<Session>> get() = session.map { listOfNotNull(it) }

    suspend fun switchAccount(accountId: String): Boolean = session.value?.accountId == accountId

    suspend fun login(email: String, password: String): Outcome<Session, ApiFailure>

    suspend fun deviceLogin(email: String, password: String, releaseCode: String?): Outcome<Session, LoginFailure> =
        when (val result = login(email, password)) {
            is Outcome.Success -> result
            is Outcome.Failure -> Outcome.Failure(LoginFailure.Other(result.error))
        }

    suspend fun currentReleaseCode(accountId: String): String? = null

    /** Revokes the refresh token when online; always clears local tokens. Drafts are kept. */
    suspend fun logout()
}
