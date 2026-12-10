package mx.edu.orizaba.nahuatlcorpus.collector.data.auth

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Role
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

/** The signed-in contributor (tokens stay inside the data layer, never in UI state). */
data class Session(val accountId: String, val fullname: String, val email: String, val roles: Set<Role>)

/** Login state for the whole app. Implementation: identity-service sessions API + encrypted token storage. */
interface AuthRepository {
    /** Null when signed out; restored from storage at app start. */
    val session: StateFlow<Session?>

    val accounts: Flow<List<Session>> get() = session.map { listOfNotNull(it) }

    suspend fun switchAccount(accountId: String): Boolean = session.value?.accountId == accountId

    suspend fun login(email: String, password: String): Outcome<Session, ApiFailure>

    /** Revokes the refresh token when online; always clears local tokens. Drafts are kept. */
    suspend fun logout()
}
